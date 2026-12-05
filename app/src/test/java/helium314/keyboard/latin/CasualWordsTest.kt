// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.NeuralScorer
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.EditModel
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.smartcorrect.Verdict
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CasualWordsTest {
    private val corrector = SmartCorrector(PersonalNgram(), CorrectionMemory())

    @Test fun textingWordsStay() {
        val r = corrector.evaluate("lol", false, listOf(Candidate("oil", 400_000), Candidate("lot", 300_000)), listOf("<s>"), "", 1.0)
        assertEquals(Verdict.KEEP, r.verdict)
    }

    @Test fun dictionaryFixesStillApply() {
        val r = corrector.evaluate("dont", false, listOf(Candidate("don't", 400_000, whitelisted = true)), listOf("<s>"), "")
        assertEquals(Verdict.CORRECT, r.verdict)
    }

    @Test fun missingSpaceIsCheap() {
        assertTrue(EditModel.cost("upthere", "up there") < 0.5)
        assertTrue(EditModel.cost("upbthere", "up there") < 0.6)
        assertTrue(EditModel.cost("upthere", "up three") > EditModel.cost("upthere", "up there"))
    }

    @Test fun splitsClumpedWords() {
        val cands = listOf(Candidate("up there", 250_000), Candidate("up three", 260_000), Candidate("upper", 100_000))
        // without the language model it only ranks the split first, and leaves the decision to context
        assertEquals("up there", corrector.evaluate("upthere", false, cands, listOf("is", "it"), "").best.word)
        val lm = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it] == "up there") -3.0 else -14.0 }
        }
        val withLm = SmartCorrector(PersonalNgram(), CorrectionMemory(), NeuralScorer(lm, synchronous = true))
        val r = withLm.evaluate("upthere", false, cands, listOf("is", "it"), "is it")
        assertEquals("up there", r.best.word)
        assertEquals(Verdict.CORRECT, r.verdict)
    }
}
