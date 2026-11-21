package com.kuza.app.domain

/** Who wrote a line. Week 1 has two people. Later weeks add more without touching the screen. */
enum class Author { You, Friend }

data class Message(
    val id: Long,
    val author: Author,
    val text: String,
    val sentAt: Long,
    /** Week 5: how the friend meant it, when the friend said. Null for your lines and for a script that did not say. */
    val mood: Mood? = null,
    /** Week 5: what the friend was doing with the line. Null means nobody said, so the app assumes nothing. */
    val intent: Intent? = null,
)

/**
 * The seam. Everything that will ever decide what the other side says lives behind this one
 * method. Week 1 fills it with a script. Later weeks fill it with a model, then an agent.
 * The screen never finds out.
 */
fun interface Replier {
    /** Returns the friend's next line, or null to stay quiet. */
    suspend fun reply(transcript: List<Message>): String?

    /**
     * Week 5: the same line with its mood and intent attached. The default wraps the plain line
     * with nothing attached, so a [Replier] that only knows how to talk (the script from week 1)
     * does not have to learn anything. A model that can say how it meant a thing overrides this.
     */
    suspend fun replyTyped(transcript: List<Message>): Reply? = reply(transcript)?.let { Reply(it) }
}
