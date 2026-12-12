// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.ContextReviser
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.random.Random
import kotlin.test.Test

/**
 * Real sentences typed through [TypingSim]: as written (nothing may change), with one commonly confused word swapped
 * (its / it's...), and with one keyboard typo. Counts what was fixed and what was harmed. Needs SMART_BOOK (plain
 * text, e.g. big.txt) and/or SMART_SMS (SMS Spam Collection); SMART_N sentences per kind (default 150).
 */
class CorpusEval {
    private val reportDir = File(generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "smart/tests").isDirectory }, "app/build/smart-report").apply { mkdirs() }
    private val n = System.getenv("SMART_N")?.toInt() ?: 150

    private fun book(f: File, rnd: Random): List<String> {
        val text = f.readText().replace(Regex("\\s+"), " ")
        return text.split(Regex("(?<=[.!?])\\s+")).map { it.trim() }
            .filter { s -> s.split(' ').size in 6..22 && s.matches(Regex("[A-Z][A-Za-z' ,]+[.!?]")) }
            .shuffled(rnd)
    }

    private fun sms(f: File, rnd: Random): List<String> = f.readLines().filter { it.startsWith("ham\t") }
        .map { it.substringAfter('\t').trim().replace(Regex("\\s+"), " ") }
        .filter { s -> s.split(' ').size in 5..25 && s.matches(Regex("[A-Za-z][A-Za-z' ,.?!]+")) && !s.contains("..") }
        .shuffled(rnd)

    private val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private fun near(c: Char): List<Char> {
        val r = rows.indexOfFirst { c in it }; if (r < 0) return listOf(c)
        val i = rows[r].indexOf(c)
        val out = ArrayList<Char>()
        for (dr in -1..1) { val row = rows.getOrNull(r + dr) ?: continue
            for (di in -1..1) { val j = i + di + (if (dr == 0) 0 else if (dr < 0) 0 else -0); if (dr == 0 && di == 0) continue
                row.getOrNull(j)?.let { out.add(it) } } }
        return out
    }

    private fun typo(w: String, rnd: Random): String {
        val i = rnd.nextInt(1, w.length) // not the first letter, like most real typos
        return when (rnd.nextInt(5)) {
            0 -> w.substring(0, i) + near(w[i].lowercaseChar()).random(rnd) + w.substring(i + 1)
            1 -> if (w.length > 3) w.removeRange(i, i + 1) else w.substring(0, i) + near(w[i]).random(rnd) + w.substring(i + 1)
            2 -> w.substring(0, i) + near(w[i].lowercaseChar()).random(rnd) + w.substring(i)
            3 -> if (i < w.length - 1) w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) else w + w.last()
            else -> w.substring(0, i) + w[i] + w.substring(i)
        }
    }

    class Tally(val name: String) {
        var total = 0; var fixed = 0; var harmed = 0; var harmedWords = 0; var words = 0
        val examples = ArrayList<String>()
        fun line() = "%-14s n=%d  fixed %d (%.0f%%)  sentences harmed %d (%.1f%%)  words harmed %d of %d (%.2f%%)".format(
            name, total, fixed, 100.0 * fixed / maxOf(total, 1), harmed, 100.0 * harmed / maxOf(total, 1),
            harmedWords, words, 100.0 * harmedWords / maxOf(words, 1))
    }

    private fun words(s: String) = s.trim().split(' ').filter { it.isNotEmpty() }

    private fun run(t: Tally, original: String, typed: String, target: Int) {
        val sim = TypingSim(RealLm.lm!!, RealLm.dict, autoCaps = false).type("$typed ")
        val got = words(sim.result()); val want = words(original)
        t.total++; t.words += want.size - (if (target >= 0) 1 else 0)
        if (got.size != want.size) { t.harmed++; t.harmedWords++; t.examples.add("SPLIT  $typed\n    -> ${sim.result()}  ${sim.log}"); return }
        if (target >= 0 && got[target] == want[target]) t.fixed++
        val bad = want.indices.filter { it != target && got[it] != want[it] }
        if (bad.isNotEmpty()) {
            t.harmed++; t.harmedWords += bad.size
            t.examples.add("HARM   $typed\n    -> ${sim.result()}  ${sim.log}")
        } else if (target >= 0 && got[target] != want[target]) t.examples.add("MISS   $typed  (want ${want[target]})\n    -> ${sim.result()}  ${sim.log}")
    }

    @Test fun corpus() {
        assumeTrue(RealLm.available && (System.getenv("SMART_BOOK") != null || System.getenv("SMART_SMS") != null))
        val rnd = Random(7)
        val sets = buildList {
            System.getenv("SMART_BOOK")?.let { add("book" to book(File(it), rnd)) }
            System.getenv("SMART_SMS")?.let { add("sms" to sms(File(it), rnd)) }
        }
        val out = StringBuilder()
        val margins = System.getenv("SMART_MARGINS")?.split(',')?.map { it.toDouble() } ?: listOf(ContextReviser.confusableMargin)
        for (margin in margins) {
        ContextReviser.confusableMargin = margin
        out.append("### confusable margin $margin\n")
        for ((name, sents) in sets) {
            val clean = Tally("$name clean"); val conf = Tally("$name confused"); val typo = Tally("$name typo")
            for (s in sents.take(n)) run(clean, s, s, -1)
            // a commonly confused word swapped (not the last word: that one is judged while typing)
            sents.asSequence().mapNotNull { s ->
                val w = words(s)
                val idx = w.indices.filter { it < w.size - 1 && ContextReviser.alternatives(w[it].trimEnd(',', '.', '!', '?')).isNotEmpty() }
                if (idx.isEmpty()) null else s to idx.random(rnd)
            }.take(n).forEach { (s, i) ->
                val w = words(s).toMutableList()
                val bare = w[i].trimEnd(',', '.', '!', '?'); val tail = w[i].substring(bare.length)
                w[i] = ContextReviser.alternatives(bare).random(rnd) + tail
                run(conf, s, w.joinToString(" "), i)
            }
            sents.asSequence().mapNotNull { s ->
                val w = words(s)
                val idx = w.indices.filter { it < w.size - 1 && w[it].length >= 4 && w[it].all { c -> c.isLowerCase() } }
                if (idx.isEmpty()) null else s to idx.random(rnd)
            }.take(n).forEach { (s, i) ->
                val w = words(s).toMutableList(); w[i] = typo(w[i], rnd)
                run(typo, s, w.joinToString(" "), i)
            }
            for (t in listOf(clean, conf, typo)) { out.append(t.line()).append('\n') }
            for (t in listOf(clean, conf, typo)) { out.append("\n== ${t.name}\n"); t.examples.forEach { out.append(it).append('\n') } }
            out.append("\n")
        }
        }
        File(reportDir, "corpus.txt").writeText(out.toString())
        println(out.lines().filter { it.contains(" n=") || it.startsWith("###") }.joinToString("\n"))
    }
}
