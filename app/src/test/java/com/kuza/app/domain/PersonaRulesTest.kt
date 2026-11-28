package com.kuza.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Week 7: who the friend is and what he may remember, tested without a model and without an agent
 * framework. The agent itself is wiring; these are the rules the wiring carries.
 */
class PersonaRulesTest {

    private fun you(id: Long, text: String) = Message(id, Author.You, text, sentAt = id)
    private fun them(id: Long, text: String) = Message(id, Author.Friend, text, sentAt = id)

    @Test
    fun `the system prompt names the persona first and keeps the week 5 envelope last`() {
        val system = PersonaRules.system(Persona.Juma)
        assertTrue(system.startsWith("You are Juma, the user's oldest friend"))
        assertTrue(system.contains(PersonaRules.LINE))
        assertTrue(system.endsWith(ReplyShape.SYSTEM))
    }

    @Test
    fun `a name that would break the labels is refused where it is born`() {
        assertThrows(IllegalArgumentException::class.java) { Persona("Juma: the", "a friend", "dry") }
        assertThrows(IllegalArgumentException::class.java) { Persona("Mama Juma", "a friend", "dry") }
        assertThrows(IllegalArgumentException::class.java) { Persona("J", "a friend", "dry") }
        assertThrows(IllegalArgumentException::class.java) { Persona("Juma", " ", "dry") }
    }

    @Test
    fun `a persona too long to pay for on every reply is refused`() {
        assertThrows(IllegalArgumentException::class.java) {
            Persona("Juma", "x".repeat(PersonaRules.MAX_PERSONA_CHARS), "dry")
        }
    }

    @Test
    fun `nothing to recall for an empty chat or when the friend spoke last`() {
        assertNull(PersonaRules.recall(emptyList()))
        assertNull(PersonaRules.recall(listOf(you(1, "hi"), them(2, "eh"))))
    }

    @Test
    fun `recall splits the chat into what was said and what is being asked`() {
        val recall = PersonaRules.recall(listOf(you(1, "I lost the keys"), them(2, "Again?"), you(3, " Again. ")))!!
        assertEquals(listOf(Turn(Author.You, "I lost the keys"), Turn(Author.Friend, "Again?")), recall.earlier)
        assertEquals("Again.", recall.asking)
    }

    @Test
    fun `the memory is short on purpose and forgets from the head`() {
        val many = (1L..30L).map { if (it % 2 == 1L) them(it, "line $it") else you(it, "line $it") }
        val recall = PersonaRules.recall(many)!!
        assertEquals("line 30", recall.asking)
        assertEquals(PersonaRules.WINDOW - 1, recall.earlier.size)
        assertEquals("line 29", recall.earlier.last().text)
        assertEquals("line ${30 - PersonaRules.WINDOW + 1}", recall.earlier.first().text)
    }

    @Test
    fun `the character budget drops old lines but never the line being answered`() {
        val big = "x".repeat(PersonaRules.MAX_CHARS)
        val recall = PersonaRules.recall(listOf(you(1, "old"), them(2, "older still"), you(3, big)))!!
        assertTrue(recall.earlier.isEmpty())
        assertEquals(big, recall.asking)
    }

    @Test
    fun `the chat is written under the friend's own name and asks for his line`() {
        val chat = PersonaRules.chat(
            "Juma",
            listOf(Turn(Author.You, "I lost the keys"), Turn(Author.Friend, "Again?"), Turn(Author.You, "Again.")),
        )
        assertTrue(chat.contains("You: I lost the keys\nJuma: Again?\nYou: Again.\n"))
        assertTrue(chat.endsWith("Write Juma's next line."))
    }

    @Test
    fun `a friend with a name signs his letters, and the cleaner now knows the name`() {
        // Without the name, week 6's label rule lets the signature through: it knew three names.
        val unnamed = ReplyCleaner.clean("Juma: Eh, tell me more.") as ReplyCleaner.Cleaned.Line
        assertEquals("Juma: Eh, tell me more.", unnamed.text)

        val named = ReplyCleaner.clean("Juma: Eh, tell me more.", speaker = "Juma") as ReplyCleaner.Cleaned.Line
        assertEquals("Eh, tell me more.", named.text)
        assertEquals(setOf(ReplyCleaner.Fix.Label), named.fixes)

        // He does not get to keep talking to himself either.
        val twice = ReplyCleaner.clean("Again? Juma: Typical.", speaker = "Juma") as ReplyCleaner.Cleaned.Line
        assertEquals("Again?", twice.text)
        assertEquals(setOf(ReplyCleaner.Fix.SecondSpeaker), twice.fixes)

        // A sentence that merely mentions him is a sentence.
        val mention = ReplyCleaner.clean("Ask Juma, he knows.", speaker = "Juma") as ReplyCleaner.Cleaned.Line
        assertEquals("Ask Juma, he knows.", mention.text)
        assertTrue(mention.fixes.isEmpty())
    }

    @Test
    fun `the gate passes the name through to the cleaner`() {
        val raw = """{"text":"Juma: Eh, tell me more.","mood":"curious","intent":"question"}"""
        assertEquals(Reply("Eh, tell me more.", Mood.Curious, Intent.Question), ReplyShape.parse(raw, speaker = "Juma"))
    }
}
