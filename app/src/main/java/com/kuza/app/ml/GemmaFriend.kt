package com.kuza.app.ml

import android.content.Context
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ResponseFormat
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import com.kuza.app.domain.Message
import com.kuza.app.domain.ModelBacked
import com.kuza.app.domain.ModelStatus
import com.kuza.app.domain.Replier
import com.kuza.app.domain.Reply
import com.kuza.app.domain.ReplyCleaner
import com.kuza.app.domain.ReplyRules
import com.kuza.app.domain.ReplyShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Week 4: the friend becomes a model. Gemma 4 E2B (2.3B effective parameters, 5.1B with its
 * per-layer embeddings, Apache 2.0) runs on the phone through LiteRT-LM, behind the same [Replier]
 * seam the scripted friend filled in week 1. The ViewModel and the screen did not change their
 * minds about anything; they changed one line in the factory.
 *
 * Artifact: com.google.ai.edge.litertlm:litertlm-android:0.19.0. Model: gemma-4-E2B-it.litertlm
 * from huggingface.co/litert-community/gemma-4-E2B-it-litert-lm, 2.58 GB, which is not in the
 * APK and never will be. It is installed into the app's files directory by hand (see README).
 *
 * House rules that are ours this time: one engine per process, created on first use because
 * initialize() can take seconds; one background thread owns the engine and every conversation
 * (the runtime is not thread safe); every reply is its own short conversation, prefilled with the
 * window [ReplyRules.prompt] allows; and if the model file is missing, [fallback] answers and
 * [status] says so. The app keeps working on every phone. It just does not keep thinking.
 *
 * Week 5: the line comes back as JSON with a mood and an intent, and the shape is enforced while the
 * model samples, not checked afterwards: `enableResponseFormat = true` on the conversation turns on
 * LiteRT-LM's constrained decoder (LLGuidance), and `ResponseFormat.json(ReplyShape.SCHEMA)` on the
 * message masks every token to the schema. This has been in the Kotlin artifact since 0.18.0
 * (Oct 2026) and is not yet in the Kotlin getting-started docs; we read it in the 0.19.0 sources.
 * [ReplyShape.parse] still stands at the exit, because the fallback and the token cap do not go
 * through the grammar.
 *
 * Week 6: what is inside the `text` string goes through [ReplyCleaner], with the transcript, before it
 * is shown. The grammar constrains the envelope. It has no opinion about the letter.
 *
 * Week 7: the engine call moved into [generate], so that [KoogFriend]'s agent can own the prompt
 * while this class keeps the model. [replyTyped] is unchanged in what it does, and is now the rung
 * the agent steps down to when the model is not ready.
 */
