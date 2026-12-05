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
        assertNull(r.complete("tjo", 1))          // the same word again ends the request
        assertNull(r.complete("tho", 2))
        r.begin("tjo", 0)
        assertEquals("tjo" to "tho", r.complete("Tho", 2)) // capitalised at a sentence start: stored lower case
        assertNull(r.complete("other", 3))         // only the next word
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
