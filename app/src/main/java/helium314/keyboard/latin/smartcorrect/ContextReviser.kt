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
    /**
     * The newest record of [from] now says [to] went into the text, and is otherwise kept: for an autocorrection that
     * was made a little later (it waited for the space after "mo."), which may be judged again like any other.
     */
    fun recommit(from: String, to: String) {
        val i = list.indexOfLast { it.committed == from }
        if (i >= 0) list[i].let { list[i] = WordRecord(it.typed, to, it.candidates, it.typedKnown, it.locked) }
    }
    /** replace the newest record whose committed word is [committed] (after a revision or an undo) */
    fun replace(committed: String, r: WordRecord) {
        val i = list.indexOfLast { it.committed == committed }
        if (i >= 0) list[i] = r else add(r)
    }
}

/** What is needed to fix a letter that came out as a symbol next to it ("co.e" for "come"); see [ContextReviser]. */
class SymbolFix(val neighbors: KeyNeighbors, val isWord: (String) -> Boolean)

/**
 * A change to text that was already committed: [before] (from the revised word up to the cursor) becomes [after].
 * [prev] are the (at most two) words before the revised one, for learning.
 */
class Revision @JvmOverloads constructor(
    val before: String, val after: String, val typed: String, val from: String, val to: String,
    val prev: List<String> = emptyList(),
)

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
     * How much more likely (nats, language model on the words around it) the other one of two commonly confused
     * words (its / it's) must be. Measured on real text (ConfusableGaps, CorpusEval in the tests): from 1.5 nats
     * almost no word that was used right gets changed, and nearly all swapped ones are fixed. Other words that are still as typed
     * need what an autocorrection of them would ([SmartCorrector.requiredMargin]). A word of the user's own that
     * no dictionary knows (slang, names, their spellings) is never changed here.
     */
    @Volatile var confusableMargin = 1.5
    /** evidence needed to switch from one correction to another (or back to what was typed) */
    @Volatile var between = 1.5
    /** tests and benchmarks: told how each word was judged */
    @Volatile var debug: ((String) -> Unit)? = null
    private const val LM_CANDIDATES = 4
    /** how many records of deleted words may lie between two words that are still in the text */
    private const val MAX_STALE = 3
    private const val TRAIL = ".,!?;:\"”’)]}…"
    /** opening quotes and brackets: the word inside is still a word ("its fine" in quotes) */
    private const val LEAD = "\"“‘([{¿¡"

    // words that are easy to mix up; each is a candidate for the others even when the decoder did not offer it
    private val groups = listOf(
        listOf("its", "it's"), listOf("your", "you're"), listOf("were", "we're", "where"),
        listOf("their", "there", "they're"), listOf("lets", "let's"), listOf("then", "than"), listOf("to", "too"),
        listOf("whose", "who's"), listOf("loose", "lose"), listOf("form", "from"),
        listOf("quiet", "quite"), listOf("hear", "here"), listOf("affect", "effect"), listOf("accept", "except"),
        listOf("weather", "whether"), listOf("whole", "hole"), listOf("peace", "piece"), listOf("threw", "through"),
        listOf("passed", "past"), listOf("of", "off"), listOf("witch", "which"), listOf("breath", "breathe"),
        listOf("advice", "advise"), listOf("know", "now"), listOf("write", "right"), listOf("new", "knew"),
        listOf("lead", "led"), listOf("principal", "principle"),
    )
    // only the first becomes the second: a missing apostrophe is a slip, but nobody who typed "I'll" meant "ill"
    private val oneWay = listOf(
        "ill" to "I'll", "well" to "we'll", "cant" to "can't", "wont" to "won't", "id" to "I'd", "hes" to "he's",
        "shes" to "she's", "thats" to "that's", "whats" to "what's", "wed" to "we'd", "shell" to "she'll",
        "hell" to "he'll",
    )
    private val alt: Map<String, List<String>> = buildMap<String, MutableList<String>> {
        for (g in groups) for (w in g) getOrPut(w.lowercase()) { ArrayList() }.addAll(g.filter { it != w })
        for ((from, to) in oneWay) getOrPut(from) { ArrayList() }.add(to)
    }
    private val wordRegex = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*")

    /** how many symbols one word may have for [SymbolFix] to look at it: more is a web address, code or a smiley */
    private const val MAX_SYMBOLS = 2
    /** extra evidence (nats) to change a word of up to three letters that was left as typed */
    private const val SHORT_WORD = 2.0
    /** how much what was kept or undone for a confused pair in other phrases counts */
    private const val PAIR_ELSEWHERE = 0.25
    /** two fixes of a symbol closer than this (nats) wait for more words */
    private const val CLOSE_CALL = 1.5
    /** weight of what was learned about a symbol in general (". -> m" kept or undone, whatever the word) */
    private const val PATTERN_WEIGHT = 0.5

    /** punctuation that ends a word and lets the words before it be judged, like a space does */
    @JvmStatic fun endsWord(codePoint: Int) = codePoint < 0x10000 && codePoint.toChar() in TRAIL && codePoint.toChar() != '"'

    private fun isWordChar(c: Char) = c.isLetter() || c == '\'' || c == '’' || c == '-'

    /**
     * Positions in [word] of characters that can't be part of a word (".", ",", "1"...), with letters before and
     * after them: "co.e", "h3llo". A symbol at the end ("end.") is never one of them: that is punctuation.
     */
    fun innerSymbols(word: String): List<Int> {
        val first = word.indexOfFirst { it.isLetter() }
        val last = word.indexOfLast { it.isLetter() }
        if (first < 0) return emptyList()
        return (first + 1 until last).filter { !isWordChar(word[it]) && !word[it].isWhitespace() }
    }

    /** the parts of [word] that are words on their own, as the keyboard committed them before and after a symbol */
    private fun segments(word: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        var start = -1
        for (i in word.indices) {
            if (isWordChar(word[i])) { if (start < 0) start = i }
            else if (start >= 0) { out.add(start until i); start = -1 }
        }
        if (start >= 0) out.add(start until word.length)
        return out
    }

    /** the words [word] is easily confused with, in its capitalisation */
    fun alternatives(word: String): List<String> = alt[word.lowercase()]?.map { matchCase(word, it) } ?: emptyList()

    /** true if people often write [a] when they mean [b] (its / it's) */
    fun confusedPair(a: String, b: String) = alternatives(a).any { it.equals(b, ignoreCase = true) }

    /**
     * Which of two confused words is right depends on the sentence, so what the user kept or undid is remembered
     * with the word after it ("its tail" -> "it's tail" undone says nothing about "its going"). Elsewhere it only
     * counts a little.
     */
    private fun confusionMemory(memory: CorrectionMemory, typed: String, to: String, next: String?): Double =
        (next?.let { memory.bias("$typed $it", "$to $it") } ?: 0.0) + PAIR_ELSEWHERE * memory.bias(typed, to)

    /** for learning: the phrase form of a revision of a confused word ("its going" -> "it's going"), or null */
    fun phrasePair(r: Revision): Pair<String, String>? {
        if (!confusedPair(r.typed, r.to) && !confusedPair(r.from, r.to)) return null
        if (!r.before.startsWith(r.from)) return null
        val next = wordRegex.find(r.before.substring(r.from.length))?.value ?: return null
        return "${r.typed} $next" to "${r.to} $next"
    }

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
            val lead = raw.indexOfFirst { it !in LEAD }.let { if (it < 0) raw.length else it }
            out.add(0, Token(start + lead, raw.substring(lead).trimEnd { it in TRAIL }))
            if (stop || start == 0) break
            end = start - 1
        }
        return out
    }

    private fun sentenceStart(text: String, pos: Int): Boolean {
        val before = text.substring(0, pos).trimEnd { it.isWhitespace() && it != '\n' || it in LEAD }
        return before.isEmpty() || before.last() in ".!?\n"
    }

    /**
     * [text] is everything before the cursor and ends with what finished the last word: a space, a new line, or
     * punctuation (then that is the end of the last word; "its fine." is judged like "its fine "). [records] are the
     * recently committed words, newest last. Judges up to [count] words before the last one (0: none), and with
     * [symbols] also words with a symbol in them ("co.e"), the last one included; returns the most convincing change,
     * or null. [shouldStop] is checked between language model calls.
     */
    fun review(
        text: String, records: List<WordRecord>, lm: ContextLm, corrector: SmartCorrector, count: Int,
        aggressiveness: Double = 0.5, shouldStop: () -> Boolean = { false }, symbols: SymbolFix? = null,
    ): Revision? {
        // the last word must be finished: by a space, a new line, or punctuation right after it ("its fine.")
        val end = text.lastOrNull() ?: return null
        if (text.endsWith("  ") || end != ' ' && end != '\n' && end !in TRAIL) return null
        val n = count.coerceIn(0, MAX_WORDS)
        val toks = tokens(if (end == ' ' || end == '\n') text else "$text ", n + 1)
        if (toks.isEmpty()) return null
        // records belong to the newest tokens, as long as the text still says what was committed
        val recordOf = arrayOfNulls<WordRecord>(toks.size)
        // what was typed for a word with a symbol in it: the keyboard committed its parts one by one ("co", "e")
        val typedOf = arrayOfNulls<String>(toks.size)
        var r = records.lastIndex
        for (i in toks.indices.reversed()) {
            val w = toks[i].word
            // records of words that were deleted again (backspace, then something else typed) are skipped
            val found = (r downTo maxOf(0, r - MAX_STALE)).firstOrNull { records[it].committed == w }
            if (found != null) { recordOf[i] = records[found]; r = found - 1; continue }
            val segs = segments(w)
            if (innerSymbols(w).isEmpty() || segs.size < 2) continue // not typed here (pasted?): no record
            val typedSegs = segs.map { w.substring(it.first, it.last + 1) }.toMutableList()
            var k = segs.lastIndex
            var rr = r
            while (k >= 0 && rr >= 0 && records[rr].committed == typedSegs[k]) typedSegs[k--] = records[rr--].typed
            if (k >= 0) continue
            r = rr
            val sb = StringBuilder()
            var at = 0
            segs.forEachIndexed { j, range -> sb.append(w, at, range.first).append(typedSegs[j]); at = range.last + 1 }
            typedOf[i] = sb.append(w, at, w.length).toString()
        }
        val eagerness = (0.5 - aggressiveness) * 2.0
        val wp = corrector.weights
        var best: Revision? = null
        var bestExcess = 0.0
        for (i in toks.lastIndex downTo 0) {
            if (shouldStop()) return best
            val tok = toks[i]
            val word = tok.word
            if (symbols != null && innerSymbols(word).isNotEmpty()) {
                // a word that drops out of the words looked at next time is decided now, even if it is a close call
                val fix = symbolFix(text, tok, typedOf[i] ?: word, lm, corrector, aggressiveness, symbols, last = toks.size - i > n)
                if (fix != null && (best == null || fix.second > bestExcess)) { best = fix.first; bestExcess = fix.second }
                continue
            }
            if (i == toks.lastIndex) continue // the word just typed was judged as it was typed
            if (!wordRegex.matches(word)) continue
            val rec = recordOf[i]
            if (rec?.locked == true) continue
            val typed = rec?.typed?.takeIf { wordRegex.matches(it) } ?: word
            if (CasualWords.contains(typed) || CasualWords.contains(word)) continue // lol stays lol
            // one letter is never autocorrected while typing ("c" or "x" are meant), so not afterwards either
            if (typed.length < 2 && alternatives(typed).isEmpty()) continue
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
            val prev = prevWords(left)
            // known the same way as for the word being typed, so both decide alike
            val known = corrector.isKnown(typed, rec?.typedKnown ?: true, recCands)
            // a word of the user's own that the dictionary doesn't know (slang, names, their spellings) stays as they
            // wrote it: the words after it make the model surer of a dictionary word, not of what the user meant
            if (cur == 0 && !known && corrector.isUserWord(typed)) continue
            val base = corrector.baseScores(typed, known, pool, prev, bestNative)
            val keep = pool.indices.filter { it == 0 || it == cur || pool[it].confusable }.toMutableSet()
            keep += pool.indices.filter { it !in keep }.sortedByDescending { base[it] }.take(LM_CANDIDATES)
            val idx = keep.sorted()
            var rest = text.substring(tok.start + word.length).trimEnd()
            // the word after it: what is remembered about a confused pair is remembered for this phrase
            val next = wordRegex.find(rest)?.value
            if (confusables.isNotEmpty()) {
                // the model likes to repeat a word: another word of the same group in the sentence pulls this one
                // towards it ("Who's coming and whose car" -> "Whose"), so the words from there on are left out
                val lowerGroup = confusables.map { it.lowercase() } + typed.lowercase() + word.lowercase()
                val m = wordRegex.findAll(rest).firstOrNull { it.value.lowercase() in lowerGroup }
                if (m != null) rest = rest.substring(0, m.range.first).trimEnd()
                // the same just before it in the sentence: "Who's coming and whose car" must not become "who's car"
                val sentence = left.substring(left.indexOfLast { it in ".!?\n" } + 1)
                if (sentence.split(' ').takeLast(6).any { w -> w.trim { !it.isLetter() && it != '\'' && it != '’' }
                        .lowercase() in lowerGroup }) continue
            }
            val lms = lm.score(SmartCorrect.tidyContext(left), idx.map { pool[it].word + rest }) ?: continue
            val mx = lms.max()
            val total = DoubleArray(idx.size) { base[idx[it]] + lmWeight * (lms[it] - mx) }
            val curJ = idx.indexOf(cur)
            if (curJ < 0) continue
            var j = total.indices.maxBy { total[it] }
            var excess: Double
            // the word in the text and the words it is easily confused with (what was typed counts as one of them)
            val group = confusables.map { it.lowercase() }.toSet() + typed.lowercase()
            val inGroup = idx.indices.filter { pool[idx[it]].word.lowercase() in group }
            val confusion = confusables.isNotEmpty() && word.lowercase() in group &&
                (j in inGroup || j == curJ)
            if (confusion) {
                // two real words that people mix up (or a dictionary fix like "lets" -> "let's"): spelling and the
                // decoder say nothing about which was meant, the sentence does. Decided by the language model on
                // the words around it, and the user's habits.
                fun conf(k: Int) = lms[k] + wp.personal * (corrector.personal.logProb(prev, pool[idx[k]].word) ?: 0.0) +
                    (if (idx[k] == 0) 0.0 else confusionMemory(corrector.memory, typed, pool[idx[k]].word, next))
                j = inGroup.filter { it != curJ }.maxByOrNull { conf(it) } ?: continue
                excess = conf(j) - conf(curJ) - (confusableMargin + eagerness)
            } else {
                if (j == curJ) continue
                // replacing one dictionary word with a different one needs as much evidence as while typing ("if"
                // -> "of" and "Bring" -> "Being" looked right to the model, wrongly)
                // a short word left as typed is often an abbreviation the model doesn't know ("sch", "rdy", "yo")
                val need = if (cur == 0) corrector.requiredMargin(typed, known, aggressiveness) +
                    (if (typed.length <= 3) SHORT_WORD else 0.0) else eagerness + between
                excess = total[j] - total[curJ] - need
            }
            val winner = pool[idx[j]]
            debug?.invoke("$word -> ${winner.word}: excess %.2f ".format(excess) +
                idx.indices.joinToString(" ") { "%s=%.2f(base %.2f lm %.2f)".format(pool[idx[it]].word, total[it], base[idx[it]], lms[it] - mx) })
            if (excess < 0 || excess <= bestExcess && best != null) continue
            // undone in this phrase before (a confused pair), or undone at all (anything else): not again
            if (if (confusion) next != null && corrector.memory.isBlocked("$typed $next", "${winner.word} $next")
                else corrector.memory.isBlocked(typed, winner.word)) continue
            val to = matchCase(word, winner.word)
            bestExcess = excess
            best = Revision(text.substring(tok.start), to + text.substring(tok.start + word.length), typed, word, to, prev)
        }
        return best
    }

    /**
     * The (at most two) words before a word, as the keyboard learns them: only in the same sentence, without
     * punctuation, and the sentence start marker at the start of a sentence.
     */
    fun prevWords(left: String): List<String> {
        val cut = left.indexOfLast { it in ".!?\n" }
        val words = left.substring(cut + 1).split(nonWord).filter { w -> w.any { it.isLetter() } }
        return if (words.isEmpty()) listOf(PersonalNgram.BOS) else words.takeLast(2)
    }
    private val nonWord = Regex("[^\\p{L}\\p{N}'’-]+")

    /**
     * A word with a symbol in it, like "co.e": the symbol may be a slip onto the key next to the letter that was
     * meant (or onto a long-press character). Each symbol is replaced by the letters next to it on the keyboard (or
     * dropped), and only real words (dictionary or the user's own) are considered. They are judged like any other
     * correction: keyboard distance, the user's words and history, what was learned about this symbol, and the
     * language model. A word written like this on purpose is left alone: the change has to win by the margin an
     * unknown word needs, and once undone it is not made again. Returns the change and by how much it won.
     */
    private fun symbolFix(
        text: String, tok: Token, typed: String, lm: ContextLm, corrector: SmartCorrector, aggressiveness: Double,
        fix: SymbolFix, last: Boolean = true,
    ): Pair<Revision, Double>? {
        val word = tok.word
        val pos = innerSymbols(typed)
        if (pos.isEmpty() || pos.size > MAX_SYMBOLS || typed.count { it.isLetter() } < 2) return null
        val wp = corrector.weights
        val memory = corrector.memory
        // for every symbol: what it may have been meant as, with the cost of that slip
        class Option(val text: String, val cost: Double)
        val options = pos.map { p ->
            val s = typed[p]
            val upper = typed.getOrNull(p - 1)?.isUpperCase() == true && typed.getOrNull(p + 1)?.isUpperCase() == true
            // any letter may have been meant: a key next to the symbol starts out more likely, and what was kept or
            // undone for this symbol before (in any word) moves every letter up or down from there
            val near = fix.neighbors.of(s).associate { it.letter to it.distance }
            (fix.neighbors.letters + near.keys).map { l ->
                val slip = near[l]?.let { EditModel.COST_ADJACENT_SUB + maxOf(0.0, it - 1.0) * 0.9 } ?: EditModel.COST_FAR_SUB
                val letter = if (upper) l.uppercaseChar() else l
                Option(letter.toString(), wp.edit * slip - PATTERN_WEIGHT * memory.bias(s.toString(), l.toString()))
            } + Option("", wp.edit * EditModel.COST_INS_DEL) +
                // an apostrophe is a symbol that belongs in words: it may have been meant ("don5t")
                Option("'", wp.edit * EditModel.COST_FAR_SUB - PATTERN_WEIGHT * memory.bias(s.toString(), "'"))
        }
        val cands = HashMap<String, Double>()
        fun add(c: String, cost: Double) {
            if (!c.equals(typed, true) && cost < (cands[c] ?: Double.MAX_VALUE) && fix.isWord(c)) cands[c] = cost
        }
        val apostrophe = wp.edit * EditModel.COST_APOSTROPHE
        fun build(k: Int, sb: String, cost: Double) {
            if (k == pos.size) {
                val c = sb + typed.substring(pos.last() + 1)
                if (fix.isWord(c)) add(c, cost)
                // a missing apostrophe on top ("tha5s" -> "thats" -> "that's"), like autocorrect adds it elsewhere
                else if (pos.size == 1 && !c.contains('\''))
                    for (i in 1 until c.length) add(c.substring(0, i) + "'" + c.substring(i), cost + apostrophe)
                return
            }
            val from = if (k == 0) 0 else pos[k - 1] + 1
            for (o in options[k]) build(k + 1, sb + typed.substring(from, pos[k]) + o.text, cost + o.cost)
        }
        build(0, "", 0.0)
        if (cands.isEmpty()) return null
        val words = cands.entries.sortedBy { it.value }.take(LM_CANDIDATES + 2).map { it.key }

        val left = text.substring(0, tok.start)
        val prev = prevWords(left)
        // index 0 is the word as it stands; it is not a word, so it starts like an unknown typed word
        val base = DoubleArray(words.size + 1) { i ->
            if (i == 0) wp.native * -4.0 + wp.personal * (corrector.personal.logProb(prev, word) ?: 0.0)
            else {
                val c = words[i - 1]
                -cands[c]!! + wp.personal * (corrector.personal.logProb(prev, c) ?: 0.0) + wp.memory * memory.bias(typed, c)
            }
        }
        val rest = text.substring(tok.start + word.length).trimEnd()
        val lms = lm.score(SmartCorrect.tidyContext(left), (listOf(word) + words).map { it + rest }) ?: return null
        val mx = lms.max()
        val total = DoubleArray(base.size) { base[it] + lmWeight * (lms[it] - mx) }
        val j = total.indices.maxBy { total[it] }
        debug?.invoke("symbol $typed: " + total.indices.joinToString(" ") { k ->
            "%s=%.2f(base %.2f lm %.2f)".format(if (k == 0) word else words[k - 1], total[k], base[k], lms[k] - mx) })
        if (j == 0) return null
        // two fixes almost as good ("I.ll" -> "Ill" or "I'll"): the next words will tell, if there will be a next time
        val second = total.indices.filter { it != 0 && it != j }.maxOfOrNull { total[it] }
        if (!last && second != null && total[j] - second < CLOSE_CALL) return null
        val to = words[j - 1]
        if (memory.isBlocked(typed, to)) return null
        val excess = total[j] - total[0] - corrector.requiredMargin(typed, false, aggressiveness)
        if (excess < 0) return null
        return Revision(text.substring(tok.start), to + text.substring(tok.start + word.length), typed, word, to, prev) to excess
    }
}
