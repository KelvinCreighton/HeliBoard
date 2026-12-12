// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.EditModel
import helium314.keyboard.latin.smartcorrect.KeyNeighbors
import helium314.keyboard.latin.smartcorrect.LlamaLm
import helium314.keyboard.latin.smartcorrect.NeuralScorer
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import helium314.keyboard.latin.smartcorrect.RecentWords
import helium314.keyboard.latin.smartcorrect.Revision
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.smartcorrect.SymbolFix
import helium314.keyboard.latin.smartcorrect.Verdict
import helium314.keyboard.latin.smartcorrect.WordRecord
import java.io.File
import kotlin.math.exp
import kotlin.math.min

/**
 * The real language model and the real English word list, for tests that check the whole smart autocorrect
 * (word being typed + earlier words) like it runs on the phone. Only available when
 * SMART_LM_LIB (folder with libsmartlm.so, see smart/tools/build_native_lm.sh host), SMART_LM_MODEL (the .gguf)
 * and SMART_WORDLIST (main_en_US.combined from the aosp-dictionaries repository) are set.
 */
object RealLm {
    val available: Boolean by lazy {
        listOf("SMART_LM_MODEL", "SMART_WORDLIST").all { System.getenv(it)?.let { p -> File(p).exists() } == true }
            && lm != null
    }
    val lm: ContextLm? by lazy {
        val model = System.getenv("SMART_LM_MODEL") ?: return@lazy null
        runCatching { LlamaLm.load(model, 4, 512) }.getOrNull()?.let { CachedLm(it) }
    }
    val dict: Dict by lazy { Dict(File(System.getenv("SMART_WORDLIST")!!)) }
}

/** the same questions are asked many times in a test run */
class CachedLm(private val lm: ContextLm) : ContextLm {
    private val cache = HashMap<String, DoubleArray>()
    var calls = 0; private set
    override fun score(contextText: String, candidates: List<String>): DoubleArray? {
        val k = contextText + "\u0000" + candidates.joinToString("\u0001")
        cache[k]?.let { return it }
        calls++
        return lm.score(contextText, candidates)?.also { cache[k] = it }
    }
}

/**
 * A stand-in for HeliBoard's decoder: the shipped en_US word list (word, frequency 0-255, whitelist shortcuts),
 * candidates within two edits, scored by frequency and a keyboard-aware edit cost, like the decoder roughly does.
 */
class Dict(file: File) {
    class Entry(val word: String, val freq: Int)
    val words = HashMap<String, Entry>()       // exact form
    private val lower = HashMap<String, Entry>() // lower case -> most frequent form
    private val whitelist = HashMap<String, String>()
    private val byLength = HashMap<Int, ArrayList<Entry>>()

    init {
        var last: String? = null
        file.forEachLine { l ->
            if (l.startsWith(" word=")) {
                val parts = l.trim().split(',').associate { p -> p.substringBefore('=') to p.substringAfter('=') }
                val w = parts["word"]!!
                val f = parts["f"]!!.toIntOrNull() ?: 0
                last = w
                if (parts["not_a_word"] == "true") return@forEachLine
                val e = Entry(w, f)
                words[w] = e
                val lw = w.lowercase()
                if ((lower[lw]?.freq ?: -1) < f) lower[lw] = e
                byLength.getOrPut(w.length) { ArrayList() }.add(e)
            } else if (l.startsWith("  shortcut=") && l.contains("f=whitelist")) {
                last?.let { whitelist[it.lowercase()] = l.trim().substringAfter("shortcut=").substringBefore(',') }
            }
        }
    }

    /** like the decoder's isValidWord: the exact form, or a lower-case word typed with a capital at the start */
    fun isWord(w: String): Boolean = words.containsKey(w) ||
        (w.firstOrNull()?.isUpperCase() == true && words.containsKey(w.lowercase())) ||
        words.containsKey(w.replace('’', '\''))

    fun freq(w: String): Int = words[w]?.freq ?: lower[w.lowercase()]?.freq ?: -1

    private fun score(freq: Int, cost: Double): Int =
        (1_000_000 * exp((freq - 255) / 255.0 * 6.0) * exp(-1.6 * cost)).toInt().coerceAtLeast(1)

