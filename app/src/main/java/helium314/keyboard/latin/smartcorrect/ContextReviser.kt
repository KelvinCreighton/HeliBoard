// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

/** A committed word as the keyboard saw it: what was typed, what went into the text, and what else was possible. */
class WordRecord(
    val typed: String,
    val committed: String,
    val candidates: List<Candidate>,
    val typedKnown: Boolean,
    /** the user decided this word (picked it, undid a correction, or it was already revised): leave it alone */
    val locked: Boolean,
)

/** The last few committed words, newest last. Main thread only; reviews get a copy. */
class RecentWords(private val max: Int = 8) {
    private val list = ArrayList<WordRecord>()
    fun add(r: WordRecord) { list.add(r); if (list.size > max) list.removeAt(0) }
    fun clear() = list.clear()
    fun snapshot(): List<WordRecord> = ArrayList(list)
    /** replace the newest record whose committed word is [committed] (after a revision or an undo) */
    fun replace(committed: String, r: WordRecord) {
        val i = list.indexOfLast { it.committed == committed }
        if (i >= 0) list[i] = r else add(r)
    }
}

/** A change to text that was already committed: [before] (from the revised word up to the cursor) becomes [after]. */
class Revision(val before: String, val after: String, val typed: String, val from: String, val to: String)

/**
 * Re-judges the last few committed words each time another word is finished, with the same scoring as the current
 * word (keyboard error model, decoder, personal history, what the user accepted or undid) plus the language model
 * reading the words that came after. So "its" becomes "it's" once "up there" follows, and a typo that was resolved
 * the wrong way can be resolved again when the sentence makes the meaning clear.
 */
object ContextReviser {
    const val MAX_WORDS = 5
    /** weight of the language model, which here also sees the words after the one being judged */
    @Volatile var lmWeight = 0.5
    /**
     * A word that is still as typed needs the same evidence as an autocorrection of it would (see [Weights]), plus
     * this offset when it is a dictionary word: negative, because the words after it make the language model much more
     * reliable. A word the dictionary doesn't know and that was kept on purpose (slang, names) gets no such discount.
     */
    @Volatile var offset = -1.0
    /** evidence needed to switch from one correction to another (or back to what was typed) */
    @Volatile var between = 1.5
    private const val LM_CANDIDATES = 4
    private const val TRAIL = ".,!?;:\"”)"

    // words that are easy to mix up; each is a candidate for the others even when the decoder did not offer it
    private val groups = listOf(
        listOf("its", "it's"), listOf("your", "you're"), listOf("were", "we're", "where"),
        listOf("their", "there", "they're"), listOf("lets", "let's"), listOf("then", "than"), listOf("to", "too"),
        listOf("ill", "I'll"), listOf("well", "we'll"), listOf("cant", "can't"), listOf("wont", "won't"),
        listOf("whose", "who's"), listOf("loose", "lose"), listOf("id", "I'd"), listOf("form", "from"),
        listOf("quiet", "quite"), listOf("hear", "here"), listOf("affect", "effect"), listOf("accept", "except"),
        listOf("weather", "whether"), listOf("whole", "hole"), listOf("peace", "piece"), listOf("threw", "through"),
        listOf("passed", "past"), listOf("hes", "he's"), listOf("shes", "she's"), listOf("thats", "that's"),
        listOf("whats", "what's"), listOf("wed", "we'd"), listOf("shell", "she'll"), listOf("hell", "he'll"),
        listOf("of", "off"), listOf("witch", "which"), listOf("breath", "breathe"), listOf("advice", "advise"),
        listOf("know", "now"), listOf("write", "right"), listOf("new", "knew"), listOf("lead", "led"),
        listOf("principal", "principle"),
    )
    private val alt: Map<String, List<String>> = buildMap {
        for (g in groups) for (w in g) put(w.lowercase(), g.filter { it != w })
    }
    private val wordRegex = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*")

    /** the words [word] is easily confused with, in its capitalisation */
    fun alternatives(word: String): List<String> = alt[word.lowercase()]?.map { matchCase(word, it) } ?: emptyList()

    /** "Its" -> "It's"; a word that is always capitalised ("I'll") keeps its form */
    internal fun matchCase(model: String, word: String): String =
        if (model.firstOrNull()?.isUpperCase() == true) word.replaceFirstChar { it.uppercaseChar() } else word

    private class Token(val start: Int, val word: String)

    /** the words before the cursor that are separated by single spaces, oldest first (at most [n]) */
    private fun tokens(text: String, n: Int): List<Token> {
        val out = ArrayList<Token>()
        var end = text.length - 1 // the space after the last word
        while (out.size < n && end > 0) {
            var start = text.lastIndexOf(' ', end - 1) + 1
            if (start >= end) break
            val nl = text.lastIndexOf('\n', end - 1)
            val stop = nl >= start
            if (stop) start = nl + 1
            if (start >= end) break
            val raw = text.substring(start, end)
            out.add(0, Token(start, raw.trimEnd { it in TRAIL }))
            if (stop || start == 0) break
            end = start - 1
        }
        return out
    }

