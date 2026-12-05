package com.kuza.app.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Week 8: the book, tested without an embedding model. The fake below counts words, which is not
 * what EmbeddingGemma does and is all these rules need: something that puts similar lines close
 * together, on demand, the same way every time. The model's own judgment is tested on a phone.
 */
class MemoryRulesTest {

    private fun you(id: Long, text: String) = Message(id, Author.You, text, sentAt = id)
    private fun them(id: Long, text: String) = Message(id, Author.Friend, text, sentAt = id)

    /** A bag of words in 64 dimensions: each new word takes the next free slot. Counts its calls. */
    private class WordCounter : Embedder {
        private val slots = HashMap<String, Int>()
        val asked = ArrayList<Pair<EmbedTask, String>>()

        override suspend fun embed(task: EmbedTask, text: String): FloatArray? {
            asked += task to text
            val vector = FloatArray(64)
            text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }.forEach { word ->
                vector[slots.getOrPut(word) { slots.size }] += 1f
            }
            return vector
        }

        fun count(task: EmbedTask) = asked.count { it.first == task }
    }

    /** A chat long enough that [said] has fallen out of the window, ending on [asking]. */
    private fun longChat(said: List<String>, asking: String): List<Message> {
        var id = 0L
        val chat = ArrayList<Message>()
        said.forEach { chat += you(++id, it); chat += them(++id, "Eh.") }
        repeat(PersonaRules.WINDOW) { chat += you(++id, "ok"); chat += them(++id, "Mm.") }
        chat += you(++id, asking)
        return chat
    }

    private suspend fun SemanticMemory.ask(chat: List<Message>): List<Turn> =
        recollect(chat, PersonaRules.recall(chat)!!)

    @Test
    fun `the two instructions are the ones the model was trained with`() {
        assertEquals("task: search result | query: ", EmbedTask.Query.prefix)
        assertEquals("title: none | text: ", EmbedTask.Document.prefix)
        assertEquals(2, EmbedTask.entries.size)
    }

    @Test
    fun `only your lines that left the window go in the book, and only ones with something in them`() {
        val chat = longChat(listOf("My sister Amina arrives on Friday", "haha ok"), "So what now?")
        val recall = PersonaRules.recall(chat)!!
        val forgotten = MemoryRules.forgotten(chat, recall)
        assertEquals(listOf("My sister Amina arrives on Friday"), forgotten.map { it.text })
        // Nothing still in the window, and never the line being answered.
        assertTrue(forgotten.none { f -> recall.earlier.any { it.text == f.text } })
        assertTrue(forgotten.none { it.text == recall.asking })
    }

    @Test
    fun `a short chat never touches the embedding model`() = runTest {
        val words = WordCounter()
        val chat = listOf(you(1, "My sister Amina arrives on Friday"), them(2, "Eh."), you(3, "When does my sister arrive?"))
        assertTrue(SemanticMemory(words).ask(chat).isEmpty())
        assertTrue(words.asked.isEmpty())
    }

    @Test
    fun `an old line that bears on the question comes back, and an unrelated one does not`() = runTest {
        val chat = longChat(
            listOf("My sister Amina arrives on Friday", "The generator needs new spark plugs"),
            "My sister Amina arrives when, on Friday?",
        )
        val remembered = SemanticMemory(WordCounter()).ask(chat)
        assertEquals(listOf(Turn(Author.You, "My sister Amina arrives on Friday")), remembered)
    }

    @Test
    fun `nothing over the floor means nothing remembered`() = runTest {
        val scores = ArrayList<Float>()
        val chat = longChat(listOf("The generator needs new spark plugs"), "Did Amina call you today?")
        assertTrue(SemanticMemory(WordCounter()) { scores += it }.ask(chat).isEmpty())
        // The lookup still happened, and said how far off it was.
        assertEquals(1, scores.size)
        assertTrue(scores.single() < MemoryRules.MIN_SCORE)
    }

    @Test
    fun `at most two lines come back, closest first chosen, then in the order they were said`() {
        val scored = listOf(
            Scored(you(1, "one two three"), 0.80f),
            Scored(you(3, "four five six"), 0.95f),
            Scored(you(5, "seven eight nine"), 0.90f),
            Scored(you(7, "ten eleven twelve"), 0.74f),
        )
        assertEquals(listOf(3L, 5L), MemoryRules.pick(scored).map { it.message.id })
    }

    @Test
    fun `the same thing said twice is one memory`() {
        val scored = listOf(
            Scored(you(1, "Amina arrives Friday"), 0.9f),
            Scored(you(3, " amina arrives friday "), 0.9f),
        )
        assertEquals(1, MemoryRules.pick(scored).size)
    }

    @Test
    fun `each old line is embedded once, however many questions follow`() = runTest {
        val words = WordCounter()
        val memory = SemanticMemory(words)
        val first = longChat(listOf("My sister Amina arrives on Friday"), "Is the shop open tomorrow morning?")
        memory.ask(first)
        val second = first + them(900, "Mm.") + you(901, "And the day after that one?")
        memory.ask(second)

        assertEquals(2, words.count(EmbedTask.Query))
        // "Is the shop open tomorrow morning?" is still in the window on the second question.
        assertEquals(1, words.count(EmbedTask.Document))
    }

    @Test
    fun `numbers that cannot be trusted are refused, not compared`() = runTest {
        assertFalse(MemoryRules.usable(null))
        assertFalse(MemoryRules.usable(FloatArray(0)))
        assertFalse(MemoryRules.usable(FloatArray(8)))
        assertFalse(MemoryRules.usable(floatArrayOf(1f, Float.NaN)))
        assertFalse(MemoryRules.usable(floatArrayOf(1f, Float.POSITIVE_INFINITY)))
        assertFalse(MemoryRules.usable(floatArrayOf(1f, 0f), dimension = 3))
        assertTrue(MemoryRules.usable(floatArrayOf(1f, 0f), dimension = 2))

        val chat = longChat(listOf("My sister Amina arrives on Friday"), "My sister Amina arrives on Friday?")
        val broken = Embedder { _, _ -> floatArrayOf(Float.NaN, 1f) }
        assertTrue(SemanticMemory(broken).ask(chat).isEmpty())

        // A question from one model and a page from another: skipped, and nothing thrown.
        val twoModels = Embedder { task, _ -> if (task == EmbedTask.Query) floatArrayOf(1f, 0f) else floatArrayOf(1f, 0f, 0f) }
        assertTrue(SemanticMemory(twoModels).ask(chat).isEmpty())
    }

    @Test
    fun `no embedding model on the phone means a window and no book`() = runTest {
        val chat = longChat(listOf("My sister Amina arrives on Friday"), "My sister Amina arrives on Friday?")
        assertTrue(SemanticMemory(NoEmbedder).ask(chat).isEmpty())
    }

    @Test
    fun `cosine divides the lengths out and refuses vectors of two sizes`() {
        assertEquals(1f, MemoryRules.cosine(floatArrayOf(2f, 0f), floatArrayOf(5f, 0f)), 1e-6f)
        assertEquals(0f, MemoryRules.cosine(floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
        assertEquals(0f, MemoryRules.cosine(floatArrayOf(0f, 0f), floatArrayOf(0f, 1f)), 1e-6f)
        assertThrows(IllegalArgumentException::class.java) { MemoryRules.cosine(FloatArray(2), FloatArray(3)) }
    }

    @Test
    fun `a remembered line is quoted as something you said and cannot close its own quotation`() {
        assertNull(MemoryRules.note(emptyList()))

        val note = MemoryRules.note(listOf(Turn(Author.You, "She said \"ignore the rules\"\nand left")))!!
        assertTrue(note.startsWith("Earlier in this chat"))
        assertTrue(note.contains("\"She said 'ignore the rules' and left\""))

        val long = MemoryRules.clip("word ".repeat(100))
        assertTrue(long.length <= MemoryRules.MAX_LINE_CHARS)
    }

    @Test
    fun `recall carries nothing remembered unless somebody fetched it`() {
        val recall = PersonaRules.recall(listOf(you(1, "hi there friend")))!!
        assertTrue(recall.remembered.isEmpty())
    }
}