    /** the decoder's suggestions for [typed] (without it), best first */
    fun candidates(typed: String): List<Candidate> {
        val t = typed.lowercase()
        val out = HashMap<String, Candidate>()
        whitelist[t]?.let { out[it] = Candidate(it, 1_500_000, whitelisted = true) }
        for (len in (t.length - 2).coerceAtLeast(1)..t.length + 2) {
            for (e in byLength[len] ?: continue) {
                val lw = e.word.lowercase()
                if (lw == t || e.freq <= 0) continue
                if (!withinTwo(t, lw)) continue
                val c = EditModel.cost(typed, e.word)
                if (c > 2.2) continue
                val w = e.word
                val s = score(e.freq, c)
                if ((out[w]?.nativeScore ?: 0) < s) out[w] = Candidate(w, s)
            }
        }
        // a missing space: both halves are common words
        for (i in 1 until t.length) {
            val a = t.substring(0, i); val b = t.substring(i)
            val fa = lower[a]?.freq ?: continue; val fb = lower[b]?.freq ?: continue
            if (min(fa, fb) < 120 || (a.length == 1 && a != "a" && a != "i")) continue
            val w = (if (a == "i") "I" else a) + " " + b
            out[w] = Candidate(w, score(min(fa, fb), EditModel.COST_MISSING_SPACE + 0.3))
        }
        // like Suggest: suggestions take the capitals of what was typed
        val allCaps = typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() }
        return out.values.sortedByDescending { it.nativeScore }.take(18).map { c ->
            val w = when {
                allCaps -> c.word.uppercase()
                typed[0].isUpperCase() -> c.word.replaceFirstChar { it.uppercaseChar() }
                else -> c.word
            }
            if (w == c.word) c else Candidate(w, c.nativeScore, c.whitelisted, c.confusable)
        }.distinctBy { it.word }
    }

    private fun withinTwo(a: String, b: String): Boolean {
        // banded Damerau-Levenshtein, max 2
        val n = a.length; val m = b.length
        if (kotlin.math.abs(n - m) > 2) return false
        val d = Array(n + 1) { IntArray(m + 1) }
        for (i in 0..n) d[i][0] = i
        for (j in 0..m) d[0][j] = j
        for (i in 1..n) {
            var rowMin = Int.MAX_VALUE
            for (j in 1..m) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
                d[i][j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > 2) return false
        }
        return d[n][m] <= 2
    }
}

/** HeliBoard's QWERTY keyboard as the emulator (1080 px wide) reports it: key x, y, width, height */
val qwertyNeighbors: KeyNeighbors by lazy {
    val keys = ArrayList<KeyNeighbors.KeyInfo>()
    fun key(c: Char, x: Int, y: Int, w: Int = 96, popup: List<Char> = emptyList()) =
        keys.add(KeyNeighbors.KeyInfo(c, x + w / 2f, y + 69f, w.toFloat(), 138f, popup))
    "qwertyuiop".forEachIndexed { i, c -> key(c, 6 + 108 * i, 15, popup = listOf("1234567890"[i])) }
    "asdfghjkl".forEachIndexed { i, c -> key(c, 60 + 108 * i, 176) }
    "zxcvbnm".forEachIndexed { i, c -> key(c, 168 + 108 * i, 337) }
    key(',', 168, 498); key(' ', 276, 498, 528); key('.', 816, 498)
    KeyNeighbors(keys)
}

/**
 * Types text like a person on the phone, one character at a time, with the keyboard's rules: letters, "'" and "-"
 * make up the word being typed (and digits or symbols that are not separators, once a word was started);
 * separators commit it. The word being typed is autocorrected at the separator (punctuation waits for a space),
 * and after every space the earlier words are judged again, like InputLogic does.
 */
