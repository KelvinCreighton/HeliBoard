// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.random.Random
import kotlin.test.Test

/**
 * How much the language model prefers the right one of two commonly confused words once 1..3 words follow, on real
 * text: for words used correctly (a change would be wrong) and for swapped ones (a change is wanted). For tuning.
 */
class ConfusableGaps {
    @Test fun gaps() {
        assumeTrue(RealLm.available && System.getenv("SMART_GAPS") != null)
        val lm = RealLm.lm!!
        val rnd = Random(3)
        val sents = ArrayList<String>()
        System.getenv("SMART_BOOK")?.let { f -> sents += File(f).readText().replace(Regex("\\s+"), " ")
            .split(Regex("(?<=[.!?])\\s+")).filter { s -> s.split(' ').size in 6..30 && s.matches(Regex("[A-Z][A-Za-z' ,;]+[.!?]")) }
            .shuffled(rnd).take(4000) }
        System.getenv("SMART_SMS")?.let { f -> sents += File(f).readLines().filter { it.startsWith("ham\t") }
            .map { it.substringAfter('\t').trim() }.filter { s -> s.split(' ').size in 5..30 && s.matches(Regex("[A-Za-z][A-Za-z' ,.?!]+")) } }
        // gap = LM(alternative) - LM(word as written), at 1, 2, 3 following words
        val right = ArrayList<DoubleArray>(); val wrong = ArrayList<DoubleArray>(); val group = ArrayList<String>()
        val perGroup = HashMap<String, Int>()
        val examples = StringBuilder()
        var count = 0
        for (s in sents) {
            val w = s.split(' ')
            for (i in 0 until w.size - 1) {
                val bare = w[i].trimEnd(',', '.', '!', '?', ';')
                val alts = ContextReviser.alternatives(bare)
                if (alts.isEmpty() || bare != w[i]) continue
                val key = (alts + bare).map { it.lowercase() }.sorted().joinToString("/")
                // at most 40 of each pair, so the easy ones (to / too) don't hide the hard ones
                if ((perGroup[key] ?: 0) >= 40) continue
                perGroup[key] = (perGroup[key] ?: 0) + 1
                count++
                val left = SmartCorrect.tidyContext(w.subList(0, i).joinToString(" "))
                val alt = alts.random(rnd)
                val gR = DoubleArray(3) { Double.NaN }; val gW = DoubleArray(3) { Double.NaN }
                for (k in 1..3) {
                    if (i + k >= w.size) break
                    val rest = " " + w.subList(i + 1, i + 1 + k).joinToString(" ").trimEnd('.', '!', '?', ',')
                    val sc = lm.score(left, listOf(bare + rest, alt + rest)) ?: continue
                    gR[k - 1] = sc[1] - sc[0]   // written right: the alternative would be a wrong change
                    gW[k - 1] = sc[0] - sc[1]   // written as the alternative: the change back is wanted
                }
                right.add(gR); wrong.add(gW); group.add(key)
                if (gR.filter { !it.isNaN() }.maxOrNull()?.let { it > 1.0 } == true)
                    examples.append("FP %.2f  %s [%s->%s]\n".format(gR.filter { !it.isNaN() }.max(), s, bare, alt))
            }
        }
        val out = StringBuilder("occurrences: ${right.size}\nthreshold  wrongly-changed(any of 3)  fixed(any of 3)\n")
        for (t in listOf(0.0, 0.5, 1.0, 1.5, 2.0, 2.5, 3.0, 3.5, 4.0, 5.0)) {
            val fp = right.count { g -> g.any { !it.isNaN() && it > t } }
            val tp = wrong.count { g -> g.any { !it.isNaN() && it > t } }
            out.append("%5.1f   %5.1f%%   %5.1f%%\n".format(t, 100.0 * fp / right.size, 100.0 * tp / wrong.size))
        }
        out.append("\nper pair at 1 / 2 / 3 / 4: wrongly changed | fixed\n")
        for (g in group.distinct().sorted()) {
            val ix = group.indices.filter { group[it] == g }
            out.append("%-22s n=%3d ".format(g, ix.size))
            for (t in listOf(1.0, 2.0, 3.0, 4.0)) {
                val fp = ix.count { i -> right[i].any { !it.isNaN() && it > t } }
                val tp = ix.count { i -> wrong[i].any { !it.isNaN() && it > t } }
                out.append(" %3.0f|%3.0f".format(100.0 * fp / ix.size, 100.0 * tp / ix.size))
            }
            out.append('\n')
        }
        File("build/smart-report").mkdirs()
        File("build/smart-report/gaps.txt").writeText(out.toString() + "\n" + examples)
        println(out)
    }
}
