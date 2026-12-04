// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.Replacements
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReplacementsTest {
    @Test fun addApplyRemove() {
        val r = Replacements()
        r.begin("tjo", 0)
        assertNull(r.complete("tjo", 1))
        assertEquals("tjo" to "tho", r.complete("tho", 2))
        assertEquals("tho", r.get("tjo"))
        assertEquals("Tho", r.get("Tjo"))
        r.remove("tjo")
        assertNull(r.get("tjo"))
    }

    @Test fun requestExpires() {
        val r = Replacements()
        r.begin("tjo", 0)
        assertNull(r.complete("tho", 200_000))
    }
}
