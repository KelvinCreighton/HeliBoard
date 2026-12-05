// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import java.text.Normalizer
import kotlin.math.hypot
import kotlin.math.min

/**
 * Keyboard-aware error model: how "expensive" is it, in terms of plausibility, that [cost]'s `intended`
 * word was typed as `typed`? Cheap edits are the ones fingers actually make:
 * neighbouring-key substitutions, swapped letters, doubled/missing doubled letters, missing apostrophes.
 *
 * Costs are in roughly "nats": one far-away substitution / insertion / deletion is ~1.0.
 */
object EditModel {
    // QWERTY key centres in key-width units (rows are staggered)
    private val rows = listOf("qwertyuiop" to 0.0, "asdfghjkl" to 0.25, "zxcvbnm" to 0.75)
    private val keyPos: Map<Char, Pair<Double, Double>> = buildMap {
        rows.forEachIndexed { r, (letters, offset) ->
            letters.forEachIndexed { i, c -> put(c, (i + offset) to r.toDouble()) }
        }
    }
    private const val VOWELS = "aeiou"

    const val COST_ADJACENT_SUB = 0.45
    const val COST_FAR_SUB = 1.0
    const val COST_VOWEL_SUB = 0.75
    const val COST_INS_DEL = 1.0
    const val COST_DOUBLE_LETTER = 0.45
    const val COST_APOSTROPHE = 0.25
    const val COST_TRANSPOSE = 0.5
    /** a missing space between two words ("upthere") is one of the most common slips */
    const val COST_MISSING_SPACE = 0.35
    /** a bottom-row letter typed instead of the space bar ("upbthere") */
    const val COST_LETTER_FOR_SPACE = 0.5
    private const val NEAR_SPACE = "cvbnm"

    fun keyDistance(a: Char, b: Char): Double {
        val pa = keyPos[a.lowercaseChar()] ?: return 10.0
        val pb = keyPos[b.lowercaseChar()] ?: return 10.0
        return hypot(pa.first - pb.first, pa.second - pb.second)
    }

    fun isAdjacent(a: Char, b: Char) = a.lowercaseChar() != b.lowercaseChar() && keyDistance(a, b) < 1.6

    private fun subCost(typed: Char, intended: Char): Double {
        val t = typed.lowercaseChar(); val i = intended.lowercaseChar()
        if (t == i) return 0.0
        if (i == ' ') return if (t in NEAR_SPACE) COST_LETTER_FOR_SPACE else COST_FAR_SUB
        if (isAdjacent(t, i)) return COST_ADJACENT_SUB
        if (t in VOWELS && i in VOWELS) return COST_VOWEL_SUB
        // letter vs. its accented form: nearly free (typed "cafe" for "café")
        if (Normalizer.normalize(i.toString(), Normalizer.Form.NFD)[0] == t) return 0.15
        return COST_FAR_SUB
    }

    private fun insDelCost(c: Char, neighbour: Char?): Double = when {
        c == '\'' || c == '’' -> COST_APOSTROPHE
        c == ' ' -> COST_MISSING_SPACE
        neighbour != null && neighbour.lowercaseChar() == c.lowercaseChar() -> COST_DOUBLE_LETTER
        else -> COST_INS_DEL
    }

    /** Weighted Damerau-Levenshtein (optimal string alignment) cost of turning [intended] into what was [typed]. */
    fun cost(typed: String, intended: String): Double {
        val a = typed; val b = intended
        if (a == b) return 0.0
        val n = a.length; val m = b.length
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) d[i][0] = d[i - 1][0] + insDelCost(a[i - 1], a.getOrNull(i - 2))
        for (j in 1..m) d[0][j] = d[0][j - 1] + insDelCost(b[j - 1], b.getOrNull(j - 2))
        for (i in 1..n) for (j in 1..m) {
            var best = d[i - 1][j - 1] + subCost(a[i - 1], b[j - 1])
            best = min(best, d[i - 1][j] + insDelCost(a[i - 1], a.getOrNull(i - 2)))   // extra char typed
            best = min(best, d[i][j - 1] + insDelCost(b[j - 1], b.getOrNull(j - 2)))   // char missing in typed
            if (i > 1 && j > 1 && a[i - 1].lowercaseChar() == b[j - 2].lowercaseChar()
                && a[i - 2].lowercaseChar() == b[j - 1].lowercaseChar()
            ) best = min(best, d[i - 2][j - 2] + COST_TRANSPOSE)
            d[i][j] = best
        }
        return d[n][m]
    }
}
