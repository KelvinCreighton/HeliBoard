// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

/**
 * Fixed corrections for one-letter English words. The decoder and the scoring in [SmartCorrector]
 * are unreliable for a single letter, so only these obvious cases are changed.
 */
object OneLetter {
    private val fixes = mapOf("i" to "I", "j" to "I", "s" to "a")

    /** the replacement for [typed], or null to leave it alone. Keeps a capital first letter. */
    fun fix(typed: String, language: String): String? {
        if (language != "en" || typed.length != 1) return null
        val fixed = fixes[typed.lowercase()] ?: return null
        val result = if (typed[0].isUpperCase()) fixed.uppercase() else fixed
        return result.takeIf { it != typed }
    }
}
