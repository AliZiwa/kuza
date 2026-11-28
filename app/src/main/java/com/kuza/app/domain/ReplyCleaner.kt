package com.kuza.app.domain

/**
 * Week 6: reply hygiene. Everything a small model gets wrong on the way out, named once, fixed in
 * one place, in one order. Week 4 had a [ReplyRules.clean] of five lines. Week 5 put a grammar
 * around the model and it is tempting to think the grammar made cleaning unnecessary. It did not:
 * the schema says `"text": { "type": "string" }`, and a string may hold a role label, a stage
 * direction, an emoji, your own sentence handed back to you, or one word forty times. The fence
 * stops at the quote mark. This is what stands inside it.
 *
 * Pure Kotlin, no Android, no model. Every rule has a name in [Fix] or [Rejection], both closed,
 * so a log line can say what was wrong with a reply without printing the reply.
 */
object ReplyCleaner {

    /** What was repaired. The line is still shown. */
    enum class Fix {
        /** A `<|channel>thought ... <channel|>` block. Thinking is off, and the model thought anyway. */
        Thought,
        /** A chat template marker in the text: `<turn|>`, `<|turn>`, or Gemma 3's `<end_of_turn>`. */
        ControlToken,
        /** "Friend:" or "Assistant:" in front of the line. Week 7: or the friend's own name. */
        Label,
        /** "Sure, here is a reply:" in front of the line, or on a line of its own above it. */
        Preamble,
        /** The model kept going and wrote your next line too. */
        SecondSpeaker,
        /** `*laughs*` at either end of the line. */
        StageDirection,
        /** Emoji, after being told no emoji. */
        Emoji,
        /** The same word, or the same two or three words, four times running. */
        Loop,
        /** Longer than a chat line. Cut at a sentence end if one fits. */
        Length,
    }

    /** Why nothing is shown. The friend stays quiet. */
    enum class Rejection {
        /** Nothing was left after cleaning. */
        Empty,
        /** The line is your last line, or the friend's own last line, handed back. */
        Echo,
    }

    sealed interface Cleaned {
        val fixes: Set<Fix>

        data class Line(val text: String, override val fixes: Set<Fix>) : Cleaned
        data class Rejected(val reason: Rejection, override val fixes: Set<Fix>) : Cleaned
    }

    /** Four in a row is a loop. Three is a person being emphatic. */
    const val LOOP_REPEATS = 4

    /** No English word a friend types is this long. A token that is, is the model stuttering. */
    const val LONGEST_WORD = 30

    /** Below this many letters and digits an echo is just two people saying "okay". */
    const val ECHO_MIN = 12

    private val thought = Regex("""<\|channel>.*?<channel\|>""", RegexOption.DOT_MATCHES_ALL)
    private val openThought = Regex("""<\|channel>.*""", RegexOption.DOT_MATCHES_ALL)
    private val turnOpener = Regex("""^\s*(?:<\|turn>|<start_of_turn>)\s*(?:model|assistant)?\s*""")

    /** Gemma 4's markers (`<|x>`, `<x|>`, `<|x|>`) and the Gemma 3 names people still paste into prompts. */
    private val controlToken =
        Regex("""<\|[a-z_"]+\|?>|<[a-z_]+\|>|<(?:end_of_turn|start_of_turn|eos|bos|pad)>""")

    private val label = Regex("""^\s*(?:friend|assistant|model)\s*:\s*""", RegexOption.IGNORE_CASE)

    /** A line that opens as you. The model has finished the friend's turn and started yours. */
    private val yourTurn = Regex("""^(?:you|user)\s*:""", RegexOption.IGNORE_CASE)

    /** Narrow on purpose: it must name the thing it is announcing, or "Here is the thing: ..." would be eaten. */
    private val preamble = Regex(
        """^(?:(?:sure|okay|ok|alright|certainly|of course)[,.!]?\s+)?here(?:'s|’s| is| are)\b[^:]{0,40}""" +
            """\b(?:reply|line|response|answer|message)\b[^:]{0,20}:\s*""",
        RegexOption.IGNORE_CASE,
    )

    /** A new speaker after a sentence end. Capitalised only: "was it you: the one who called" is a sentence. */
    private val secondSpeaker = Regex("""(?<=[.!?…"”])\s+(?:You|User|Friend)\s*:.*""")

    private val leadingDirection = Regex("""^\*[^*]{1,40}\*\s*""")
    private val trailingDirection = Regex("""\s*\*[^*]{1,40}\*$""")
    private val spaces = Regex("""\s+""")