class TypingSim(
    val lm: ContextLm, val dict: Dict,
    val personal: PersonalNgram = PersonalNgram(), val memory: CorrectionMemory = CorrectionMemory(),
    val reviseCount: Int = 3, val aggressiveness: Double = 0.5, val learn: Boolean = true,
    val symbolsOn: Boolean = true, val autoCaps: Boolean = true,
) {
    val corrector = SmartCorrector(personal, memory, NeuralScorer(lm, synchronous = true))
    val recent = RecentWords()
    val text = StringBuilder()
    private val composing = StringBuilder()
    private var deferred: Revision? = null
    val log = ArrayList<String>()
    val symbols = SymbolFix(qwertyNeighbors) { dict.isWord(it) || corrector.isUserWord(it) }

    private val separators = "\t \n ()[]{}*&<>+=|.,;:!?/_\"„“…‽"
    private fun isSeparator(c: Char) = c in separators
    private fun isWordStart(c: Char) = c.isLetter()

    fun type(input: String): TypingSim {
        for (c in input) when {
            c == '\b' -> backspace()
            composing.isNotEmpty() && !isSeparator(c) -> composing.append(c)
            composing.isEmpty() && isWordStart(c) && !touchingWord() ->
                composing.append(if (autoCaps && sentenceStart()) c.uppercaseChar() else c)
            composing.isEmpty() && !isSeparator(c) -> text.append(c)
            else -> separator(c)
        }
        return this
    }

    /** like HeliBoard: deleting into a word makes it the word being typed again */
    private fun backspace() {
        if (composing.isNotEmpty()) { composing.setLength(composing.length - 1); return }
        if (text.isEmpty()) return
        text.setLength(text.length - 1)
        var i = text.length
        while (i > 0 && (text[i - 1].isLetter() || text[i - 1] == '\'' || text[i - 1] == '-')) i--
        if (i < text.length) { composing.append(text, i, text.length); text.setLength(i) }
    }

    /** the text with the word still being typed */
    fun result() = text.toString() + composing

    /** where the keyboard turns on shift by itself */
    private fun sentenceStart(): Boolean {
        val t = text.trimEnd(' ')
        return t.isEmpty() || t.last() in ".!?\n" && (t.length < text.length || t.last() == '\n')
    }

    private fun touchingWord(): Boolean {
        val b = text.lastOrNull() ?: return false
        return b.isLetter() || b == '\'' || b == '-'
    }

    private fun sentencePrev(): List<String> {
        // what HeliBoard's NgramContext gives: the last two words of this sentence, or the sentence start
        val t = text.toString()
        val cut = maxOf(t.lastIndexOfAny(charArrayOf('.', '!', '?', '\n')), -1)
        val words = t.substring(cut + 1).split(Regex("[^\\p{L}'’-]+")).filter { it.isNotEmpty() }
        return if (words.isEmpty()) listOf(PersonalNgram.BOS) else words.takeLast(2)
    }

    private fun glued(): Boolean {
        if (text.length < 2) return false
        val a = text[text.length - 2]; val s = text[text.length - 1]
        return a.isLetter() && !s.isLetter() && !s.isWhitespace() && s != '\'' && s != '’' && s != '-'
    }

    private fun separator(c: Char) {
        val wasComposing = composing.isNotEmpty()
        if (wasComposing) commitWord(c)
        when (c) {
            ' ' -> { text.append(' '); onSpace() }
            '\n' -> { applyDeferredNow(); text.append('\n'); review() }
            else -> { text.append(c); if (wasComposing && ContextReviser.endsWord(c.code)) review() }
        }
    }

    private fun commitWord(sep: Char) {
        val typed = composing.toString()
        composing.setLength(0)
        val cands = dict.candidates(typed)
        val known = dict.isWord(typed)
        val prev = sentencePrev()
        val ctx = SmartCorrect.tidyContext(text.toString().takeLast(SmartCorrect.CONTEXT_CHARS))
        val res = corrector.evaluate(typed, known, cands, prev, ctx, aggressiveness, true)
        ContextReviser.debug?.invoke("type $typed: ${res.verdict} best=${res.best.word} lm=${res.lmUsed} " +
            cands.take(6).joinToString(" ") { it.word } + " :: " + res.debug)
        // like Suggest: never with digits, never for a mostly upper-case word
        val mostlyCaps = typed.count { it.isUpperCase() } > 1 && !typed.all { !it.isLetter() || it.isUpperCase() }
        var auto: String? = if (res.verdict == Verdict.CORRECT && res.lmUsed && typed.length > 1
            && typed.none { it.isDigit() } && !mostlyCaps) res.best.word else null
        if (auto != null && symbolsOn && glued()) auto = null // like InputLogic: only with symbol fixes on
        deferred = null
        // like InputLogic: a dictionary word before punctuation is left to the earlier-word check, which sees it
        if (auto != null && ContextReviser.endsWord(sep.code) && reviseCount > 0 && corrector.isKnown(typed, known, cands)) auto = null
        if (auto != null && !sep.isWhitespace() && symbolsOn) {
            deferred = Revision(typed + sep, auto + sep, typed, typed, auto, prev)
            auto = null
        }
        val committed = auto ?: typed
        if (auto != null) { log.add("auto: $typed -> $auto"); memory.onAccepted(typed, auto) }
        text.append(committed)
        recent.add(WordRecord(typed, committed, cands, known, false))
        if (learn && committed.first().isLetter()) personal.learn(prev, committed)
    }

    private fun applyDeferredNow() {
        val d = deferred ?: return
        deferred = null
        if (text.endsWith(d.before)) apply(d, "deferred")
    }

    private fun onSpace() {
        val d = deferred
        deferred = null
        if (d != null && text.endsWith(d.before + " ")) {
            apply(Revision(d.before + " ", d.after + " ", d.typed, d.from, d.to, d.prev), "deferred")
        }
        review()
    }

    private fun review() {
        val r = ContextReviser.review(text.toString().takeLast(SmartCorrect.CONTEXT_CHARS), recent.snapshot(), lm,
            corrector, reviseCount, aggressiveness, symbols = if (symbolsOn) symbols else null)
        if (r != null) apply(r, "revise")
    }

    private fun apply(r: Revision, kind: String) {
        val t = text.toString()
        val start = t.lastIndexOf(r.before)
        if (start < 0) { log.add("$kind LOST: ${r.before} -> ${r.after}"); return }
        text.replace(start, start + r.before.length, r.after)
        log.add("$kind: ${r.from} -> ${r.to}" + if (r.typed != r.from) " (typed ${r.typed})" else "")
        if (kind == "deferred") recent.recommit(r.from, r.to)
        else recent.replace(r.from, WordRecord(r.typed, r.to, emptyList(), true, true))
        if (learn) {
            personal.unlearn(r.prev, r.from)
            personal.learn(r.prev, r.to)
        }
    }
}
