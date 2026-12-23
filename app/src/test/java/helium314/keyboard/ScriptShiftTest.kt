// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard

import helium314.keyboard.keyboard.internal.ScriptShift
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SUBSCRIPT
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.SUPERSCRIPT
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ScriptShiftTest {
    private var time = 10000L
    private val written = StringBuilder()

    @BeforeTest fun start() { ScriptShift.now = { time }; ScriptShift.reset() }
    @AfterTest fun end() = ScriptShift.reset()

    private fun tap(code: Int, after: Long = 1000) {
        time += after
        ScriptShift.onPress(code); ScriptShift.onTap(code); ScriptShift.onRelease(false)
    }
    private fun type(text: String) = text.forEach { written.append(ScriptShift.apply(it.toString())); ScriptShift.onTyped() }

    @Test fun once() {
        type("x"); tap(SUPERSCRIPT); type("2+y"); tap(SUBSCRIPT); type("12")
        assertEquals("x²+y₁2", written.toString())
    }
    @Test fun locked() {
        type("x"); tap(SUPERSCRIPT); tap(SUPERSCRIPT, 100); type("n+1"); tap(SUPERSCRIPT); type("n")
        assertEquals("xⁿ⁺¹n", written.toString())
    }
    @Test fun slowSecondTapSwitchesOff() {
        tap(SUPERSCRIPT); tap(SUPERSCRIPT); type("2")
        assertEquals("2", written.toString())
    }
    @Test fun otherKeyReplaces() {
        tap(SUPERSCRIPT); tap(SUPERSCRIPT, 100); tap(SUBSCRIPT, 100); type("22")
        assertEquals("₂2", written.toString())
    }
    @Test fun held() {
        ScriptShift.onPress(SUBSCRIPT); type("12"); ScriptShift.onTap(SUBSCRIPT); ScriptShift.onRelease(false); type("3")
        assertEquals("₁₂3", written.toString())
    }
    @Test fun slide() {
        ScriptShift.onPress(SUPERSCRIPT); ScriptShift.onRelease(true); type("ab")
        assertEquals("ᵃb", written.toString())
    }
    @Test fun characters() {
        assertEquals("¹⁰⁽ᵗʰ⁾", ScriptShift.convert("10(th)", SUPERSCRIPT))
        assertEquals("ᴬˢ", ScriptShift.convert("AS", SUPERSCRIPT)) // no upper case s
        assertEquals("ₐb!", ScriptShift.convert("Ab!", SUBSCRIPT))
        ('a'..'z').filter { it != 'q' }.forEach { assertEquals(false, ScriptShift.convert("$it", SUPERSCRIPT) == "$it", "$it") }
    }
}
