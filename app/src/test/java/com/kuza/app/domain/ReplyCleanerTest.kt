package com.kuza.app.domain

import com.kuza.app.domain.ReplyCleaner.Cleaned
import com.kuza.app.domain.ReplyCleaner.Fix
import com.kuza.app.domain.ReplyCleaner.Rejection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Week 6: every way the model dirties a line, one test each, no model required. */
class ReplyCleanerTest {

    private fun you(id: Long, text: String) = Message(id, Author.You, text, sentAt = id)
    private fun them(id: Long, text: String) = Message(id, Author.Friend, text, sentAt = id)

    private fun line(raw: String, transcript: List<Message> = emptyList()): Cleaned.Line =
        ReplyCleaner.clean(raw, transcript) as Cleaned.Line

    private fun rejected(raw: String, transcript: List<Message> = emptyList()): Cleaned.Rejected =
        ReplyCleaner.clean(raw, transcript) as Cleaned.Rejected

    @Test
    fun `a clean line passes untouched and reports no fixes`() {
        assertEquals(Cleaned.Line("Eh, tell me more.", emptySet()), ReplyCleaner.clean("Eh, tell me more."))
    }

    @Test
    fun `wrapping quotes come off without being called a fix`() {
        assertEquals(Cleaned.Line("Eh, tell me more.", emptySet()), ReplyCleaner.clean("  \"Eh, tell me more.\" "))
    }

    @Test
    fun `a thought block is removed, closed or not`() {
        val closed = line("<|channel>thought\nThey lost the keys again.\n<channel|>Again? You are not serious.")
        assertEquals("Again? You are not serious.", closed.text)
        assertEquals(setOf(Fix.Thought), closed.fixes)
        assertEquals(Rejection.Empty, rejected("<|channel>thought\nThey lost the keys and I should").reason)
    }

    @Test
    fun `the line ends at the first turn marker, Gemma 4 or Gemma 3 spelling`() {
        val four = line("Okay, and then what happened?<turn|>\n<|turn>user\nI found them.")
        assertEquals("Okay, and then what happened?", four.text)
        assertEquals(setOf(Fix.ControlToken), four.fixes)
        assertEquals("You are not serious.", line("You are not serious.<end_of_turn>").text)
        assertEquals("You are not serious.", line("<|turn>model\nYou are not serious.<turn|>").text)
    }

    @Test
    fun `a role label is stripped`() {
        val cleaned = line("Friend: Eh, tell me more.")
        assertEquals("Eh, tell me more.", cleaned.text)
        assertEquals(setOf(Fix.Label), cleaned.fixes)
    }

    @Test
    fun `an announcement is dropped whether it shares the line or sits above it`() {
        val same = line("Sure, here's a reply: Eh, tell me more.")
        assertEquals("Eh, tell me more.", same.text)
        assertEquals(setOf(Fix.Preamble), same.fixes)
        // The week 4 gate took the first non-empty line, which here is the announcement.
        assertEquals("Eh, tell me more.", line("Here is Friend's next line:\n\nEh, tell me more.").text)
    }

    @Test
    fun `a sentence that merely starts with here is left alone`() {
        assertEquals("Here is the thing: I lost mine too.", line("Here is the thing: I lost mine too.").text)
    }

    @Test
    fun `the model does not get to write your next line`() {
        val inline = line("Again? You: Again. Friend: Typical.")
        assertEquals("Again?", inline.text)
        assertEquals(setOf(Fix.SecondSpeaker), inline.fixes)
        assertEquals("Again?", line("Again?\nYou: Again.").text)
        val onlyYou = rejected("You: I lost the keys.")
        assertEquals(Rejection.Empty, onlyYou.reason)
        assertEquals(setOf(Fix.SecondSpeaker), onlyYou.fixes)
    }