    /**
     * [raw] is what the model put in the text field. [transcript] is the chat it was answering,
     * and is only read for the echo check; leave it empty and that check is skipped.
     *
     * The order is the lesson. Markers go first because everything after a turn marker is another
     * turn. Lines are picked after labels and preambles are stripped from each, because otherwise
     * the first non-empty line of "Sure, here is a reply:\nEh, tell me more." is the announcement.
     * The echo check runs on the cleaned line, because a model echoes you with a label in front.
     * The length cut is last, so it is never spent on text that was going to be removed.
     *
     * Week 7: [speaker] is the friend's own name, when the friend has one. A model that has been
     * told it is Juma, and has read a chat with "Juma:" in front of half the lines, signs its line
     * "Juma:". The label rule knew three names (friend, assistant, model) and none of them was his.
     */
    fun clean(raw: String, transcript: List<Message> = emptyList(), speaker: String? = null): Cleaned {
        val fixes = LinkedHashSet<Fix>()
        fun <T> T.noting(fix: Fix, before: T): T = also { if (it != before) fixes += fix }

        // The name is escaped, not trusted: it goes into a pattern, and a pattern is code.
        val named = speaker?.trim()?.takeIf { it.isNotEmpty() }?.let { Regex.escape(it) }
        val ownLabel = named?.let { Regex("""^\s*$it\s*:\s*""", RegexOption.IGNORE_CASE) }
        val ownSecondTurn = named?.let { Regex("""(?<=[.!?…"”])\s+$it\s*:.*""") }

        // 1. The template. Thoughts out, then stop at the first marker that ends or starts a turn.
        var text = raw.replace(thought, "").replace(openThought, "").noting(Fix.Thought, raw)
        text = text.replace(turnOpener, "").let { opened ->
            val marker = controlToken.find(opened)
            (if (marker == null) opened else opened.substring(0, marker.range.first)).noting(Fix.ControlToken, text)
        }

        // 2. One line: the first that still says something once its label and announcement are gone.
        var line = text.lineSequence()
            .map { it.trim() }
            .takeWhile { !yourTurn.containsMatchIn(it).also { yours -> if (yours) fixes += Fix.SecondSpeaker } }
            .map { (ownLabel?.let { own -> it.replace(own, "") } ?: it).replace(label, "").noting(Fix.Label, it) }
            .map { it.replace(preamble, "").noting(Fix.Preamble, it) }
            .map { unwrap(it) }
            .firstOrNull { it.isNotEmpty() }
            ?: return Cleaned.Rejected(Rejection.Empty, fixes)

        // 3. One speaker.
        line = unwrap(
            (ownSecondTurn?.let { own -> line.replace(own, "") } ?: line)
                .replace(secondSpeaker, "").noting(Fix.SecondSpeaker, line),
        )

        // 4. Stage directions at the edges go. Asterisks in the middle are emphasis: keep the word.
        line = line.replace(leadingDirection, "").replace(trailingDirection, "").noting(Fix.StageDirection, line)
        line = line.replace("*", "")

        // 5. Emoji, 6. loops.
        line = stripEmoji(line).noting(Fix.Emoji, line)
        line = cutLoop(line).noting(Fix.Loop, line)

        line = line.replace(spaces, " ").trim()
        if (line.none { it.isLetterOrDigit() }) return Cleaned.Rejected(Rejection.Empty, fixes)

        // 7. A friend who repeats you, or repeats himself, has said nothing.
        val said = key(line)
        if (said.length >= ECHO_MIN) {
            val yours = transcript.lastOrNull { it.author == Author.You }?.text
            val theirs = transcript.lastOrNull { it.author == Author.Friend }?.text
            if (said == yours?.let(::key) || said == theirs?.let(::key)) {
                return Cleaned.Rejected(Rejection.Echo, fixes)
            }
        }

        // 8. A chat line, not a paragraph.
        return Cleaned.Line(fit(line).noting(Fix.Length, line), fixes)
    }

    /**
     * Quotes around the whole line, and emphasis around the whole line. Not a [Fix]: a quoted line is
     * a correct line in a coat. `*Okay.*` is emphasis; `*laughs* Okay. *nods*` is not, and is left for
     * the stage direction rule, which is why this only fires when there are no asterisks inside.
     */
    private fun unwrap(line: String): String {
        val bare = line.trim().trim('"', '“', '”').trim()
        val whole = bare.length > 2 && bare.startsWith('*') && bare.endsWith('*') && '*' !in bare.substring(1, bare.length - 1)
        return if (whole) bare.substring(1, bare.length - 1).trim() else bare
    }

    private fun key(text: String): String = text.filter { it.isLetterOrDigit() }.lowercase()

    private fun stripEmoji(line: String): String {
        val out = StringBuilder(line.length)
        var i = 0
        while (i < line.length) {
            val cp = line.codePointAt(i)
            if (!isEmoji(cp)) out.appendCodePoint(cp)
            i += Character.charCount(cp)
        }
        return out.toString()
    }

    /** Pictographs, dingbats, flags, and the joiners that glue them. Not a Unicode table: the common ranges. */
    private fun isEmoji(cp: Int): Boolean =
        cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp == 0xFE0F || cp == 0x200D || cp == 0x20E3

    /**
     * Keeps the text up to and including the first telling of whatever is being repeated, and drops
     * the rest. A token longer than [LONGEST_WORD] ("a-a-a-a-a-...") ends the line where it starts.
     */
    private fun cutLoop(line: String): String {
        val words = line.split(spaces).filter { it.isNotEmpty() }
        val stutter = words.indexOfFirst { it.length > LONGEST_WORD }
        val sane = if (stutter >= 0) words.subList(0, stutter) else words
        val keys = sane.map { key(it) }
        for (start in keys.indices) {
            for (period in 1..3) {
                if (start + period * LOOP_REPEATS > keys.size) break
                val unit = keys.subList(start, start + period)
                if (unit.all { it.isEmpty() }) continue
                val loops = (1 until LOOP_REPEATS).all { n ->
                    keys.subList(start + n * period, start + (n + 1) * period) == unit
                }
                if (loops) return sane.subList(0, start + period).joinToString(" ")
            }
        }
        return if (stutter >= 0) sane.joinToString(" ") else line
    }

    private fun fit(line: String): String {
        val max = ReplyRules.MAX_CHARS_OUT
        if (line.length <= max) return line
        val head = line.take(max)
        val end = head.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (end >= max / 2) head.substring(0, end + 1) else head.trimEnd() + "..."
    }
}
