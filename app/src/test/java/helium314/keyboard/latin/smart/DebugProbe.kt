// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smart

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/** prints what the earlier-word check sees for a few texts (SMART_PROBE="left|word|rest;..."), for debugging */
class DebugProbe {
    @Test fun probe() {
        assumeTrue(RealLm.available && System.getenv("SMART_PROBE") != null)
        val lm = RealLm.lm!!
        for (q in System.getenv("SMART_PROBE")!!.split(';')) {
            val (left, word, rest) = q.split('|')
            val cands = listOf(word) + ContextReviser.alternatives(word) + RealLm.dict.candidates(word).take(5).map { it.word }
            val s = lm.score(SmartCorrect.tidyContext(left), cands.map { it + rest })!!
            println("PROBE [$left] _$word _[$rest]: " + cands.indices.joinToString(" ") { "%s=%.2f".format(cands[it], s[it]) })
        }
    }
}

class NeighborProbe {
    @Test fun dot() {
        println("NEIGH . -> " + qwertyNeighbors.of('.').joinToString { "${it.letter}:%.2f".format(it.distance) })
        println("NEIGH , -> " + qwertyNeighbors.of(',').joinToString { "${it.letter}:%.2f".format(it.distance) })
    }
}

/** writes the test classpath (SMART_CLASSPATH=file), to run these tests on another computer without Gradle */
class ClasspathDump {
    @Test fun dump() {
        val f = System.getenv("SMART_CLASSPATH") ?: return
        java.io.File(f).writeText(System.getProperty("java.class.path"))
    }
}
