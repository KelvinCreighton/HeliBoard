// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.OneLetter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OneLetterTest {
    @Test fun fixes() {
        assertEquals("I", OneLetter.fix("i", "en"))
        assertEquals("I", OneLetter.fix("j", "en"))
        assertEquals("I", OneLetter.fix("J", "en"))
        assertEquals("a", OneLetter.fix("s", "en"))
        assertEquals("A", OneLetter.fix("S", "en"))
    }

    @Test fun leavesOthersAlone() {
        for (w in listOf("I", "a", "u", "k", "ij")) assertNull(OneLetter.fix(w, "en"))
        assertNull(OneLetter.fix("i", "de"))
    }
}
