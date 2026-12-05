package com.kuza.app.ml

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.functionalStrategy
import ai.koog.agents.core.tools.ToolDescriptor
import ai.koog.prompt.Prompt
import ai.koog.prompt.dsl.ModerationResult
import ai.koog.prompt.executor.clients.LLMClient
import ai.koog.prompt.executor.llms.MultiLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.message.ResponseMetaInfo
import ai.koog.utils.time.KoogClock
import android.util.Log
import com.kuza.app.domain.Author
import com.kuza.app.domain.Embedder
import com.kuza.app.domain.MemoryRules
import com.kuza.app.domain.Message
import com.kuza.app.domain.ModelBacked
import com.kuza.app.domain.ModelStatus
import com.kuza.app.domain.Persona
import com.kuza.app.domain.PersonaRules
import com.kuza.app.domain.Recall
import com.kuza.app.domain.Replier
import com.kuza.app.domain.Reply
import com.kuza.app.domain.ReplyShape
import com.kuza.app.domain.NoEmbedder
import com.kuza.app.domain.SemanticMemory
import com.kuza.app.domain.Turn
import kotlinx.coroutines.CancellationException
import ai.koog.prompt.message.Message as KoogMessage

/**
 * Week 7: a character with a memory, run by a Koog agent. Artifact: ai.koog:agents-core:1.3.0
 * (JetBrains, Apache 2.0, published 23 September 2026; stable core since 1.0 in May 2026).
 *
 * Three small things live in this file, and the article is about how small they are.
 *
 * [OnDevice] and [GEMMA_4_E2B] tell Koog which model it is driving. Koog routes by provider, so the
 * phone gets a provider of its own.
 *
 * [GemmaClient] is the adapter: Koog's [LLMClient] on one side, week 4's engine on the other. Koog
 * 1.3.0 ships a client for LiteRT-LM (ai.koog:prompt-executor-litert-client, beta). We read it and
 * did not use it, for two reasons that are both in its source. It is built against litertlm-android
 * 0.11.0, and its ConversationConfig carries a sampler, a system instruction and tools: no
 * responseFormat, no output token cap, no thinking switch. Taking it would mean taking down the
 * week 5 fence to put up a framework. So the client is ours, and it calls [GemmaFriend.generate],
 * where the fence already stands.
 *
 * [friendAgent] is the agent: a persona as the system prompt, a functional strategy that lays out
 * the remembered turns and asks once. No tools. No loop. One model call per run.
 *
 * Week 8: retrieval before reply. Week 7's article said retrieval would plug in as a tool. It did
 * not. A tool is something the model decides to call, and this model is a 2B one answering under a
 * JSON grammar with no tool channel ([GemmaClient] refuses tools outright). So the code opens the
 * book on every reply ([KoogFriend.replyTyped]), and the agent is handed the page as part of its
 * [Recall]. The strategy below grew by one line.
 */
data object OnDevice : LLMProvider("kuza-litertlm", "LiteRT-LM on this phone")

/** The model the agent is configured with. The numbers are Kuza's limits, not Gemma's. */
val GEMMA_4_E2B: LLModel = LLModel(
    provider = OnDevice,
    id = GemmaFriend.MODEL_FILE,
    capabilities = listOf(LLMCapability.Completion),
    contextLength = GemmaFriend.CONTEXT_TOKENS.toLong(),
    maxOutputTokens = ReplyShape.MAX_OUTPUT_TOKENS.toLong(),
)

/**
 * Koog's prompt in, the model's raw JSON out. The prompt arrives as a list of role-tagged messages.
 * It leaves as one system instruction and one user message, written the way week 4 wrote it, with
 * the friend's own name on the friend's lines.
 *
 * Flattening is a choice, not a shortcut. The other way is to seed a fresh conversation with the
 * earlier turns through `ConversationConfig.initialMessages`, and Koog's own LiteRT session says in
 * a comment that doing so repeatedly crashed natively for them. We have not reproduced that, and
 * we have not needed to: one message per reply is the path weeks 4 to 6 already exercised.
 */
