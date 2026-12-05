package com.kuza.app.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.kuza.app.domain.Author
import com.kuza.app.domain.Intent
import com.kuza.app.domain.Message
import com.kuza.app.domain.Mood
import com.kuza.app.domain.ModelBacked
import com.kuza.app.domain.ModelStatus
import com.kuza.app.domain.Replier
import com.kuza.app.domain.ScriptedFriend
import com.kuza.app.domain.NoSuggestions
import com.kuza.app.domain.NoSummary
import com.kuza.app.domain.Suggester
import com.kuza.app.domain.Summarizer
import com.kuza.app.domain.Summary
import com.kuza.app.ml.GeminiNanoSummarizer
import com.kuza.app.ml.GemmaEmbedder
import com.kuza.app.ml.GemmaFriend
import com.kuza.app.ml.KoogFriend
import com.kuza.app.ml.SmartReplySuggester
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatState(
    val messages: List<Message> = emptyList(),
    val draft: String = "",
    val friendTyping: Boolean = false,
    /** Week 2: short replies you could tap instead of typing. Empty means no chips. */
    val suggestions: List<String> = emptyList(),
    /** Week 3: the thread, summarized by a model, or the reason it was not. Null means no card. */
    val summary: Summary? = null,
    /** Week 3: a summary is being fetched or computed. The button is disabled meanwhile. */
    val summarizing: Boolean = false,
    /** Week 4: how the friend's model is doing. Null means the friend has no model and never claimed one. */
    val model: ModelStatus? = null,
)

sealed interface ChatIntent {
    data class DraftChanged(val text: String) : ChatIntent
    data object Send : ChatIntent
    /** Week 2: a chip was tapped. The text is sent as if you had typed it. */
    data class PickSuggestion(val text: String) : ChatIntent
    /** Week 3: the user asked what the thread was about. */
    data object Summarize : ChatIntent
    /** Week 3: the summary card was dismissed. */
    data object DismissSummary : ChatIntent
}

/**
 * One state, one intent sink. The ViewModel knows a [Replier] exists and nothing about what is
 * behind it. That ignorance is the point: it is what lets week 4 swap in a language model with
 * a one-line change in [MainActivity].
 */
class ChatViewModel(
    private val replier: Replier = ScriptedFriend(),
    private val suggester: Suggester = NoSuggestions,
    private val summarizer: Summarizer = NoSummary,
    private val typingBeatMs: Long = 900,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    companion object {
        // Week 1: the friend reads from a script. This is the only line that changes in week 4.
        // Week 2: the phone suggests your side of the chat with ML Kit Smart Reply.
        // Week 3: Gemini Nano, borrowed from AICore, summarizes the thread. The friend is still unchanged.
        // Week 4: the friend is Gemma 4 E2B on LiteRT-LM. The script stays as the fallback when the
        // model file is not on the phone. This is the one line that changed.
        // Week 5: nothing changed here. The friend now answers in typed JSON (mood, intent) behind the
        // same seam; the wiring did not need to know.
        // Week 7: the friend is a Koog agent with a persona and a short memory. Gemma is still the
        // model and the script is still the last rung; the agent stands in front of both. One line.
        // Week 8: the friend gets a book. EmbeddingGemma 2 embeds the lines that fell out of his window,
        // and the ones that bear on your question are handed back before he speaks. One argument.
        val Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                ChatViewModel(
                    replier = KoogFriend(
                        GemmaFriend(app, fallback = ScriptedFriend()),
                        embedder = GemmaEmbedder(app),
                    ),
                    suggester = SmartReplySuggester(),
                    summarizer = GeminiNanoSummarizer(app),
                )
            }
        }
    }

    private val _state = MutableStateFlow(ChatState())
    val state: StateFlow<ChatState> = _state

    private var replyJob: Job? = null
    private var suggestJob: Job? = null
    private var summaryJob: Job? = null
    private var nextId = 1L

    init {
        // Week 4: a model-backed friend reports its status and gets woken up before the first message,
        // so the load (seconds, gigabytes) overlaps with you typing instead of following your tap.
        (replier as? ModelBacked)?.let { backed ->
            backed.status.onEach { s -> _state.update { it.copy(model = s) } }.launchIn(viewModelScope)
            viewModelScope.launch(io) { backed.warmUp() }
        }
    }

    fun onIntent(intent: ChatIntent) {
        when (intent) {
            is ChatIntent.DraftChanged -> _state.update { it.copy(draft = intent.text) }
            ChatIntent.Send -> send(_state.value.draft)
            is ChatIntent.PickSuggestion -> send(intent.text)
            ChatIntent.Summarize -> summarize()
            ChatIntent.DismissSummary -> _state.update { it.copy(summary = null) }
        }
    }

    private fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        append(Author.You, text)
        // Chips answer the friend's last line. Once you have answered it, they are stale.
        suggestJob?.cancel()
        _state.update { it.copy(draft = "", suggestions = emptyList()) }

        // A reply composed before this message landed would be answering the wrong thing.
        replyJob?.cancel()
        replyJob = viewModelScope.launch(io) {
            _state.update { it.copy(friendTyping = true) }
            // Week 4: the beat is a floor, not a surcharge. A scripted friend answers in zero time and
            // still looks like it typed; a model that took three seconds is not made to wait a fourth.
            val started = clock()
            // Week 5: the typed line. A script answers with nothing attached; a model says how it meant it.
            val reply = replier.replyTyped(_state.value.messages)
            val remaining = typingBeatMs - (clock() - started)
            if (remaining > 0) delay(remaining)
            _state.update { it.copy(friendTyping = false) }
            if (reply != null) {
                append(Author.Friend, reply.text, reply.mood, reply.intent)
                // Week 5: chips are for lines that want an answer. When the friend only answered, or
                // said goodbye, there is nothing to answer, so no chips. When nobody said, week 2 rules.
                if (reply.intent == null || reply.intent.wantsAnswer) suggest()
            }
        }
    }

    /** Week 2: after the friend speaks, ask the suggester what you might say back. */
    private fun suggest() {
        suggestJob?.cancel()
        suggestJob = viewModelScope.launch(io) {
            val chips = suggester.suggest(_state.value.messages)
            _state.update { it.copy(suggestions = chips) }
        }
    }

    /**
     * Week 3: ask the summarizer to read the whole thread. One at a time: a second tap while the
     * first is running is ignored, because the model behind it is shared and metered.
     */
    private fun summarize() {
        if (_state.value.summarizing) return
        summaryJob?.cancel()
        summaryJob = viewModelScope.launch(io) {
            _state.update { it.copy(summarizing = true) }
            val summary = summarizer.summarize(_state.value.messages)
            _state.update { it.copy(summarizing = false, summary = summary) }
        }
    }

    override fun onCleared() {
        super.onCleared()
        (suggester as? AutoCloseable)?.close()
        (summarizer as? AutoCloseable)?.close()
        (replier as? AutoCloseable)?.close()
    }

    private fun append(author: Author, text: String, mood: Mood? = null, intent: Intent? = null) {
        val message = Message(id = nextId++, author = author, text = text, sentAt = clock(), mood = mood, intent = intent)
        _state.update { it.copy(messages = it.messages + message) }
    }
}
