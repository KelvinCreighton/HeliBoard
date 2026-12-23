// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.internal

import android.graphics.Paint
import android.os.SystemClock
import androidx.core.graphics.PaintCompat
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode

/**
 * The superscript and subscript keys. They work like shift: tap for one character, tap twice to stay on, tap again to
 * switch off, or hold while typing. Text has no formatting, so only characters that Unicode has can be written, others
 * (like a lowered b) stay as they are.
 */
object ScriptShift {
    /** [SUPERSCRIPT][KeyCode.SUPERSCRIPT], [SUBSCRIPT][KeyCode.SUBSCRIPT], or 0 if off */
    var active = 0
        private set
    /** stays on until the key is tapped again */
    var isLocked = false
        private set
    private var held = 0
    private var usedWhileHeld = false
    private var lastTap = 0L

    /** changed in tests */
    internal var now: () -> Long = SystemClock::uptimeMillis
    internal var doubleTapTime = 400L

    fun isScriptKey(code: Int) = code == KeyCode.SUPERSCRIPT || code == KeyCode.SUBSCRIPT

    /** what the next character will be */
    val current get() = if (held != 0) held else active

    fun onPress(code: Int) {
        held = code
        usedWhileHeld = false
    }

    /** the key was tapped, or chosen when holding another key */
    fun onTap(code: Int) {
        val time = now()
        when {
            held == code && usedWhileHeld -> off()
            active != code -> { active = code; isLocked = false }
            !isLocked && time - lastTap < doubleTapTime -> isLocked = true
            else -> off()
        }
        lastTap = time
    }

    /** [withSliding]: the finger moves on to another key, which is then typed */
    fun onRelease(withSliding: Boolean) {
        if (withSliding && held != 0 && active != held) { active = held; isLocked = false }
        held = 0
    }

    /** to be called after something was typed */
    fun onTyped() {
        if (held != 0) usedWhileHeld = true
        else if (!isLocked) off()
    }

    fun reset() {
        off()
        held = 0
    }

    private fun off() {
        active = 0
        isLocked = false
    }

    /** [text] as it is written now */
    @JvmStatic
    fun apply(text: String): String = convert(text, current)

    fun convert(text: String, code: Int): String {
        val map = when (code) {
            KeyCode.SUPERSCRIPT -> superscripts
            KeyCode.SUBSCRIPT -> subscripts
            else -> return text
        }
        val result = StringBuilder()
        var i = 0
        while (i < text.length) {
            val char = text.codePointAt(i)
            i += Character.charCount(char)
            // not all upper case letters exist
            val new = map[char] ?: map[Character.toLowerCase(char)]
            if (new == null) result.appendCodePoint(char) else result.append(new)
        }
        return result.toString()
    }

    private fun map(from: String, to: String): Map<Int, String> {
        val chars = to.split(' ')
        return from.split(' ').mapIndexed { i, char -> char.codePointAt(0) to chars[i] }.toMap()
    }

    private val superscripts by lazy {
        val map = map(
            "0 1 2 3 4 5 6 7 8 9 + - − = ( ) a b c d e f g h i j k l m n o p r s t u v w x y z " +
                "A B D E G H I J K L M N O P R T U V W α β γ δ ε θ ι φ χ ə ŋ ʃ ʊ ʒ н",
            "⁰ ¹ ² ³ ⁴ ⁵ ⁶ ⁷ ⁸ ⁹ ⁺ ⁻ ⁻ ⁼ ⁽ ⁾ ᵃ ᵇ ᶜ ᵈ ᵉ ᶠ ᵍ ʰ ⁱ ʲ ᵏ ˡ ᵐ ⁿ ᵒ ᵖ ʳ ˢ ᵗ ᵘ ᵛ ʷ ˣ ʸ ᶻ " +
                "ᴬ ᴮ ᴰ ᴱ ᴳ ᴴ ᴵ ᴶ ᴷ ᴸ ᴹ ᴺ ᴼ ᴾ ᴿ ᵀ ᵁ ⱽ ᵂ ᵅ ᵝ ᵞ ᵟ ᵋ ᶿ ᶥ ᵠ ᵡ ᵊ ᵑ ᶴ ᶷ ᶾ ᵸ")
        // q came to Unicode in 2021, many phones can't show it
        val q = String(Character.toChars(0x107A5))
        if (runCatching { PaintCompat.hasGlyph(Paint(), q) }.getOrDefault(false)) map + ('q'.code to q) else map
    }

    private val subscripts by lazy { map(
        "0 1 2 3 4 5 6 7 8 9 + - − = ( ) a e h i j k l m n o p r s t u v x β γ ρ φ χ ə",
        "₀ ₁ ₂ ₃ ₄ ₅ ₆ ₇ ₈ ₉ ₊ ₋ ₋ ₌ ₍ ₎ ₐ ₑ ₕ ᵢ ⱼ ₖ ₗ ₘ ₙ ₒ ₚ ᵣ ₛ ₜ ᵤ ᵥ ₓ ᵦ ᵧ ᵨ ᵩ ᵪ ₔ") }

    /** all raised, then all lowered characters */
    val allCharacters get() = (superscripts.values + subscripts.values).distinct()
}
