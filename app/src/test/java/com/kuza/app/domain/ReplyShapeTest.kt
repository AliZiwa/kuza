package com.kuza.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Week 5: the gate at the exit, tested without a model. The fence (the decoder) is tested on a phone. */
class ReplyShapeTest {

    @Test
    fun `a well formed envelope becomes a typed reply`() {
        val reply = ReplyShape.parse("""{"text":"Eh, tell me more.","mood":"curious","intent":"question"}""")
        assertEquals(Reply("Eh, tell me more.", Mood.Curious, Intent.Question), reply)
    }

    @Test
    fun `whitespace and a trailing newline around the object are fine`() {
        val reply = ReplyShape.parse("\n {\"text\": \"Okay.\", \"mood\": \"tired\", \"intent\": \"answer\"} \n")
        assertEquals(Reply("Okay.", Mood.Tired, Intent.Answer), reply)
    }

    @Test
    fun `an invented field is rejected, not ignored`() {
        assertNull(ReplyShape.parse("""{"text":"Hi.","mood":"warm","intent":"answer","confidence":0.9}"""))
    }

    @Test
    fun `an invented mood or intent is rejected`() {
        assertNull(ReplyShape.parse("""{"text":"Hi.","mood":"ecstatic","intent":"answer"}"""))
        assertNull(ReplyShape.parse("""{"text":"Hi.","mood":"warm","intent":"threat"}"""))
        // Case matters. The schema says lower case; "Warm" is a different word to the parser too.
        assertNull(ReplyShape.parse("""{"text":"Hi.","mood":"Warm","intent":"answer"}"""))
    }

    @Test
    fun `a missing field is rejected`() {
        assertNull(ReplyShape.parse("""{"text":"Hi.","mood":"warm"}"""))
    }

    @Test
    fun `an envelope cut off at the token cap is rejected`() {
        assertNull(ReplyShape.parse("""{"text":"I was going to say something longer but the cap"""))
    }

    @Test
    fun `plain prose, the week 4 shape, is no longer accepted`() {
        assertNull(ReplyShape.parse("Eh, tell me more."))
        assertNull(ReplyShape.parse(""))
    }

    @Test
    fun `the text still goes through the week 4 gate`() {
        val reply = ReplyShape.parse("""{"text":"Friend: \"Okay.\"","mood":"warm","intent":"answer"}""")
        assertEquals("Okay.", reply?.text)
        assertNull(ReplyShape.parse("""{"text":"   ","mood":"warm","intent":"answer"}"""))
    }

    @Test
    fun `week 6, a valid envelope carrying your own line back is refused, and the reason is reported`() {
        val chat = listOf(Message(1, Author.You, "I lost the keys again", sentAt = 1))
        var heard: ReplyCleaner.Cleaned? = null
        val reply = ReplyShape.parse("""{"text":"I lost the keys again!","mood":"warm","intent":"answer"}""", chat) { heard = it }
        assertNull(reply)
        assertEquals(ReplyCleaner.Rejection.Echo, (heard as ReplyCleaner.Cleaned.Rejected).reason)
    }

    @Test
    fun `the schema and the enums name the same values`() {
        for (mood in listOf("warm", "teasing", "curious", "tired")) assertTrue(ReplyShape.SCHEMA.contains("\"$mood\""))
        for (intent in listOf("answer", "question", "suggestion", "farewell")) assertTrue(ReplyShape.SCHEMA.contains("\"$intent\""))
        assertEquals(4, Mood.entries.size)
        assertEquals(4, Intent.entries.size)
        assertTrue(ReplyShape.SCHEMA.contains("\"additionalProperties\": false"))
    }

    @Test
    fun `only questions and suggestions want an answer`() {
        assertEquals(listOf(Intent.Question, Intent.Suggestion), Intent.entries.filter { it.wantsAnswer })
    }
}
