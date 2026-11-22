package com.kuza.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Week 4: the two gates around the model, tested without a model. */
class ReplyRulesTest {

    private fun you(id: Long, text: String) = Message(id, Author.You, text, sentAt = id)
    private fun them(id: Long, text: String) = Message(id, Author.Friend, text, sentAt = id)

    @Test
    fun `no prompt for an empty chat or when the friend spoke last`() {
        assertNull(ReplyRules.prompt(emptyList()))
        assertNull(ReplyRules.prompt(listOf(you(1, "hi"), them(2, "eh"))))
    }

    @Test
    fun `the prompt names both sides, oldest first, and asks for the friend's line`() {
        val prompt = ReplyRules.prompt(listOf(you(1, "I lost the keys"), them(2, "Again?"), you(3, "Again.")))!!
        assertTrue(prompt.contains("You: I lost the keys\nFriend: Again?\nYou: Again.\n"))
        assertTrue(prompt.trimEnd().endsWith("Write Friend's next line."))
    }

    @Test
    fun `the window keeps the newest lines and trims from the head`() {
        val many = (1L..30L).map { you(it, "line $it") }
        val prompt = ReplyRules.prompt(many)!!
        assertTrue(prompt.contains("line 30"))
        assertTrue(!prompt.contains("line ${30 - ReplyRules.WINDOW}\n"))
    }

    @Test
    fun `a line longer than the budget still goes through when it is the only line`() {
        val long = you(1, "x".repeat(ReplyRules.MAX_CHARS * 2))
        assertTrue(ReplyRules.prompt(listOf(long))!!.contains("x".repeat(ReplyRules.MAX_CHARS * 2)))
    }

    @Test
    fun `clean strips labels, quotes and extra lines`() {
        assertEquals("Eh, tell me more.", ReplyRules.clean("Friend: \"Eh, tell me more.\"\nYou: and then"))
        assertEquals("Okay.", ReplyRules.clean("\n\n  *Okay.*  \n"))
    }

    @Test
    fun `clean returns null when the model said nothing usable`() {
        assertNull(ReplyRules.clean(""))
        assertNull(ReplyRules.clean("   \n \n"))
    }

    @Test
    fun `clean cuts a paragraph at a sentence end inside the limit`() {
        val sentence = "This is a sentence of a normal length that ends here."
        val raw = (sentence + " ").repeat(6)
        val cleaned = ReplyRules.clean(raw)!!
        assertTrue(cleaned.length <= ReplyRules.MAX_CHARS_OUT)
        assertTrue(cleaned.endsWith("."))
        assertTrue(cleaned.startsWith(sentence))
    }

    @Test
    fun `clean cuts a run-on with an ellipsis when no sentence end fits`() {
        // Week 6: distinct words. The same word a hundred times is now a loop, and is cut as one.
        val cleaned = ReplyRules.clean((1..100).joinToString(" ") { "word$it" })!!
        assertTrue(cleaned.length <= ReplyRules.MAX_CHARS_OUT + 3)
        assertTrue(cleaned.endsWith("..."))
    }
}
