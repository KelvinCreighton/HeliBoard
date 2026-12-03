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
        fun norm(w: String) = w.lowercase().trim('\'', '’', '"')
    }

    @Synchronized fun clear() { counts.clear(); total = 0f; dirty = false }
    @Synchronized fun unigram(word: String) = counts[norm(word)] ?: 0f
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
        if (total < 20f) return null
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
