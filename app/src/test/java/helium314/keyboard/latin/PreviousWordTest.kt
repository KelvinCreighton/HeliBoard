// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.PreviousWord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PreviousWordTest {
    // prefers "it's" by 4 nats
    private val lm = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) =
            DoubleArray(candidates.size) { if (candidates[it].lowercase().startsWith("it's")) -1.0 else -5.0 }
    }

    @Test fun fixesAndKeepsCase() {
        assertEquals("it's up ", PreviousWord.check("I think its up ", lm)?.after)
        assertEquals("It's up ", PreviousWord.check("Its up ", lm)?.after)
    }

    @Test fun looksFurtherBackWhenAsked() {
        assertNull(PreviousWord.check("its up there now ", lm, count = 1))
        val fix = PreviousWord.check("I think its up there now ", lm, count = 3)!!
        assertEquals("its up there now ", fix.before)
        assertEquals("it's up there now ", fix.after)
        assertEquals("it's up. ", PreviousWord.check("its up. ", lm)?.after)
    }

    @Test fun leavesOtherTextAlone() {
        assertNull(PreviousWord.check("it's up ", lm))
        assertNull(PreviousWord.check("the dog ", lm))
        assertNull(PreviousWord.check("its, up ", lm))
        assertNull(PreviousWord.check("its up", lm))
    }

    @Test fun learnsFromBeingUndone() {
        val memory = CorrectionMemory()
        memory.onRejected(PreviousWord.key("its"), "it's")
        assertNull(PreviousWord.check("its up ", lm, memory))
    }
}
