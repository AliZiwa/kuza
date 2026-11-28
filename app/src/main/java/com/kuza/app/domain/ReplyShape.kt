package com.kuza.app.domain

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Week 5: the friend's line comes back with two more fields, and the set of allowed values for each
 * is closed. Four moods and four intents, in lower case, is the whole vocabulary. The model does not
 * get to add a fifth. The JSON names are the enum names in lower case, stated once per constant so
 * the schema the decoder enforces and the enum the parser accepts cannot drift apart quietly.
 */
@Serializable
enum class Mood {
    @SerialName("warm") Warm,
    @SerialName("teasing") Teasing,
    @SerialName("curious") Curious,
    @SerialName("tired") Tired,
}

/** What the line is doing. [wantsAnswer] is what the app does with it: chips, or no chips. */
@Serializable
enum class Intent(val wantsAnswer: Boolean) {
    @SerialName("answer") Answer(wantsAnswer = false),
    @SerialName("question") Question(wantsAnswer = true),
    @SerialName("suggestion") Suggestion(wantsAnswer = true),
    @SerialName("farewell") Farewell(wantsAnswer = false),
}

/** The friend's next line, with how it was meant. Mood and intent are null when nobody said. */
data class Reply(
    val text: String,
    val mood: Mood? = null,
    val intent: Intent? = null,
)

/**
 * The shape rules: what the decoder is told to enforce and what the parser agrees to accept. They
 * are the same three fields, written twice on purpose. The grammar is the fence around the model;
 * the parser is the gate at the exit. A fence can be missing (the fallback script, a runtime that
 * threw, an output cut off at the token cap). The gate is never missing.
 */
object ReplyShape {
    /**
     * The JSON Schema handed to LiteRT-LM's constrained decoder (LLGuidance underneath). Every
     * token the model samples is masked to keep the output inside this. The enum lists must match
     * the [SerialName] values above, and the test for that is in ReplyShapeTest.
     */
    val SCHEMA: String = """
        {
          "type": "object",
          "properties": {
            "text": { "type": "string" },
            "mood": { "type": "string", "enum": ["warm", "teasing", "curious", "tired"] },
            "intent": { "type": "string", "enum": ["answer", "question", "suggestion", "farewell"] }
          },
          "required": ["text", "mood", "intent"],
          "additionalProperties": false
        }
    """.trimIndent()

    /** Told to the model on top of [ReplyRules.SYSTEM], so the grammar is not the only thing asking. */
    const val SYSTEM = "Answer as one JSON object with exactly three keys: text (your line, at most 20 words), " +
        "mood (one of warm, teasing, curious, tired) and intent (answer if you are responding, question " +
        "if you are asking them something, suggestion if you are proposing something to do, farewell if " +
        "you are signing off)."

    /**
     * The hard stop for the engine. Week 4 allowed 48 tokens for a line. The envelope around the
     * line costs about 20 more, so the cap is sized to the schema, not to the sentence. A cap that is
     * too small cuts the JSON mid-string, the gate rejects it, and the friend goes quiet for no reason.
     */
    const val MAX_OUTPUT_TOKENS = 72

    /** Strict on purpose: unknown keys throw, unknown enum values throw, missing keys throw. */
    private val json = Json {
        ignoreUnknownKeys = false
        coerceInputValues = false
        isLenient = false
    }

    @Serializable
    private data class Envelope(val text: String, val mood: Mood, val intent: Intent)

    /**
     * What the screen may use: a [Reply] whose text passed [ReplyCleaner.clean] and whose mood and
     * intent are in the closed sets, or null. Null means the model said something the app did not
     * agree to show, and the friend stays quiet rather than posting a stranger's handwriting.
     * [transcript] lets the cleaner catch an echo; [report] hears what was fixed or why it was refused.
     * Week 7: [speaker] is the friend's own name, so the cleaner can catch a line signed with it.
     */
    fun parse(
        raw: String,
        transcript: List<Message> = emptyList(),
        speaker: String? = null,
        report: (ReplyCleaner.Cleaned) -> Unit = {},
    ): Reply? {
        val envelope = try {
            json.decodeFromString(Envelope.serializer(), raw.trim())
        } catch (e: SerializationException) {
            return null
        } catch (e: IllegalArgumentException) {
            return null
        }
        // Week 6: the grammar vouched for the envelope. Nobody has vouched for what is inside the string.
        val cleaned = ReplyCleaner.clean(envelope.text, transcript, speaker).also(report)
        val line = cleaned as? ReplyCleaner.Cleaned.Line ?: return null
        return Reply(line.text, envelope.mood, envelope.intent)
    }
}