    @Test
    fun `stage directions at the edges go, emphasis in the middle keeps its word`() {
        val acted = line("*laughs* You are not serious. *shakes head*")
        assertEquals("You are not serious.", acted.text)
        assertEquals(setOf(Fix.StageDirection), acted.fixes)
        assertEquals("That is so typical of you.", line("That is *so* typical of you.").text)
        assertEquals("Okay.", line("*Okay.*").text)
    }

    @Test
    fun `emoji are removed, including joined and flag sequences`() {
        val cleaned = line("You are not serious 😂😂 at all 👨‍👩‍👧 ❤️")
        assertEquals("You are not serious at all", cleaned.text)
        assertEquals(setOf(Fix.Emoji), cleaned.fixes)
        assertEquals(Rejection.Empty, rejected("😂😂😂").reason)
    }

    @Test
    fun `a loop is cut after its first telling`() {
        val word = line("We have a wide variety variety variety variety variety variety")
        assertEquals("We have a wide variety", word.text)
        assertEquals(setOf(Fix.Loop), word.fixes)
        assertEquals("That is so good", line("That is so good so good so good so good so").text)
        assertEquals("I was going to say", line("I was going to say a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a").text)
    }

    @Test
    fun `three in a row is emphasis, not a loop`() {
        val cleaned = line("No no no, you are not serious.")
        assertEquals("No no no, you are not serious.", cleaned.text)
        assertTrue(cleaned.fixes.isEmpty())
    }

    @Test
    fun `an echo of your last line or the friend's own last line is refused`() {
        val chat = listOf(you(1, "hi"), them(2, "I said the same thing last week."), you(3, "I lost the keys again!"))
        assertEquals(Rejection.Echo, rejected("I lost the keys again", chat).reason)
        assertEquals(Rejection.Echo, rejected("Friend: \"I said the same thing last week.\"", chat).reason)
        assertEquals("You lost the keys again?", line("You lost the keys again?", chat).text)
    }

    @Test
    fun `a short echo is two people saying okay`() {
        val chat = listOf(them(1, "Okay."), you(2, "Okay"))
        assertEquals("Okay.", line("Okay.", chat).text)
    }

    @Test
    fun `without a transcript the echo check is skipped`() {
        assertEquals("I lost the keys again", line("I lost the keys again").text)
    }

    @Test
    fun `nothing usable is refused as empty`() {
        assertEquals(Rejection.Empty, rejected("").reason)
        assertEquals(Rejection.Empty, rejected("  \n \n").reason)
        assertEquals(Rejection.Empty, rejected("\"...\"").reason)
        assertEquals(Rejection.Empty, rejected("<turn|>").reason)
    }

    @Test
    fun `a paragraph is cut at a sentence end and says so`() {
        val sentence = "This is a sentence of a normal length that ends here."
        val cleaned = line((sentence + " ").repeat(6))
        assertTrue(cleaned.text.length <= ReplyRules.MAX_CHARS_OUT)
        assertTrue(cleaned.text.endsWith("."))
        assertEquals(setOf(Fix.Length), cleaned.fixes)
    }

    @Test
    fun `everything at once, in order`() {
        val chat = listOf(you(1, "I lost the keys again"))
        val raw = "<|channel>thought\nBe dry.\n<channel|>Sure, here is my reply:\n" +
            "Friend: \"*sighs* Again? 🙄 You are not serious.\"\nYou: I am.<turn|>"
        val cleaned = line(raw, chat)
        assertEquals("Again? You are not serious.", cleaned.text)
        assertEquals(
            setOf(Fix.Thought, Fix.ControlToken, Fix.Preamble, Fix.Label, Fix.StageDirection, Fix.Emoji),
            cleaned.fixes,
        )
    }

    @Test
    fun `the old door still opens onto the new lock`() {
        assertEquals("Eh, tell me more.", ReplyRules.clean("Friend: \"Eh, tell me more.\"\nYou: and then"))
        assertEquals(null, ReplyRules.clean("I lost the keys again", listOf(you(1, "I lost the keys again"))))
    }
}
