package com.kuza.app.domain

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Week 8: semantic memory. Week 7 gave the friend a window: the last dozen lines, cut from the head.
 * Whatever fell off the head was gone. This week the lines that fell off are kept in a book, and
 * before every reply the friend is handed the page that matters, if there is one.
 *
 * The book is small on purpose. It holds only your lines (not his: a model that retrieves its own
 * old sentences learns to agree with itself), only lines with something in them, and only for as
 * long as the chat is on the screen. Kuza still has no database, so the book closes with the app.
 *
 * What an embedding model is asked to do. EmbeddingGemma 2 is trained with a short instruction in
 * front of the text, and the instruction for a question is not the one for a thing being stored.
 * These two strings are the ones in the model's sentence-transformers config, as used by the
 * Confetti app's LiteRtEmbedder (github.com/joreilly/Confetti, branch embeddinggemma2-android).
 * It is a closed set: the app asks one kind of question and stores one kind of line.
 */
enum class EmbedTask(val prefix: String) {
    /** The line being answered: "find me what bears on this." */
    Query("task: search result | query: "),

    /** An old line going into the book. */
    Document("title: none | text: "),
}

/**
 * The second seam. Everything that turns a line into numbers lives behind this one method, the way
 * everything that talks lives behind [Replier]. Null means there is no embedding model on this
 * phone, and the friend carries on with the window alone, exactly as in week 7.
 */
fun interface Embedder {
    suspend fun embed(task: EmbedTask, text: String): FloatArray?
}

/** A friend with no book. The default, and what every phone without the model file gets. */
object NoEmbedder : Embedder {
    override suspend fun embed(task: EmbedTask, text: String): FloatArray? = null
}

/** One old line and how close it sits to the line being answered. */
data class Scored(val message: Message, val score: Float)

/**
 * The rules around the book, pure and tested without a device. [forgotten] decides what may go in,
 * [usable] decides whether the model's numbers can be trusted, [pick] decides what comes out, and
 * [note] decides how it is put in front of the friend.
 */
object MemoryRules {
    /** At most two old lines per reply. The friend answers in twenty words; he cannot use ten memories. */
    const val TOP_K = 2

    /**
     * The floor. A cosine score under this is not a memory, it is a coincidence. The number is not
     * ours yet: the Confetti write-up (13 Oct 2026) measured about 0.82 for a relevant pair and 0.68
     * for an unrelated one with this model on CPU, so the floor of this model is nowhere near zero,
     * and 0.75 is the midpoint of those two. Short chat lines may sit differently. [SemanticMemory]
     * reports every score so the number can be set from a real phone.
     */
    const val MIN_SCORE = 0.75f

    /** "Ok" and "haha" are not worth a page. A line needs at least this many words to be kept. */
    const val MIN_WORDS = 3

    /** The same cap as a reply. Two remembered lines cost at most 320 characters, about 80 tokens. */
    const val MAX_LINE_CHARS = ReplyRules.MAX_CHARS_OUT

    private val spaces = Regex("\\s+")

    /** Has this line got enough in it to be worth embedding? */
    fun worthKeeping(text: String): Boolean =
        text.trim().split(spaces).count { it.isNotEmpty() } >= MIN_WORDS

    /**
     * Your lines that the window no longer holds, oldest first. [recall] must have been cut from
     * this same [transcript]: its last line is the one being asked, the [Recall.earlier] lines before
     * it are still in the friend's head, and everything before those is what he has forgotten.
     */
    fun forgotten(transcript: List<Message>, recall: Recall): List<Message> =
        transcript.dropLast(1 + recall.earlier.size)
            .filter { it.author == Author.You && worthKeeping(it.text) }

    /**
     * The gate for the embedding model's output. An embedding is generated output like any other,
     * and it gets checked like any other: it must exist, have a length, be made of real numbers, not
     * be all zeros, and (when [dimension] is given) be the same length as the vector it will be
     * compared with. Two vectors of different lengths come from two different models, and their
     * dot product is a number that means nothing.
     */
    fun usable(vector: FloatArray?, dimension: Int? = null): Boolean =
        vector != null &&
            vector.isNotEmpty() &&
            (dimension == null || vector.size == dimension) &&
            vector.all { it.isFinite() } &&
            vector.any { it != 0f }

