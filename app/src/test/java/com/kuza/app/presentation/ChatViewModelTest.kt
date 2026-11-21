package com.kuza.app.presentation

import com.kuza.app.domain.Author
import com.kuza.app.domain.Intent
import com.kuza.app.domain.Message
import com.kuza.app.domain.Mood
import com.kuza.app.domain.Reply
import com.kuza.app.domain.ModelBacked
import com.kuza.app.domain.ModelStatus
import com.kuza.app.domain.Replier
import com.kuza.app.domain.ScriptedFriend
import com.kuza.app.domain.Suggester
import com.kuza.app.domain.Summarizer
import com.kuza.app.domain.Summary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Week 2: chips appear after the friend speaks, and vanish the moment you answer. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    /** A suggester that echoes the friend's last line back as one chip, so we can see the plumbing. */
    private val echo = Suggester { transcript ->
        val last = transcript.last()
        if (last.author == Author.Friend) listOf("You said: ${last.text}") else emptyList()
    }

    /** Week 3: a summarizer that counts lines, so the ViewModel plumbing is visible without a model. */
    private val counter = Summarizer { transcript -> Summary.Bullets(listOf("${transcript.size} lines")) }

    /**
     * Week 4: a friend that claims a model. It flips to Ready when woken and answers "ready" after
     * that, so the plumbing between [ModelBacked.status], warmUp and ChatState is visible.
     */
    private class FakeModelFriend : Replier, ModelBacked {
        private val _status = MutableStateFlow<ModelStatus>(ModelStatus.Loading)
        override val status: StateFlow<ModelStatus> = _status
        var warmUps = 0
        override suspend fun warmUp() {
            warmUps++
            _status.value = ModelStatus.Ready("fake.litertlm", loadMs = 7)
        }
        override suspend fun reply(transcript: List<Message>): String? =
            if (_status.value is ModelStatus.Ready) "ready" else null
    }

    /** Week 5: a friend that says how it meant each line, with no model behind it. */
    private class TypedFriend(private val replies: List<Reply>) : Replier {
        private var turn = 0
        override suspend fun reply(transcript: List<Message>): String? = replyTyped(transcript)?.text
        override suspend fun replyTyped(transcript: List<Message>): Reply? = replies[turn++ % replies.size]
    }

    private fun viewModel(replier: Replier = ScriptedFriend(lines = listOf("eh"))) = ChatViewModel(
        replier = replier,
        suggester = echo,
        summarizer = counter,
        typingBeatMs = 0,
        clock = { 0L },
        io = dispatcher,
    )

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `chips arrive after the friend replies`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(ChatIntent.DraftChanged("hello"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        assertEquals(listOf("You said: eh"), vm.state.value.suggestions)
    }

    @Test
    fun `picking a chip sends it and clears the chips`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(ChatIntent.DraftChanged("hello"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        vm.onIntent(ChatIntent.PickSuggestion("You said: eh"))
        // Sent immediately, chips cleared immediately, before any new reply lands.
        assertTrue(vm.state.value.suggestions.isEmpty())
        assertEquals("You said: eh", vm.state.value.messages.last { it.author == Author.You }.text)
    }

    @Test
    fun `summarize puts the whole thread in front of the summarizer and the card in state`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(ChatIntent.DraftChanged("hello"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        vm.onIntent(ChatIntent.Summarize)
        advanceUntilIdle()
        assertEquals(Summary.Bullets(listOf("2 lines")), vm.state.value.summary)
        assertTrue(!vm.state.value.summarizing)
    }

    @Test
    fun `a scripted friend leaves the model line empty`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        assertEquals(null, vm.state.value.model)
    }

    @Test
    fun `a model-backed friend is woken once and its status lands in state`() = runTest(dispatcher) {
        val friend = FakeModelFriend()
        val vm = viewModel(replier = friend)
        advanceUntilIdle()
        assertEquals(1, friend.warmUps)
        assertEquals(ModelStatus.Ready("fake.litertlm", loadMs = 7), vm.state.value.model)
        vm.onIntent(ChatIntent.DraftChanged("hello"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        assertEquals("ready", vm.state.value.messages.last().text)
    }

    @Test
    fun `dismissing the card clears it`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(ChatIntent.Summarize)
        advanceUntilIdle()
        vm.onIntent(ChatIntent.DismissSummary)
        assertEquals(null, vm.state.value.summary)
    }

    @Test
    fun `a typed friend's mood and intent land on the message`() = runTest(dispatcher) {
        val vm = viewModel(replier = TypedFriend(listOf(Reply("Again?", Mood.Teasing, Intent.Question))))
        vm.onIntent(ChatIntent.DraftChanged("I lost the keys"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        val line = vm.state.value.messages.last()
        assertEquals(Author.Friend, line.author)
        assertEquals(Mood.Teasing, line.mood)
        assertEquals(Intent.Question, line.intent)
        // Your own line carries nothing.
        assertEquals(null, vm.state.value.messages.first().mood)
    }

    @Test
    fun `chips appear for a question and stay away after an answer or a farewell`() = runTest(dispatcher) {
        val vm = viewModel(
            replier = TypedFriend(
                listOf(
                    Reply("Send me the details?", Mood.Curious, Intent.Question),
                    Reply("Okay, I will look.", Mood.Warm, Intent.Answer),
                    Reply("Night.", Mood.Tired, Intent.Farewell),
                ),
            ),
        )
        for (expected in listOf(true, false, false)) {
            vm.onIntent(ChatIntent.DraftChanged("hello"))
            vm.onIntent(ChatIntent.Send)
            advanceUntilIdle()
            assertEquals(expected, vm.state.value.suggestions.isNotEmpty())
        }
    }

    @Test
    fun `a plain friend still gets chips, because nobody said otherwise`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(ChatIntent.DraftChanged("hello"))
        vm.onIntent(ChatIntent.Send)
        advanceUntilIdle()
        assertEquals(null, vm.state.value.messages.last().intent)
        assertTrue(vm.state.value.suggestions.isNotEmpty())
    }
}
