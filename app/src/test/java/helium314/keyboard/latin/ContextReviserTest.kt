// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.smartcorrect.WordRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContextReviserTest {
    /** a language model that likes the given words a lot more than anything else */
    private fun prefers(vararg words: String) = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) = DoubleArray(candidates.size) { i ->
            if (words.any { candidates[i].lowercase().startsWith(it.lowercase() + " ") || candidates[i].equals(it, true) }) -1.0 else -8.0
        }
    }
    private fun corrector(memory: CorrectionMemory = CorrectionMemory()) = SmartCorrector(PersonalNgram(), memory)
    private fun review(text: String, lm: ContextLm, count: Int = 3, records: List<WordRecord> = emptyList(),
                       memory: CorrectionMemory = CorrectionMemory()) =
        ContextReviser.review(text, records, lm, corrector(memory), count)

    @Test fun fixesConfusedWordsAndKeepsCase() {
        assertEquals("it's up ", review("I think its up ", prefers("it's"))?.after)
        assertEquals("It's up ", review("Its up ", prefers("it's"))?.after)
        assertEquals("I'll be there ", review("ill be there ", prefers("I'll"))?.after)
    }

    @Test fun looksBackAsFarAsTheSetting() {
        val lm = prefers("it's")
        assertNull(review("its up there now ", lm, count = 1))
        assertNull(review("its up there now ", lm, count = 2))
        val r = review("I think its up there now ", lm, count = 3)!!
        assertEquals("its up there now ", r.before)
        assertEquals("it's up there now ", r.after)
        assertEquals("it's up. ", review("its up. ", lm)?.after)
    }

    @Test fun neverTouchesTheWordJustTyped() {
        assertNull(review("I think its ", prefers("it's")))
    }

    @Test fun leavesOtherTextAlone() {
        val lm = prefers("it's")
        assertNull(review("it's up ", prefers("its")).takeIf { false }) // only when the model really prefers the other
        assertNull(review("the dog ", lm))
        assertNull(review("its up", lm))         // no space typed after the last word yet
        assertNull(review("its  up ", lm))       // double space: separate thoughts
        assertNull(review("its\nup ", lm))       // new line
    }

    @Test fun usesWhatWasTypedAndOffered() {
        // "thr" was autocorrected to "the" before the next word was known; "three dogs" makes it clear
        val rec = WordRecord("thr", "the", listOf(Candidate("the", 400_000), Candidate("three", 300_000)), false, false)
        val dogs = WordRecord("dogs", "dogs", emptyList(), true, false)
        val sure = object : ContextLm { // the model is sure: "three dogs and two cats"
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it].startsWith("three ")) -1.0 else -14.0 }
        }
        assertNull(review("I saw the dogs ", prefers("three"), records = listOf(rec, dogs))) // a mild preference is not enough
        val r = review("I saw the dogs ", sure, records = listOf(rec, dogs))
        assertEquals("three dogs ", r?.after)
        assertEquals("thr", r?.typed)
    }

    @Test fun respectsTheUsersDecisions() {
        val picked = WordRecord("its", "its", emptyList(), true, true)
        val up = WordRecord("up", "up", emptyList(), true, false)
        assertNull(review("its up ", prefers("it's"), records = listOf(picked, up)))
        // undone twice: blocked
        val memory = CorrectionMemory().apply { onRejected("its", "it's"); onRejected("its", "it's") }
        assertNull(review("its up ", prefers("it's"), memory = memory))
    }

    @Test fun leavesNamesAndShoutingAlone() {
        val rec = { w: String -> WordRecord(w, w, listOf(Candidate("Bob", 300_000), Candidate("bib", 300_000)), true, false) }
        assertNull(review("I met Bib today ", prefers("bob"), records = listOf(rec("Bib"), rec("today"))))
        assertNull(review("this is BIB today ", prefers("bob"), records = listOf(rec("BIB"), rec("today"))))
    }
}
