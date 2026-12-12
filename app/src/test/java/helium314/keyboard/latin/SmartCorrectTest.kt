// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.EditModel
import helium314.keyboard.latin.smartcorrect.NeuralScorer
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.smartcorrect.Verdict
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SmartCorrectTest {
    private fun cands(vararg c: Pair<String, Int>) = c.map { Candidate(it.first, it.second) }
    private fun prefers(w: String) = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) = DoubleArray(candidates.size) { if (candidates[it] == w) -3.0 else -12.0 }
    }
    private fun corrector(lm: ContextLm? = null) = SmartCorrector(PersonalNgram(), CorrectionMemory(), lm?.let { NeuralScorer(it, synchronous = true) })

    // ---- edit model ----------------------------------------------------------------------------------

    @Test fun adjacentKeyIsCheaperThanFarKey() {
        assertTrue(EditModel.cost("gello", "hello") < EditModel.cost("pello", "hello"))
    }

    @Test fun transpositionIsCheap() {
        assertTrue(EditModel.cost("teh", "the") < 0.6)
        assertTrue(EditModel.cost("teh", "the") < EditModel.cost("teh", "tea"))
    }

    @Test fun missingApostropheIsAlmostFree() {
        assertTrue(EditModel.cost("im", "i'm") < 0.3)
        assertTrue(EditModel.cost("dont", "don't") < 0.3)
    }

    @Test fun doubledLetterIsCheap() {
        assertTrue(EditModel.cost("definately", "definitely") < 1.3)
        assertTrue(EditModel.cost("occured", "occurred") < 0.5)
    }

    @Test fun identicalIsFree() = assertEquals(0.0, EditModel.cost("word", "Word"))

    // ---- personal n-gram -----------------------------------------------------------------------------

    @Test fun ngramLearnsContext() {
        val m = PersonalNgram()
        repeat(30) { m.learn(listOf("good"), "morning"); m.learn(listOf("good"), "night") }
        repeat(30) { m.learn(listOf("hexagon"), "sdk") }
        val p1 = m.logProb(listOf("hexagon"), "sdk")!!
        val p2 = m.logProb(listOf("hexagon"), "night")!!
        assertTrue(p1 > p2 + 1.0, "sdk should follow hexagon much more likely than night: $p1 vs $p2")
    }

    @Test fun ngramIsSilentWhenUntrained() = assertEquals(null, PersonalNgram().logProb(listOf("a"), "b"))

    @Test fun ngramPersists() {
        val f = File.createTempFile("ngram", ".tsv")
        val m = PersonalNgram(); repeat(30) { m.learn(listOf("hello"), "world") }
        m.save(f)
        val m2 = PersonalNgram(); m2.load(f)
        assertEquals(m.unigram("world"), m2.unigram("world"))
        f.delete()
    }

    // ---- correction memory ---------------------------------------------------------------------------

    @Test fun revertedCorrectionIsBlocked() {
        val mem = CorrectionMemory()
        assertTrue(!mem.isBlocked("hexagn", "hexagon"))
        mem.onAccepted("hexagn", "hexagon"); mem.onRejected("hexagn", "hexagon")
        assertTrue(mem.isBlocked("hexagn", "hexagon"))
        assertTrue(mem.bias("hexagn", "hexagon") < 0)
    }

    @Test fun manualPickBuildsPositiveBias() {
        val mem = CorrectionMemory()
        repeat(2) { mem.onPicked("thier", "their") }
        assertTrue(mem.bias("thier", "their") > 0.5)
    }

    @Test fun memoryPersists() {
        val f = File.createTempFile("corr", ".tsv")
        val mem = CorrectionMemory(); mem.onRejected("ill", "I'll"); mem.onPicked("teh", "the"); mem.save(f)
        val mem2 = CorrectionMemory(); mem2.load(f)
        assertNotNull(mem2.stat("ill", "i'll")); assertEquals(1, mem2.stat("ill", "I'll")!!.rejected)
        f.delete()
    }

    // ---- decision logic ------------------------------------------------------------------------------

    @Test fun obviousTypoIsCorrected() {
        val r = corrector(prefers("the")).evaluate("teh", false, cands("the" to 900000, "tea" to 300000, "ten" to 200000), listOf("<s>"), "")
        assertEquals("the", r.best.word); assertEquals(Verdict.CORRECT, r.verdict)
    }

    @Test fun validWordIsLeftAloneWithoutStrongContext() {
        val r = corrector().evaluate("form", true, cands("from" to 800000, "farm" to 100000), listOf("a"), "")
        assertEquals(Verdict.KEEP, r.verdict)
    }

    @Test fun neuralLmCanFixRealWordErrorsInContext() {
        // pretend LM: strongly prefers "from" after "a letter"
        val lm = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it] == "from") -3.0 else -12.0 }
        }
        val r = corrector(lm).evaluate("form", true, cands("from" to 800000, "farm" to 100000), listOf("letter"), "a letter")
        assertEquals("from", r.best.word)
        // a word that is often confused with the other waits for the words after it (the earlier-word check decides
        // then), so a right "too" at the end of "I want to go too" is not turned into "to" before anything follows
        assertEquals(Verdict.KEEP, r.verdict)
        val r2 = corrector(lm).evaluate("frm", false, cands("from" to 800000, "farm" to 100000), listOf("letter"), "a letter")
        assertEquals("from", r2.best.word); assertEquals(Verdict.CORRECT, r2.verdict)
    }

    @Test fun neuralLmDoesNotOverrideCorrectValidWord() {
        val lm = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it] == "form") -4.0 else -5.0 }
        }
        val r = corrector(lm).evaluate("form", true, cands("from" to 800000), listOf("the"), "fill out the")
        assertEquals(Verdict.KEEP, r.verdict)
    }

    @Test fun rejectedCorrectionIsNotRepeated() {
        val c = corrector(prefers("hexagon"))
        val args = Triple("hexagno", false, cands("hexagon" to 500000, "hexagram" to 100000))
        assertEquals(Verdict.CORRECT, c.evaluate(args.first, args.second, args.third, listOf("<s>"), "").verdict)
        c.memory.onAccepted("hexagno", "hexagon"); c.memory.onRejected("hexagno", "hexagon")
        assertEquals(Verdict.KEEP, c.evaluate(args.first, args.second, args.third, listOf("<s>"), "").verdict)
    }

    @Test fun usersOwnWordIsProtected() {
        val c = corrector()
        repeat(40) { c.personal.learn(listOf("my", "name"), "kelvin") }   // trains the model so it is "active"
        repeat(3) { c.personal.learn(listOf("hey"), "kelvinn") }          // user's own spelling of something
        val r = c.evaluate("kelvinn", false, cands("kelvin" to 400000), listOf("hey"), "")
        assertEquals(Verdict.KEEP, r.verdict)
    }

    @Test fun aggressivenessSlider() {
        val cs = cands("their" to 300000, "there" to 280000)
        val cautious = corrector().evaluate("thier", false, cs, listOf("<s>"), "", 0.0)
        val eager = corrector().evaluate("thier", false, cs, listOf("<s>"), "", 1.0)
        assertTrue(eager.margin == cautious.margin)
        assertTrue(!(cautious.verdict == Verdict.CORRECT && eager.verdict == Verdict.KEEP))
    }
}
