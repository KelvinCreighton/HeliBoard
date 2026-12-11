// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import java.io.File
import kotlin.math.ln

/**
 * Small adaptive word n-gram model (unigram..trigram) learned only from what the user types.
 * Everything stays on the device. Counts decay slowly so the model follows changing habits.
 */
class PersonalNgram(private val maxEntries: Int = 60_000) {
    private val counts = HashMap<String, Float>()
    private var total = 0f
    @Volatile var dirty = false; private set

    companion object {
        const val BOS = "<s>"
        private const val SEP = ' '
        private const val CTX = "*"   // marks the total count of a bigram/trigram context
        private const val MIN_TOTAL = 20f
        fun norm(w: String) = w.lowercase().trim('\'', '’', '"')
    }

    @Synchronized fun clear() { counts.clear(); total = 0f; dirty = false }
    @Synchronized fun unigram(word: String) = counts[norm(word)] ?: 0f
    /** all words learned, counted (decayed) */
    @Synchronized fun totalCount() = total
    /** below this the personal model is not used yet: too little is known */
    val activeFrom get() = MIN_TOTAL
    @Synchronized fun vocabularySize() = counts.keys.count { !it.contains(SEP) }

    /** record that [word] was typed after [prev] (most recent last, may be empty / start with [BOS]) */
    @Synchronized fun learn(prev: List<String>, word: String, weight: Float = 1f) {
        val w = norm(word)
        if (w.isEmpty()) return
        val p = prev.takeLast(2).map { norm(it) }
        bump(w, weight)
        if (p.isNotEmpty()) { bump("${p.last()}$SEP$w", weight); bump("${p.last()}$SEP$CTX", weight) }
        if (p.size == 2) { bump("${p[0]}$SEP${p[1]}$SEP$w", weight); bump("${p[0]}$SEP${p[1]}$SEP$CTX", weight) }
        total += weight
        dirty = true
        if (counts.size > maxEntries) prune()
    }

    @Synchronized fun unlearn(prev: List<String>, word: String) = learn(prev, word, -0.8f).also {
        // never go negative
        counts.entries.removeAll { it.value <= 0f }
    }

    /** the single words learned so far with how often they were written (decayed), most frequent first */
    @Synchronized fun words(): List<Pair<String, Float>> = counts.entries
        .filter { !it.key.contains(SEP) && it.key != BOS && it.key.any(Char::isLetter) }
        .map { it.key to it.value }.sortedByDescending { it.second }

    /** how many word pairs and triples are known */
    @Synchronized fun sequenceCount() = counts.keys.count { it.contains(SEP) && !it.endsWith("$SEP$CTX") }

    /** forgets [word] completely: on its own and in every pair or triple it is part of */
    @Synchronized fun removeWord(word: String): Boolean {
        val w = norm(word)
        val single = counts.remove(w)
        val keys = counts.keys.filter { k -> k.contains(SEP) && k.split(SEP).contains(w) }
        for (k in keys) {
            val v = counts.remove(k) ?: continue
            val parts = k.split(SEP)
            val ctxParts = parts.dropLast(1)
            // the count of the context this sequence belonged to goes down with it
            if (parts.last() == w && w !in ctxParts) {
                val ctx = (ctxParts + CTX).joinToString(SEP.toString())
                val left = (counts[ctx] ?: 0f) - v
                if (left > 0f) counts[ctx] = left else counts.remove(ctx)
            }
        }
        if (single != null) total = (total - single).coerceAtLeast(0f)
        if (single != null || keys.isNotEmpty()) dirty = true
        return single != null || keys.isNotEmpty()
    }

    private fun bump(key: String, w: Float) { counts[key] = (counts[key] ?: 0f) + w }

    private fun prune() {
        // exponential decay + drop rare entries
        val it = counts.entries.iterator()
        while (it.hasNext()) { val e = it.next(); e.setValue(e.value * 0.7f); if (e.value < 0.9f) it.remove() }
        total *= 0.7f
    }

    /**
     * log P(word | prev). Interpolated n-gram with unigram floor; returns null if the model has
     * essentially no knowledge (so callers can ignore it instead of treating it as evidence).
     */
    @Synchronized fun logProb(prev: List<String>, word: String): Double? {
        if (total < MIN_TOTAL) return null
        val w = norm(word)
        val p = prev.takeLast(2).map { norm(it) }
        val vocab = counts.size.coerceAtLeast(1)
        val c1 = (counts[w] ?: 0f).toDouble()
        val pUni = (c1 + 0.05) / (total + 0.05 * vocab * 4)
        var prob = pUni
        if (p.isNotEmpty()) {
            val ctx = counts["${p.last()}$SEP$CTX"] ?: 0f
            val c2 = counts["${p.last()}$SEP$w"] ?: 0f
            if (ctx > 0f && c2 > 0f) {
                val l2 = ctx / (ctx + 2.0)
                prob = l2 * (c2 / ctx) + (1 - l2) * prob
            }
        }
        if (p.size == 2) {
            val ctx3 = counts["${p[0]}$SEP${p[1]}$SEP$CTX"] ?: 0f
            val c3 = counts["${p[0]}$SEP${p[1]}$SEP$w"] ?: 0f
            if (ctx3 > 0f && c3 > 0f) {
                val l3 = ctx3 / (ctx3 + 1.5)
                prob = l3 * (c3 / ctx3) + (1 - l3) * prob
            }
        }
        return ln(prob)
    }

    @Synchronized fun save(file: File) {
        if (!dirty) return
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { w ->
            w.write("v1\t$total\n")
            for ((k, v) in counts) { w.write(k.replace('\t', ' ')); w.write("\t"); w.write(v.toString()); w.write("\n") }
        }
        tmp.renameTo(file)
        dirty = false
    }

    @Synchronized fun load(file: File) {
        if (!file.exists()) return
        runCatching {
            file.bufferedReader().useLines { lines ->
                val it = lines.iterator()
                if (!it.hasNext()) return
                val header = it.next().split('\t')
                if (header.firstOrNull() != "v1") return
                counts.clear(); total = header.getOrNull(1)?.toFloatOrNull() ?: 0f
                for (l in it) { val t = l.split('\t'); if (t.size == 2) t[1].toFloatOrNull()?.let { v -> counts[t[0]] = v } }
            }
        }
    }
}
