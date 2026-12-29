// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.Test
import kotlin.test.fail

/**
 * The whole smart autocorrect with the real language model, on the edge cases in smart/tests/edge_cases.tsv.
 * Skipped unless the real model is available (see [RealLm]). Writes a report to build/smart-report/.
 */
@RunWith(RobolectricTestRunner::class) // the model loader writes to the Android log
class SmartScenarioTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "smart/tests").isDirectory }
    private val reportDir = File(root, "app/build/smart-report").apply { mkdirs() }

    class Case(val input: String, val expected: String, val group: String, val setup: String)

    private fun unescape(s: String) = s.replace("\\n", "\n").replace("\\b", "\b")
    private fun show(s: String) = s.replace("\n", "\\n").replace("\b", "\\b")

    private fun cases(file: File) = file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
        val c = it.split('\t')
        Case(unescape(c[0]), unescape(c[1]), c.getOrElse(2) { "" }, c.getOrElse(3) { "" })
    }

    fun sim(setup: String): TypingSim {
        val personal = PersonalNgram()
        var rev = 3
        var caps = true
        val pre = ArrayList<String>()
        for (part in setup.split(' ').filter { it.isNotEmpty() }) {
            when {
                part.startsWith("learn:") -> part.removePrefix("learn:").split(',').forEach { w ->
                    val (word, n) = w.split('*').let { it[0] to (it.getOrNull(1)?.toInt() ?: 1) }
                    repeat(n) { personal.learn(emptyList(), word) }
                }
                part == "nocaps" -> caps = false // no automatic capitals, like in a search box
                part.startsWith("rev:") -> rev = part.removePrefix("rev:").toInt()
                // typed before, with symbol fixes switched off ('_' for a space), learning as usual
                part.startsWith("off:") -> pre += part.removePrefix("off:").replace('_', ' ')
            }
        }
        val memory = CorrectionMemory()
        for (t in pre) TypingSim(RealLm.lm!!, RealLm.dict, personal, memory, reviseCount = rev, symbolsOn = false).type(t)
        return TypingSim(RealLm.lm!!, RealLm.dict, personal, memory, reviseCount = rev, autoCaps = caps)
    }

    @Test fun edgeCases() {
        assumeTrue("real language model not available", RealLm.available)
        val file = System.getenv("SMART_CASES")?.let { File(it) } ?: File(root, "smart/tests/edge_cases.tsv")
        val out = StringBuilder()
        var bad = 0
        val all = cases(file)
        val dbg = ArrayList<String>()
        if (System.getenv("SMART_DEBUG") != null) ContextReviser.debug = { dbg.add(it) }
        for (c in all) {
            dbg.clear()
            val s = sim(c.setup).type(c.input)
            val ok = s.result() == c.expected
            if (!ok) bad++
            out.append(if (ok) "ok  " else "BAD ").append("[${c.group}] ").append(show(c.input)).append('\n')
            if (!ok) out.append("      want: ").append(show(c.expected)).append("\n      got:  ").append(show(s.result())).append('\n')
            s.log.forEach { out.append("      . ").append(it).append('\n') }
            if (!ok) dbg.forEach { out.append("      ? ").append(it).append('\n') }
        }
        out.append("\n${all.size - bad} of ${all.size} as expected\n")
        File(reportDir, "edge_cases.txt").writeText(out.toString())
        println(out)
        if (System.getenv("SMART_STRICT") != null && bad > 0) fail("$bad cases not as expected, see app/build/smart-report")
    }
}
