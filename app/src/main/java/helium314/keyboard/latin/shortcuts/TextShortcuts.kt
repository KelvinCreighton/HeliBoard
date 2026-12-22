// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.shortcuts

import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.suggestions.SuggestedWordInfo
import helium314.keyboard.latin.suggestions.SuggestedWords
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The user writes [shortcut], the keyboard writes out [text]. */
@Serializable
data class TextShortcut(val shortcut: String, val text: String)

/** [typed] is what is in the text field (may be capitalized), [text] is what replaces it. */
class ShortcutMatch(val typed: String, val text: String)

/**
 * Shortcuts the user added by hand in the settings. They are independent of autocorrect and the dictionaries: a shortcut
 * is always written out when the word ends, exactly as entered, and nothing is learned from it.
 * They are stored in the normal settings, so they are part of the backup.
 */
class TextShortcuts(val all: List<TextShortcut>) {
    private val texts = all.associate { key(it.shortcut) to it.text }
    /** how much text before the cursor [find] needs: longest shortcut, some opening punctuation, and what comes before */
    val lookBack = (all.maxOfOrNull { it.shortcut.length } ?: 0) + 5

    fun isEmpty() = all.isEmpty()

    /** The shortcut that ends at the end of [textBeforeCursor]. It must be a whole word, only quotes or brackets may be before it. */
    fun find(textBeforeCursor: String): ShortcutMatch? {
        if (texts.isEmpty()) return null
        var word = textBeforeCursor.takeLastWhile { !it.isWhitespace() }
        while (word.isNotEmpty()) {
            texts[key(word)]?.let { return ShortcutMatch(word, it) }
            if (word[0] !in OPENING) return null
            word = word.substring(1)
        }
        return null
    }

    companion object {
        const val PREF_TEXT_SHORTCUTS = "text_shortcuts"
        const val MAX_SHORTCUT_LENGTH = 30
        private const val OPENING = "([{\"'“”„‘’‚«»‹›¿¡*_~"
        // after these the word goes on, like in an address
        private const val JOINING = "@/\\_-#&=+*~^|<>%$'’"

        // the first letter may have been capitalized automatically
        private fun key(shortcut: String) = shortcut.lowercase()

        @JvmStatic
        fun read(prefs: SharedPreferences): TextShortcuts {
            val json = prefs.getString(PREF_TEXT_SHORTCUTS, null) ?: return TextShortcuts(emptyList())
            return try {
                TextShortcuts(Json.decodeFromString<List<TextShortcut>>(json))
            } catch (e: Exception) {
                Log.e("TextShortcuts", "could not read shortcuts", e)
                TextShortcuts(emptyList())
            }
        }

        /** Adds [new], or replaces [old] by it. Deletes [old] if [new] is null. */
        fun change(prefs: SharedPreferences, old: TextShortcut?, new: TextShortcut?) {
            val list = read(prefs).all.filterNot { it == old || new != null && key(it.shortcut) == key(new.shortcut) }
            prefs.edit { putString(PREF_TEXT_SHORTCUTS, Json.encodeToString(list + listOfNotNull(new))) }
        }

        fun isSame(a: String, b: String) = key(a) == key(b)

        /** Whether a shortcut is written out when [separator] follows. An empty separator is the start of another word. */
        @JvmStatic
        fun isEndedBy(separator: String) = separator.isEmpty()
            || separator[0] !in JOINING && !(separator[0] == '.' && separator.length > 1) // ".com" key

        /** Shows the text as the word that will be written. */
        @JvmStatic
        fun addToSuggestions(words: SuggestedWords, match: ShortcutMatch): SuggestedWords {
            val typed = words.typedWordInfo ?: return words
            val info = SuggestedWordInfo(match.text, "", SuggestedWordInfo.MAX_SCORE, SuggestedWordInfo.KIND_SHORTCUT,
                Dictionary.DICTIONARY_USER_SHORTCUT, SuggestedWordInfo.NOT_AN_INDEX, SuggestedWordInfo.NOT_A_CONFIDENCE)
            val others = words.suggestedWordInfoList.drop(1).filter { it.word != match.text && it.word != typed.word }
            // same order as for an autocorrection: typed word (not shown), the correction, typed word (to keep it)
            return SuggestedWords(listOf(typed, info, typed.copy()) + others, words.rawSuggestions, typed,
                words.typedWordValid, true, false, words.inputStyle, words.sequenceNumber)
        }

        @JvmStatic
        fun isShortcut(info: SuggestedWordInfo) = info.sourceDict === Dictionary.DICTIONARY_USER_SHORTCUT
    }
}