    /**
     * Cosine similarity, with the lengths divided out here. The engine is asked to normalize, and we
     * do not take its word for it.
     */
    fun cosine(a: FloatArray, b: FloatArray): Float {
        require(a.size == b.size) { "Vectors from two different models: ${a.size} and ${b.size}." }
        var dot = 0.0
        var aa = 0.0
        var bb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            aa += a[i] * a[i]
            bb += b[i] * b[i]
        }
        if (aa == 0.0 || bb == 0.0) return 0f
        return (dot / (Math.sqrt(aa) * Math.sqrt(bb))).toFloat()
    }

    /**
     * What comes out of the book: lines at or over the floor, the closest [TOP_K] of them, the same
     * thing said twice counted once, and handed back in the order they were said.
     */
    fun pick(scored: List<Scored>): List<Scored> =
        scored.filter { it.score >= MIN_SCORE }
            .sortedByDescending { it.score }
            .distinctBy { it.message.text.trim().lowercase() }
            .take(TOP_K)
            .sortedBy { it.message.id }

    /**
     * An old line made safe to quote: one line, no double quotes (so it cannot close the quotation it
     * is placed in), and no longer than a reply.
     */
    fun clip(text: String): String =
        text.trim().replace(spaces, " ").replace('"', '\'').take(MAX_LINE_CHARS).trim()

    /**
     * How the remembered lines are put to the friend, or null when there are none and nothing is
     * added to the prompt at all. They are quoted as things you said, not issued as instructions.
     */
    fun note(remembered: List<Turn>): String? {
        if (remembered.isEmpty()) return null
        return "Earlier in this chat, before the lines below, the user also said: " +
            remembered.joinToString(" ") { "\"${clip(it.text)}\"" } +
            " Use this only if it helps you answer the last line. Do not quote it back."
    }
}

/**
 * The book itself: one vector per forgotten line, kept by message id, written once. Brute force on
 * purpose. A long chat is a few hundred lines; comparing a question with a few hundred vectors is
 * a few hundred thousand multiplications, and a vector database would be a bigger dependency than
 * the feature.
 *
 * Nothing is embedded until the chat outgrows the window. A short chat never calls the [embedder],
 * so the embedding model is never loaded for it.
 *
 * [onScores] is told every score of every lookup, numbers only, so [MemoryRules.MIN_SCORE] can be
 * tuned from logcat without the chat itself ever being logged.
 */
class SemanticMemory(
    private val embedder: Embedder,
    private val onScores: (List<Float>) -> Unit = {},
) {
    private val lock = Mutex()
    private val pages = HashMap<Long, FloatArray>()

    /** The old lines worth handing to the friend for this reply, oldest first. Often none. */
    suspend fun recollect(transcript: List<Message>, recall: Recall): List<Turn> = lock.withLock {
        val old = MemoryRules.forgotten(transcript, recall)
        if (old.isEmpty()) return@withLock emptyList()

        val query = embedder.embed(EmbedTask.Query, recall.asking)
        if (query == null || !MemoryRules.usable(query)) return@withLock emptyList()

        val scored = ArrayList<Scored>(old.size)
        for (message in old) {
            val page = pages[message.id] ?: embedder.embed(EmbedTask.Document, MemoryRules.clip(message.text))
                ?.takeIf { MemoryRules.usable(it) }
                ?.also { pages[message.id] = it }
            // A page written by a different model (or a broken one) is skipped, not compared.
            if (page == null || page.size != query.size) continue
            scored += Scored(message, MemoryRules.cosine(query, page))
        }
        onScores(scored.map { it.score })
        MemoryRules.pick(scored).map { Turn(Author.You, MemoryRules.clip(it.message.text)) }
    }
}