    private fun sentenceStart(text: String, pos: Int): Boolean {
        val before = text.substring(0, pos).trimEnd()
        return before.isEmpty() || before.last() in ".!?\n"
    }

    /**
     * [text] is everything before the cursor and ends with the space typed after the last word. [records] are the
     * recently committed words, newest last. Judges up to [count] words before the last one; returns the most
     * convincing change, or null. [shouldStop] is checked between language model calls.
     */
    fun review(
        text: String, records: List<WordRecord>, lm: ContextLm, corrector: SmartCorrector, count: Int,
        aggressiveness: Double = 0.5, shouldStop: () -> Boolean = { false },
    ): Revision? {
        if (!text.endsWith(' ') || text.endsWith("  ")) return null
        val n = count.coerceIn(1, MAX_WORDS)
        val toks = tokens(text, n + 1)
        if (toks.size < 2) return null
        // records belong to the newest tokens, as long as the text still says what was committed
        val recordOf = arrayOfNulls<WordRecord>(toks.size)
        var r = records.lastIndex
        for (i in toks.indices.reversed()) {
            if (r < 0 || records[r].committed != toks[i].word) break
            recordOf[i] = records[r--]
        }
        val eagerness = (0.5 - aggressiveness) * 2.0
        val wp = corrector.weights
        var best: Revision? = null
        var bestExcess = 0.0
        for (i in toks.lastIndex - 1 downTo 0) {
            if (shouldStop()) return best
            val tok = toks[i]
            val word = tok.word
            if (!wordRegex.matches(word)) continue
            val rec = recordOf[i]
            if (rec?.locked == true) continue
            val typed = rec?.typed?.takeIf { wordRegex.matches(it) } ?: word
            if (CasualWords.contains(typed) || CasualWords.contains(word)) continue // lol stays lol
            val confusables = (alternatives(word) + alternatives(typed)).distinctBy { it.lowercase() }
            if (rec == null && confusables.isEmpty()) continue
            // a capitalised word in mid-sentence is probably a name, and shouting is deliberate
            if (confusables.isEmpty() && word[0].isUpperCase() && !sentenceStart(text, tok.start)) continue
            if (word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() }) continue

            val recCands = rec?.candidates?.filter { !it.word.contains(' ') && wordRegex.matches(it.word) } ?: emptyList()
            val bestNative = maxOf(recCands.maxOfOrNull { it.nativeScore } ?: 300_000, 1)
            val pool = ArrayList<Candidate>()
            fun addCand(c: Candidate) { if (pool.none { it.word.equals(c.word, ignoreCase = true) } && pool.size < 12) pool.add(c) }
            addCand(Candidate(typed, bestNative))
            addCand(recCands.firstOrNull { it.word.equals(word, true) } ?: Candidate(word, bestNative))
            confusables.forEach { addCand(Candidate(it, bestNative, confusable = true)) }
            recCands.forEach { addCand(it) }
            val cur = pool.indexOfFirst { it.word.equals(word, ignoreCase = true) }
            if (pool.size < 2) continue

            val left = text.substring(0, tok.start)
            val prev = left.trim().split(' ').filter { it.isNotEmpty() }.takeLast(2).ifEmpty { listOf(PersonalNgram.BOS) }
            val base = corrector.baseScores(typed, rec?.typedKnown ?: true, pool, prev, bestNative)
            val keep = pool.indices.filter { it == 0 || it == cur || pool[it].confusable }.toMutableSet()
            keep += pool.indices.filter { it !in keep }.sortedByDescending { base[it] }.take(LM_CANDIDATES)
            val idx = keep.sorted()
            val rest = text.substring(tok.start + word.length).trimEnd()
            val lms = lm.score(SmartCorrect.tidyContext(left), idx.map { pool[it].word + rest }) ?: continue
            val mx = lms.max()
            val total = DoubleArray(idx.size) { base[idx[it]] + lmWeight * (lms[it] - mx) }
            val j = total.indices.maxBy { total[it] }
            val winner = pool[idx[j]]
            val curJ = idx.indexOf(cur)
            if (idx[j] == cur || curJ < 0) continue
            val known = (rec?.typedKnown ?: true) || corrector.personal.unigram(typed) >= 2f
            val need = eagerness + if (cur == 0) (if (known) wp.marginKnown + offset else wp.marginUnknown) else between
            val excess = total[j] - total[curJ] - need
            if (excess < 0 || excess <= bestExcess && best != null) continue
            if (corrector.memory.isBlocked(typed, winner.word)) continue
            val to = matchCase(word, winner.word)
            bestExcess = excess
            best = Revision(text.substring(tok.start), to + text.substring(tok.start + word.length), typed, word, to)
        }
        return best
    }
}
