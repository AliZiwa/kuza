package com.kuza.app.domain

import kotlinx.coroutines.flow.StateFlow

/**
 * Week 4: where the friend's brain is, in words the screen can show. The [Replier] seam does not
 * change this week. What changes is that the thing behind it now takes seconds to wake up, costs
 * gigabytes, and might not be on the phone at all. Those facts need a place in the state.
 */
sealed interface ModelStatus {
    /** No model file on this phone. The scripted friend answers, and the screen says so. */
    data object NotInstalled : ModelStatus

    /** The weights are being mapped into memory. The first reply waits for this. */
    data object Loading : ModelStatus

    /** The model answered the roll call. [loadMs] is what the wait cost, so nobody has to guess. */
    data class Ready(val modelName: String, val loadMs: Long) : ModelStatus

    /** The file is there and the engine still refused. [reason] is for the log and the card. */
    data class Failed(val reason: String) : ModelStatus
}

/** A [Replier] that has a model behind it and is willing to say how the model is doing. */
interface ModelBacked {
    val status: StateFlow<ModelStatus>

    /** Load the model now, so the first reply does not pay for it. Safe to call more than once. */
    suspend fun warmUp()
}

/**
 * The rules around the model, pure and tested without a device. [prompt] decides what the model
 * may read; [clean] decides what the screen may show. The model sits between the two gates, same
 * as weeks 2 and 3. A language model may answer in a thousand shapes; the friend gets one line.
 */
object ReplyRules {
    /** The friend remembers the last dozen lines. Enough for a chat, cheap enough to prefill every turn. */
    const val WINDOW = 12

    /**
     * Characters, newest lines first. Roughly 500 tokens of chat, prefilled on every reply, so this
     * number is a latency budget as much as a context budget: on an S26 Ultra CPU prefill runs at
     * about 557 tokens per second, so this costs under a second before the first token.
     */
    const val MAX_CHARS = 2_000

    /** A chat line, not a paragraph. Anything longer is cut at the last sentence end that fits. */
    const val MAX_CHARS_OUT = 160

    /** The hard stop given to the engine. 48 tokens is about two short sentences of English. */
    const val MAX_OUTPUT_TOKENS = 48

    /** Who the model is told it is. Short lines, plain text, in character, no stage directions. */
    const val SYSTEM = "You are the user's old friend in a casual chat app. Reply with one short, " +
        "warm, slightly dry line of at most 20 words. Plain text only: no lists, no emoji, no " +
        "quotation marks, no name labels, no explanations of what you are doing."

    private val labels = Regex("""^\s*(friend|you|assistant|model)\s*:\s*""", RegexOption.IGNORE_CASE)

    /** The names the model reads, one line per message, oldest first. */
    fun name(author: Author): String = when (author) {
        Author.You -> "You"
        Author.Friend -> "Friend"
    }

    /**
     * The prompt for the friend's next line, or null when there is nothing to answer: an empty
     * chat, or a chat where the friend spoke last. The window is trimmed from the head, never the
     * tail, because the newest line is the one being answered.
     */
    fun prompt(transcript: List<Message>): String? {
        val last = transcript.lastOrNull() ?: return null
        if (last.author != Author.You) return null

        val lines = transcript.takeLast(WINDOW).map { "${name(it.author)}: ${it.text.trim()}" }
        var budget = MAX_CHARS
        val kept = ArrayList<String>(lines.size)
        for (line in lines.asReversed()) {
            budget -= line.length + 1
            if (budget < 0 && kept.isNotEmpty()) break
            kept += line
        }
        return buildString {
            append("Here is the chat so far.\n\n")
            kept.asReversed().forEach { append(it).append('\n') }
            append("\nWrite Friend's next line.")
        }
    }

    /**
     * What the screen may show: the first non-empty line, without a role label or wrapping quotes,
     * cut at [MAX_CHARS_OUT] on a sentence end if one exists. Null means the model said nothing
     * usable, and the friend stays quiet rather than posting noise.
     */
    fun clean(raw: String): String? {
        val line = raw.lineSequence()
            .map { it.replace(labels, "").trim().trim('"', '“', '”', '*') }
            .firstOrNull { it.isNotEmpty() } ?: return null
        if (line.length <= MAX_CHARS_OUT) return line
        val head = line.take(MAX_CHARS_OUT)
        val end = head.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (end >= MAX_CHARS_OUT / 2) head.substring(0, end + 1) else head.trimEnd() + "..."
    }
}