class GemmaFriend(
    context: Context,
    private val fallback: Replier,
    private val modelFile: File = File(context.filesDir, MODEL_FILE),
    private val cacheDir: File = context.cacheDir,
    private val contextTokens: Int = CONTEXT_TOKENS,
) : Replier, ModelBacked, AutoCloseable {

    private val _status = MutableStateFlow<ModelStatus>(
        if (modelFile.isFile) ModelStatus.Loading else ModelStatus.NotInstalled,
    )
    override val status: StateFlow<ModelStatus> = _status.asStateFlow()

    /** The one thread the native runtime is allowed to hear from. */
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "kuza-inference") }
    private val inference: CoroutineDispatcher = executor.asCoroutineDispatcher()

    private val lock = Mutex()

    @Volatile
    private var engine: Engine? = null

    /** The ViewModel calls this once at start, so the load happens while you type the first line. */
    override suspend fun warmUp() {
        if (!modelFile.isFile) return
        withContext(inference) { lock.withLock { if (engine == null) load() } }
    }

    /** The plain seam from week 1: the typed line with the shape dropped. */
    override suspend fun reply(transcript: List<Message>): String? = replyTyped(transcript)?.text

    override suspend fun replyTyped(transcript: List<Message>): Reply? {
        val prompt = ReplyRules.prompt(transcript) ?: return null
        val raw = try {
            generate(ReplyRules.SYSTEM + " " + ReplyShape.SYSTEM, prompt)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemma declined to reply", e)
            return null
        }
        // No model on this phone, or one that would not load: the script answers, as in week 4.
        if (raw == null) return fallback.replyTyped(transcript)
        // Week 6: the cleaner reads the transcript to catch an echo, and tells the log which rules
        // fired. Rule names only. The reply itself never goes to logcat.
        return ReplyShape.parse(raw, transcript) { logCleaning(TAG, it) }
    }

    /**
     * Week 7: one turn of the model, with the walls and nothing else. [system] says who the model is,
     * [prompt] is the one message it reads, and what comes back is the raw JSON the week 5 grammar
     * allowed, unparsed and uncleaned. Null means there is no model on this phone to ask (no file, or
     * a load that failed); the caller decides who answers instead. A runtime failure throws.
     *
     * This is the seam inside the seam. Weeks 4 to 6 called the engine from [replyTyped] directly.
     * An agent framework wants to own the prompt, so the engine now has a door of its own, and the
     * constrained decoder, the token cap and the one-thread rule stay on this side of it.
     */
    suspend fun generate(system: String, prompt: String): String? {
        if (!modelFile.isFile) return null
        return withContext(inference) {
            lock.withLock {
                val active = engine ?: load() ?: return@withLock null
                val conversation = active.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        samplerConfig = SamplerConfig(topK = 40, topP = 0.9, temperature = 0.8),
                        maxOutputToken = ReplyShape.MAX_OUTPUT_TOKENS,
                        // Gemma 4 can think before it speaks. A friend in a chat does not get to.
                        thinkingConfig = ThinkingConfig(enableThinking = false),
                        // Week 5: wake the constrained decoder for this conversation. Without this line,
                        // passing a responseFormat below throws IllegalArgumentException.
                        enableResponseFormat = true,
                    ),
                )
                try {
                    val raw = StringBuilder()
                    // The Flow carries chunks; each Message's toString() is its text. With the schema
                    // attached, the chunks add up to one JSON object and nothing else.
                    conversation.sendMessageAsync(
                        prompt,
                        responseFormat = ResponseFormat.json(ReplyShape.SCHEMA),
                    ).collect { chunk -> raw.append(chunk.toString()) }
                    raw.toString()
                } finally {
                    // Cancelled from the ViewModel or not, the native side must be told to stop.
                    runCatching { conversation.cancelProcess() }
                    runCatching { conversation.close() }
                }
            }
        }
    }

    /** Runs on [inference] under [lock]. Returns null, and records why, when the engine will not come up. */
    private fun load(): Engine? {
        // One honest failure is enough. Retrying a 2.6 GB load on every message punishes the user twice.
        if (_status.value is ModelStatus.Failed) return null
        _status.value = ModelStatus.Loading
        val started = System.currentTimeMillis()
        val created = Engine(
            EngineConfig(
                modelPath = modelFile.absolutePath,
                // CPU this week. GPU needs two manifest entries and a more careful article.
                backend = Backend.CPU(),
                maxNumTokens = contextTokens,
                cacheDir = cacheDir.absolutePath,
            ),
        )
        return try {
            created.initialize()
            engine = created
            _status.value = ModelStatus.Ready(modelFile.name, System.currentTimeMillis() - started)
            created
        } catch (e: Exception) {
            Log.e(TAG, "Loading ${modelFile.name} failed", e)
            // Do not close an engine whose initialize threw; the runtime says that throws too.
            _status.value = ModelStatus.Failed(e.message ?: e.javaClass.simpleName)
            null
        }
    }

    /**
     * Releases the model. The ViewModel calls this from onCleared, after its scope (and any reply in
     * flight) has been cancelled. The close is queued on the inference thread so it runs after that
     * reply's finally block: conversation first, engine second, each exactly once.
     */
    override fun close() {
        val current = engine ?: return
        engine = null
        executor.execute {
            runCatching { current.close() }.onFailure { Log.w(TAG, "Closing the engine failed", it) }
        }
        executor.shutdown()
    }

    companion object {
        private const val TAG = "GemmaFriend"

        /** The file name LiteRT Community publishes. Put it in filesDir and the friend wakes up. */
        const val MODEL_FILE = "gemma-4-E2B-it.litertlm"

        /** KV cache size. Gemma 4 can hold 128K; a chat window of 500 tokens does not need to pay for it. */
        const val CONTEXT_TOKENS = 1024
    }
}

/** Week 6's log line, shared since week 7: which rules fired, never what was said. */
internal fun logCleaning(tag: String, cleaned: ReplyCleaner.Cleaned) {
    when (cleaned) {
        is ReplyCleaner.Cleaned.Rejected -> Log.i(tag, "reply refused: ${cleaned.reason} after ${cleaned.fixes}")
        is ReplyCleaner.Cleaned.Line -> if (cleaned.fixes.isNotEmpty()) Log.i(tag, "reply repaired: ${cleaned.fixes}")
    }
}
