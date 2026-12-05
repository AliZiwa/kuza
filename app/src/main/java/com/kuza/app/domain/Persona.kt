package com.kuza.app.domain

/**
 * Week 7: the friend gets a name, a life, and a manner. Until now the model was told it was "the
 * user's old friend", which is a role. A persona is a person: somebody in particular, who would say
 * some things and not others.
 *
 * The name is used in three places that must agree: the system prompt, the labels in the chat the
 * model reads, and the label rule in [ReplyCleaner]. So the name is validated here, once, where it
 * is born: one word, letters only. A name with a colon or a space in it would break the labels
 * quietly, and quiet is the expensive way to break.
 */
data class Persona(
    val name: String,
    /** Who this is to the user. Completes the sentence "You are [name], ...". */
    val about: String,
    /** How they talk. Completes the sentence "You are ...". */
    val manner: String,
) {
    init {
        require(name.length in 2..PersonaRules.MAX_NAME && name.all { it.isLetter() }) {
            "A persona's name is one word of letters, 2 to ${PersonaRules.MAX_NAME} long. Got: \"$name\""
        }
        require(about.isNotBlank() && manner.isNotBlank()) { "A persona needs a life and a manner." }
        require(about.length + manner.length <= PersonaRules.MAX_PERSONA_CHARS) {
            "A persona is paid for on every reply. Keep about + manner under ${PersonaRules.MAX_PERSONA_CHARS} characters."
        }
    }

    companion object {
        /** The friend Kuza ships with. */
        val Juma = Persona(
            name = "Juma",
            about = "the user's oldest friend, who runs a small hardware shop and has an opinion about everything",
            manner = "warm, slightly dry, quick to tease, and slow to give advice nobody asked for",
        )
    }
}

/** One remembered line: who said it, and the words the screen showed. */
data class Turn(val author: Author, val text: String)

/**
 * What the friend is handed for one reply: the lines it may remember, oldest first, and the line it
 * must answer. This is the whole of the friend's memory. Nothing is kept between replies, so what
 * is not in here was never said, as far as the model knows.
 */
data class Recall(
    val earlier: List<Turn>,
    val asking: String,
    /**
     * Week 8: lines of yours that fell out of [earlier] and were fetched back because they bear on
     * [asking]. Empty for a short chat, a phone with no embedding model, or a question that nothing
     * old has anything to say about. See [MemoryRules].
     */
    val remembered: List<Turn> = emptyList(),
)

/**
 * The rules around the persona, pure and tested without a device or an agent framework. [system]
 * says who the model is, [recall] says what it may remember, and [chat] says how that memory is
 * written down for a model that reads one message at a time.
 */
object PersonaRules {
    const val MAX_NAME = 16

    /**
     * The persona is prefilled on every reply, in front of the chat. 240 characters is about 60
     * tokens: roughly a tenth of a second on the week 4 numbers, paid every single turn.
     */
    const val MAX_PERSONA_CHARS = 240

    /** The same window as week 4. A short memory, on purpose: see [ReplyRules.WINDOW]. */
    const val WINDOW = ReplyRules.WINDOW

    /** The same character budget as week 4, newest lines first. See [ReplyRules.MAX_CHARS]. */
    const val MAX_CHARS = ReplyRules.MAX_CHARS

    /** What every persona is told about the line itself. The persona changes; these do not. */
    const val LINE = "Reply with one short line of at most 20 words. Plain text only: no lists, no " +
        "emoji, no quotation marks, no name labels, no explanations of what you are doing."

    /** Who the model is told it is, then the line rules, then the week 5 envelope. In that order. */
    fun system(persona: Persona): String =
        "You are ${persona.name}, ${persona.about}. You are ${persona.manner}. " +
            "You are talking with the user in a casual chat app. " +
            LINE + " " + ReplyShape.SYSTEM

    /**
     * What the friend may remember for this reply, or null when there is nothing to answer: an
     * empty chat, or a chat where the friend spoke last. The window is trimmed from the head, never
     * the tail, and the line being answered is never trimmed at all.
     *
     * The memory is cut from the transcript on the screen, not kept by the agent. The transcript
     * holds what [ReplyCleaner] allowed, so the friend remembers what you saw, not what it tried.
     */
    fun recall(transcript: List<Message>): Recall? {
        val last = transcript.lastOrNull() ?: return null
        if (last.author != Author.You) return null

        var budget = MAX_CHARS - last.text.length
        val kept = ArrayList<Turn>()
        for (message in transcript.dropLast(1).takeLast(WINDOW - 1).asReversed()) {
            val text = message.text.trim()
            budget -= text.length + 1
            if (budget < 0) break
            kept += Turn(message.author, text)
        }
        return Recall(earlier = kept.asReversed(), asking = last.text.trim())
    }

    /** The label a line is written under in the chat the model reads. */
    fun label(author: Author, name: String): String = when (author) {
        Author.You -> "You"
        Author.Friend -> name
    }

    /**
     * The chat as one message, oldest line first, each under its speaker's label, ending with the
     * instruction. Week 4's shape, with the friend's own name where "Friend" used to be.
     */
    fun chat(name: String, turns: List<Turn>): String = buildString {
        append("Here is the chat so far.\n\n")
        turns.forEach { append(label(it.author, name)).append(": ").append(it.text).append('\n') }
        append("\nWrite ").append(name).append("'s next line.")
    }
}