class GemmaClient(
    private val gemma: GemmaFriend,
    private val speaker: String,
) : LLMClient() {

    override suspend fun execute(prompt: Prompt, model: LLModel, tools: List<ToolDescriptor>): KoogMessage.Assistant {
        // Week 7 has no tools. If a later week registers one and forgets this client, it should not
        // be dropped on the floor in silence.
        require(tools.isEmpty()) { "GemmaClient does not offer tools to the model yet. Got ${tools.size}." }

        val system = prompt.messages
            .filterIsInstance<KoogMessage.System>()
            .joinToString(" ") { it.textContent() }
        val turns = prompt.messages.mapNotNull { message ->
            when (message) {
                is KoogMessage.User -> Turn(Author.You, message.textContent())
                is KoogMessage.Assistant -> Turn(Author.Friend, message.textContent())
                else -> null
            }
        }
        val raw = gemma.generate(system, PersonaRules.chat(speaker, turns))
            ?: error("There is no model on this phone to ask.")
        return KoogMessage.Assistant(raw, ResponseMetaInfo.create(KoogClock.System, modelId = model.id))
    }

    override suspend fun moderate(prompt: Prompt, model: LLModel): ModerationResult =
        throw UnsupportedOperationException("There is no moderation model on this phone.")

    override fun llmProvider(): LLMProvider = OnDevice

    /** The engine belongs to [GemmaFriend], which closes it. This client owns nothing. */
    override fun close() = Unit
}

/**
 * The agent. Each `run` starts from the system prompt alone: Koog builds a fresh context from the
 * agent's config every time, so nothing is carried from one run to the next. The memory is the
 * [Recall] we hand it at the door, laid out as user and assistant turns, and then the one question.
 */
fun friendAgent(executor: PromptExecutor, persona: Persona): AIAgent<Recall, String> = AIAgent(
    promptExecutor = executor,
    llmModel = GEMMA_4_E2B,
    strategy = functionalStrategy<Recall, String>("friend") { recall ->
        appendPrompt {
            // Week 8: what was fetched from the book, as a second system message. GemmaClient joins
            // system messages into the one instruction the engine takes. Nothing fetched, nothing added.
            MemoryRules.note(recall.remembered)?.let { system(it) }
            recall.earlier.forEach { turn ->
                if (turn.author == Author.You) user(turn.text) else assistant(turn.text)
            }
        }
        requestLLM(recall.asking).textContent()
    },
    systemPrompt = PersonaRules.system(persona),
)

/**
 * The [Replier] the screen talks to from week 7. One line changed in the factory to put it there.
 *
 * The ladder, top to bottom: the agent with a persona; if the model is not ready, [GemmaFriend] as
 * it was in week 6; and behind that, [GemmaFriend]'s own fallback, the script from week 1. Every
 * rung answers the same seam, so the app still works on every phone.
 */
class KoogFriend(
    private val gemma: GemmaFriend,
    private val persona: Persona = Persona.Juma,
    /** Week 8: what turns a line into a vector. [NoEmbedder] means a window and no book, as in week 7. */
    private val embedder: Embedder = NoEmbedder,
) : Replier, ModelBacked by gemma, AutoCloseable {

    private val agent = friendAgent(MultiLLMPromptExecutor(GemmaClient(gemma, persona.name)), persona)

    // Week 8: scores go to the log so the floor can be tuned. Numbers only. Never the lines.
    private val memory = SemanticMemory(embedder) { scores ->
        if (scores.isNotEmpty()) Log.i(TAG, "memory scores (floor ${MemoryRules.MIN_SCORE}): ${scores.sorted()}")
    }

    override suspend fun reply(transcript: List<Message>): String? = replyTyped(transcript)?.text

    override suspend fun replyTyped(transcript: List<Message>): Reply? {
        val recall = PersonaRules.recall(transcript) ?: return null

        // Safe to call again: it loads once, and returns at once when there is no file to load.
        gemma.warmUp()
        if (gemma.status.value !is ModelStatus.Ready) return gemma.replyTyped(transcript)

        // Week 8: retrieval before reply, decided by the code, not the model. A book that cannot be
        // opened costs the friend his long memory for this line, not his voice.
        val remembered = try {
            memory.recollect(transcript, recall)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The book would not open", e)
            emptyList()
        }

        val raw = try {
            agent.run(recall.copy(remembered = remembered))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "The agent declined to reply", e)
            return null
        }
        // Weeks 5 and 6, unchanged and still last: the gate, then the cleaner, who now knows his name.
        return ReplyShape.parse(raw, transcript, speaker = persona.name) { logCleaning(TAG, it) }
    }

    override fun close() {
        (embedder as? AutoCloseable)?.close()
        gemma.close()
    }

    private companion object {
        const val TAG = "KoogFriend"
    }
}
