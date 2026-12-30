// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.core.graphics.PaintCompat
import androidx.core.os.ConfigurationCompat
import helium314.keyboard.keyboard.internal.KeySpecParser
import helium314.keyboard.keyboard.internal.KeyboardIconsSet
import helium314.keyboard.keyboard.internal.ScriptShift
import helium314.keyboard.keyboard.internal.keyboard_parser.LocaleKeyboardInfos
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyLabel
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.LocaleUtils.localizedDisplayName
import helium314.keyboard.latin.settings.SettingsSubtype.Companion.toSettingsSubtype
import helium314.keyboard.latin.utils.LayoutType
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.SubtypeSettings
import helium314.keyboard.latin.utils.ToolbarKey
import helium314.keyboard.latin.utils.locale
import helium314.keyboard.latin.utils.toolbarKeyStrings
import java.util.Locale

/** Parts of the page to choose a key */
enum class KeyTab(@StringRes val title: Int) {
    COMMON(R.string.designer_tab_common),
    LETTERS(R.string.designer_group_letters),
    SYMBOLS(R.string.designer_section_symbols),
    ACTIONS(R.string.designer_tab_actions),
    EMOJIS(R.string.designer_key_emoji),
    COMPUTER(R.string.designer_tab_computer),
}

/** One key that can be chosen. Without [name] it's a character, and called by its Unicode name. [meaning] is shown next to it. */
class CatalogKey(val action: KeyAction, @StringRes val name: Int? = null, val icon: String? = null, val words: String = "",
    val onlyLongPress: Boolean = false, @StringRes val meaning: Int? = null, /** for names with a placeholder */ val nameArg: String = action.label,
    /** what it shows says enough, so it needs no name next to it */ val isSmall: Boolean = false)

/**
 *  [ownTitle] is used for groups named after a language or script, Android has the translations for these.
 *  Groups with [isMore] are shown only when asked for.
 */
class CatalogGroup(@StringRes private val title: Int, val keys: List<CatalogKey>, val tab: KeyTab = KeyTab.SYMBOLS, val isMore: Boolean = false,
    private val ownTitle: ((Context) -> String)? = null) {
    fun title(context: Context) = ownTitle?.invoke(context) ?: context.getString(title)
    fun withKeys(new: List<CatalogKey>) = CatalogGroup(title, new, tab, isMore, ownTitle)
}

/**
 * Everything the keyboard designer offers. To add a function: one line in a group below, to add a character: put it in a string.
 */
object KeyCatalog {
    private fun label(label: String, @StringRes name: Int, icon: String? = null, words: String = "") =
        CatalogKey(KeyAction(label), name, icon, words)

    private fun toolbar(key: ToolbarKey, @StringRes name: Int, words: String = "") =
        toolbarKeyStrings[key]!!.let { CatalogKey(KeyAction(it), name, it, words) }

    private fun code(shown: String, code: Int, @StringRes name: Int, words: String = "") =
        CatalogKey(KeyAction(shown, code), name, null, words)

    /** a character that is shown with its meaning */
    private fun symbol(char: String, @StringRes meaning: Int, words: String) =
        CatalogKey(KeyAction.ofText(char), words = words, meaning = meaning)

    /** a character that can't be seen */
    private fun invisible(shown: String, char: Int, @StringRes name: Int, words: String = "") =
        CatalogKey(KeyAction.ofText(String(Character.toChars(char)), shown), name, null, words)

    private fun chars(vararg texts: String) = texts.flatMap { it.split(' ') }.filter { it.isNotEmpty() }.distinct()
        .map { CatalogKey(KeyAction.ofText(it)) }

    /** the lower case letters of a part of Unicode */
    private fun letters(vararg ranges: IntRange) = chars(ranges.joinToString(" ") { range ->
        range.filter { Character.isDefined(it) && Character.isLetter(it) && !Character.isUpperCase(it) && !Character.isTitleCase(it) }
            .joinToString(" ") { String(Character.toChars(it)) }
    })

    /** marks that belong to the letter before are shown with a circle */
    private fun character(char: Int): CatalogKey {
        val text = String(Character.toChars(char))
        val isMark = Character.getType(char).toByte() in listOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK)
        return CatalogKey(KeyAction.ofText(text, if (isMark) "◌$text" else null))
    }

    /** a whole script, called by its ISO 15924 [code] */
    private fun script(code: String, vararg ranges: IntRange) = CatalogGroup(0, ranges.flatMap { it }.filter {
        Character.isDefined(it) && !Character.isISOControl(it) && !Character.isWhitespace(it) && Character.getType(it) != Character.FORMAT.toInt()
    }.map(::character), KeyTab.LETTERS, isMore = true) { context ->
        val locale = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
        Locale.Builder().setScript(code).build().getDisplayScript(locale).ifEmpty { code }
    }

    val functions: List<CatalogGroup> by lazy { listOf(
        CatalogGroup(R.string.designer_group_typing, listOf(
            label(KeyLabel.SPACE, R.string.designer_key_space, words = "blank spacebar"),
            label(KeyLabel.SHIFT, R.string.designer_key_shift, KeyboardIconsSet.NAME_SHIFT_KEY, "capital upper case caps more symbols"),
            code("CAPS", KeyCode.CAPS_LOCK, R.string.designer_key_caps_lock, "capital upper case shift"),
            code("xⁿ", KeyCode.SUPERSCRIPT, R.string.designer_key_superscript, "raised high small power exponent"),
            code("xₙ", KeyCode.SUBSCRIPT, R.string.designer_key_subscript, "lowered low small index"),
            label(KeyLabel.DELETE, R.string.designer_key_delete, KeyboardIconsSet.NAME_DELETE_KEY, "erase remove backspace"),
            code("Del", KeyCode.FORWARD_DELETE, R.string.designer_key_forward_delete, "erase remove right"),
            code("⌫W", KeyCode.DELETE_WORD, R.string.designer_key_delete_word, "erase remove"),
            label(KeyLabel.ACTION, R.string.designer_key_enter, KeyboardIconsSet.NAME_ENTER_KEY, "return send search go done next new line"),
            code("⇧↵", KeyCode.SHIFT_ENTER, R.string.designer_key_shift_enter, "return new line"),
            label(KeyLabel.SYMBOL_ALPHA, R.string.designer_key_symbols, words = "?123 abc switch numbers"),
            label(KeyLabel.TAB, R.string.designer_key_tab, KeyboardIconsSet.NAME_TAB_KEY, "indent"),
            label(KeyLabel.COMMA, R.string.designer_key_comma, words = ", clipboard settings"),
            label(KeyLabel.PERIOD, R.string.designer_key_period, words = ". dot full stop"),
            label(KeyLabel.COM, R.string.designer_key_com, words = "domain website .com"),
            CatalogKey(KeyAction("⟳", KeyCode.KEY_REPEAT), R.string.designer_key_repeat, null, "hold again", onlyLongPress = true),
        ), KeyTab.ACTIONS),
        CatalogGroup(R.string.designer_group_editing, listOf(
            toolbar(ToolbarKey.COPY, R.string.designer_key_copy),
            code("Copy all", KeyCode.CLIPBOARD_COPY_ALL, R.string.designer_key_copy_all, "everything"),
            toolbar(ToolbarKey.CUT, R.string.designer_key_cut),
            toolbar(ToolbarKey.PASTE, R.string.designer_key_paste, "insert"),
            toolbar(ToolbarKey.CLIPBOARD, R.string.designer_key_clipboard, "history"),
            toolbar(ToolbarKey.CLEAR_CLIPBOARD, R.string.clear_clipboard, "history delete"),
            toolbar(ToolbarKey.SELECT_ALL, R.string.designer_key_select_all, "mark everything"),
            toolbar(ToolbarKey.SELECT_WORD, R.string.select_word, "mark"),
            toolbar(ToolbarKey.UNDO, R.string.undo, "back"),
            toolbar(ToolbarKey.REDO, R.string.redo, "again"),
        ), KeyTab.ACTIONS),
        CatalogGroup(R.string.designer_group_cursor, listOf(
            toolbar(ToolbarKey.LEFT, R.string.designer_key_left, "arrow cursor"),
            toolbar(ToolbarKey.RIGHT, R.string.designer_key_right, "arrow cursor"),
            toolbar(ToolbarKey.UP, R.string.designer_key_up, "arrow cursor"),
            toolbar(ToolbarKey.DOWN, R.string.designer_key_down, "arrow cursor"),
            toolbar(ToolbarKey.WORD_LEFT, R.string.designer_key_word_left, "jump cursor previous"),
            toolbar(ToolbarKey.WORD_RIGHT, R.string.designer_key_word_right, "jump cursor next"),
            toolbar(ToolbarKey.FULL_LEFT, R.string.designer_key_line_start, "home pos1 cursor"),
            toolbar(ToolbarKey.FULL_RIGHT, R.string.designer_key_line_end, "cursor"),
            toolbar(ToolbarKey.PAGE_UP, R.string.page_up, "scroll cursor pgup"),
            toolbar(ToolbarKey.PAGE_DOWN, R.string.page_down, "scroll cursor pgdn"),
            toolbar(ToolbarKey.PAGE_START, R.string.designer_key_text_start, "top beginning cursor"),
            toolbar(ToolbarKey.PAGE_END, R.string.designer_key_text_end, "bottom cursor"),
            toolbar(ToolbarKey.DPAD, R.string.designer_key_dpad, "arrows cursor"),
        ), KeyTab.ACTIONS),
        CatalogGroup(R.string.designer_group_computer, listOf(
            label(KeyLabel.ESCAPE, R.string.designer_key_esc, words = "escape cancel"),
            label(KeyLabel.CTRL, R.string.designer_key_ctrl, words = "control strg"),
            label(KeyLabel.ALT, R.string.designer_key_alt, words = "option"),
            label(KeyLabel.META, R.string.designer_key_meta, words = "windows command super cmd"),
            label(KeyLabel.FN, R.string.designer_key_fn, words = "function"),
            code("L Ctrl", KeyCode.CTRL_LEFT, R.string.designer_key_ctrl_left, "control strg"),
            code("R Ctrl", KeyCode.CTRL_RIGHT, R.string.designer_key_ctrl_right, "control strg"),
            code("L Alt", KeyCode.ALT_LEFT, R.string.designer_key_alt_left, "option"),
            code("AltGr", KeyCode.ALT_RIGHT, R.string.designer_key_alt_right, "option alt gr"),
            code("L Meta", KeyCode.META_LEFT, R.string.designer_key_meta_left, "windows command super"),
            code("R Meta", KeyCode.META_RIGHT, R.string.designer_key_meta_right, "windows command super"),
            code("CTRL🔒", KeyCode.CTRL_LOCK, R.string.designer_key_ctrl_lock, "control strg hold"),
            code("ALT🔒", KeyCode.ALT_LOCK, R.string.designer_key_alt_lock, "option hold"),
            code("META🔒", KeyCode.META_LOCK, R.string.designer_key_meta_lock, "windows command hold"),
            code("FN🔒", KeyCode.FN_LOCK, R.string.designer_key_fn_lock, "function hold"),
            code("Ins", KeyCode.INSERT, R.string.designer_key_insert),
            code("Back", KeyCode.BACK, R.string.designer_key_back, "android return"),
            code("Sleep", KeyCode.SLEEP, R.string.designer_key_sleep, "power off screen"),
        ) + (1..12).map { CatalogKey(KeyAction("F$it", KeyCode.F1 - (it - 1)), R.string.designer_key_f, words = "function f$it", isSmall = true) }, KeyTab.COMPUTER),
        CatalogGroup(R.string.designer_group_keyboard, listOf(
            toolbar(ToolbarKey.EMOJI, R.string.designer_key_emoji, "smiley"),
            label(KeyLabel.EMOJI_SEARCH, R.string.designer_key_emoji_search, KeyboardIconsSet.NAME_SEARCH_KEY, "smiley find"),
            label(KeyLabel.LANGUAGE_SWITCH, R.string.designer_key_language, KeyboardIconsSet.NAME_LANGUAGE_SWITCH_KEY, "globe next"),
            code("⌨", KeyCode.SYSTEM_INPUT_METHOD_PICKER, R.string.designer_key_keyboard_picker, "switch other input method"),
            code("⌨↓", KeyCode.IME_HIDE_UI, R.string.designer_key_hide, "close"),
            toolbar(ToolbarKey.VOICE, R.string.voice, "microphone speech dictate"),
            toolbar(ToolbarKey.SETTINGS, R.string.designer_key_settings, "options"),
            toolbar(ToolbarKey.CHARACTER_SEARCH, R.string.designer_key_character_search, "find symbol special unicode any"),
            toolbar(ToolbarKey.PROFILE, R.string.designer_key_profile, "work personal"),
            toolbar(ToolbarKey.NUMPAD, R.string.designer_key_numpad, "numbers digits calculator"),
            label(KeyLabel.SYMBOL, R.string.designer_key_only_symbols, words = "?123 page"),
            label(KeyLabel.ALPHA, R.string.designer_key_only_letters, words = "abc page"),
            toolbar(ToolbarKey.ONE_HANDED, R.string.one_handed, "small thumb"),
            code("⇄", KeyCode.SWITCH_ONE_HANDED_MODE, R.string.designer_key_one_handed_side, "left right"),
            toolbar(ToolbarKey.FLOATING, R.string.designer_key_floating, "move window"),
            toolbar(ToolbarKey.SPLIT, R.string.split, "two halves"),
            toolbar(ToolbarKey.INCOGNITO, R.string.incognito, "private learning"),
            toolbar(ToolbarKey.AUTOCORRECT, R.string.designer_key_autocorrect, "on off toggle"),
            label(KeyLabel.TIMESTAMP, R.string.designer_key_timestamp, words = "date time clock now"),
            code("Next", KeyCode.ACTION_NEXT, R.string.designer_key_next_field, "form input"),
            code("Prev", KeyCode.ACTION_PREVIOUS, R.string.designer_key_previous_field, "form input"),
            code("App 1", KeyCode.SEND_INTENT_ONE, R.string.designer_key_intent, "intent automation tasker broadcast"),
            code("App 2", KeyCode.SEND_INTENT_TWO, R.string.designer_key_intent, "intent automation tasker broadcast"),
            code("App 3", KeyCode.SEND_INTENT_THREE, R.string.designer_key_intent, "intent automation tasker broadcast"),
        ), KeyTab.ACTIONS),
        CatalogGroup(R.string.designer_group_media, listOf(
            code("⏯", KeyCode.MEDIA_PLAY_PAUSE, R.string.designer_key_play_pause, "music video"),
            code("▶", KeyCode.MEDIA_PLAY, R.string.designer_key_play, "music video"),
            code("⏸", KeyCode.MEDIA_PAUSE, R.string.designer_key_pause, "music video stop"),
            code("⏮", KeyCode.MEDIA_PREVIOUS, R.string.designer_key_previous, "music song"),
            code("⏭", KeyCode.MEDIA_NEXT, R.string.designer_key_next, "music song skip"),
            code("Vol+", KeyCode.VOL_UP, R.string.designer_key_volume_up, "sound louder"),
            code("Vol−", KeyCode.VOL_DOWN, R.string.designer_key_volume_down, "sound quieter"),
            code("🔇", KeyCode.MUTE, R.string.designer_key_mute, "sound volume silent"),
        ), KeyTab.ACTIONS),
        CatalogGroup(R.string.designer_group_spaces, listOf(
            invisible("NBSP", 0xA0, R.string.designer_key_nbsp, "no-break nonbreaking"),
            invisible("NNBSP", 0x202F, R.string.designer_key_nnbsp, "no-break nonbreaking"),
            invisible("Thin", 0x2009, R.string.designer_key_thin_space),
            invisible("Hair", 0x200A, R.string.designer_key_hair_space),
            invisible("En", 0x2002, R.string.designer_key_en_space),
            invisible("Em", 0x2003, R.string.designer_key_em_space),
            invisible("Fig", 0x2007, R.string.designer_key_figure_space, "number digit"),
            invisible("ZWSP", 0x200B, R.string.designer_key_zwsp, "invisible"),
            label(KeyLabel.ZWNJ, R.string.designer_key_zwnj, KeyboardIconsSet.NAME_ZWNJ_KEY, "invisible half space"),
            invisible("ZWJ", 0x200D, R.string.designer_key_zwj, "invisible"),
            invisible("WJ", 0x2060, R.string.designer_key_wj, "invisible"),
            invisible("SHY", 0xAD, R.string.designer_key_shy, "invisible hyphen"),
            invisible("CJK", 0x3000, R.string.designer_key_cjk_space, "chinese japanese full width"),
            invisible("LRM", 0x200E, R.string.designer_key_lrm, "invisible direction"),
            invisible("RLM", 0x200F, R.string.designer_key_rlm, "invisible direction"),
        )),
    ) }

    val characters: List<CatalogGroup> by lazy { listOf(
        CatalogGroup(R.string.designer_group_letters, chars("a b c d e f g h i j k l m n o p q r s t u v w x y z"), KeyTab.LETTERS),
        CatalogGroup(R.string.designer_group_numbers, chars(
            "1 2 3 4 5 6 7 8 9 0 ½ ⅓ ⅔ ¼ ¾ ⅕ ⅖ ⅗ ⅘ ⅙ ⅚ ⅐ ⅛ ⅜ ⅝ ⅞ ⅑ ⅒ ⁰ ¹ ² ³ ⁴ ⁵ ⁶ ⁷ ⁸ ⁹ ⁺ ⁻ ⁼ ⁽ ⁾ ⁿ ₀ ₁ ₂ ₃ ₄ ₅ ₆ ₇ ₈ ₉ ₊ ₋ ₌ ₍ ₎",
            "Ⅰ Ⅱ Ⅲ Ⅳ Ⅴ Ⅵ Ⅶ Ⅷ Ⅸ Ⅹ Ⅺ Ⅻ Ⅼ Ⅽ Ⅾ Ⅿ ① ② ③ ④ ⑤ ⑥ ⑦ ⑧ ⑨ ⑩")),
        CatalogGroup(R.string.designer_group_punctuation, chars(
            ". , ? ! : ; ' \" - _ / \\ | @ # & * ~ ` ^ … · • ¿ ¡ ‽ ‐ ‑ – — ― † ‡ § ¶ © ® ™ ° º ª № ¦ ‖ ′ ″ ‴ ※ ⁂ ˆ ˜ ¨ ´ ¸ ¯ ˘ ˙ ˚ ˇ ،  ؛ ؟ ۔ । ॥ ་ ։ 、 。 ・")),
        CatalogGroup(R.string.designer_group_brackets, chars(
            "( ) [ ] { } < > ‘ ’ “ ” ‚ „ ‛ ‟ ‹ › « » ⟨ ⟩ ⟪ ⟫ ⌈ ⌉ ⌊ ⌋ ⟦ ⟧ 「 」 『 』 【 】 〈 〉 《 》 〔 〕 〖 〗 ﴾ ﴿")),
        CatalogGroup(R.string.designer_group_math, chars(
            "+ - × ÷ = % ± ∓ ≠ ≈ ≡ ≤ ≥ ≪ ≫ ‰ ‱ √ ∛ ∜ ∞ π ∑ ∏ ∫ ∬ ∮ ∂ ∆ ∇ µ Ω ∝ ∅ ∈ ∉ ∋ ∩ ∪ ⊂ ⊃ ⊆ ⊇ ⊄ ∧ ∨ ¬ ⊕ ⊗ ⊥ ∥ ∠ ∟ ∴ ∵ ∀ ∃ ∄ ℕ ℤ ℚ ℝ ℂ ℵ ℓ ℏ ≅ ≃ ∼ ≉ ≢ ≺ ≻ ⋅ ∘ ∙ ∗ − ∕ ⁄ ∣ ∤ ⊢ ⊨ ⊤ ⌀")),
        CatalogGroup(R.string.designer_group_logic, listOf(
            symbol("⋅", R.string.designer_logic_and_dot, "conjunction logic middle dot"),
            symbol("∧", R.string.designer_logic_and, "conjunction logic wedge"),
            symbol("&", R.string.designer_logic_ampersand, "conjunction logic"),
            symbol("∨", R.string.designer_logic_or, "disjunction logic vee inclusive"),
            symbol("⊻", R.string.designer_logic_xor, "exclusive or xor logic disjunction"),
            symbol("⊕", R.string.designer_logic_xor_circle, "xor either logic direct sum"),
            symbol("¬", R.string.designer_logic_not, "negation logic"),
            symbol("∼", R.string.designer_logic_not_tilde, "negation logic similar"),
            symbol("⊃", R.string.designer_logic_implies_horseshoe, "implies implication conditional logic superset"),
            symbol("→", R.string.designer_logic_implies, "implies implication conditional logic"),
            symbol("⇒", R.string.designer_logic_implies_double, "if then implication conditional logic"),
            symbol("⊂", R.string.designer_logic_implied_by_horseshoe, "implied converse logic"),
            symbol("←", R.string.designer_logic_implied_by, "implied converse logic"),
            symbol("⇐", R.string.designer_logic_implied_by_double, "if converse logic"),
            symbol("≡", R.string.designer_logic_iff, "iff equivalence equivalent biconditional identical logic"),
            symbol("↔", R.string.designer_logic_iff_arrow, "iff equivalence equivalent biconditional logic"),
            symbol("⇔", R.string.designer_logic_iff_double, "iff equivalence equivalent biconditional logic"),
            symbol("≢", R.string.designer_logic_not_equivalent, "iff biconditional xor logic"),
            symbol("↮", R.string.designer_logic_not_iff, "iff xor biconditional logic"),
            symbol("↛", R.string.designer_logic_not_implies, "if then logic"),
            symbol("∴", R.string.designer_logic_therefore, "conclusion so hence logic"),
            symbol("∵", R.string.designer_logic_because, "since reason logic"),
            symbol("∀", R.string.designer_logic_for_all, "every universal quantifier logic"),
            symbol("∃", R.string.designer_logic_exists, "some existential quantifier logic"),
            symbol("∃!", R.string.designer_logic_exists_one, "unique existential quantifier logic"),
            symbol("∄", R.string.designer_logic_not_exists, "none existential quantifier logic"),
            symbol("⊤", R.string.designer_logic_true, "tautology top verum logic"),
            symbol("⊥", R.string.designer_logic_false, "contradiction bottom falsum perpendicular logic"),
            symbol("⊢", R.string.designer_logic_proves, "turnstile derivable syntactic entails assertion logic"),
            symbol("⊬", R.string.designer_logic_not_proves, "turnstile logic"),
            symbol("⊨", R.string.designer_logic_entails, "double turnstile semantic satisfies valid logic"),
            symbol("⊭", R.string.designer_logic_not_entails, "double turnstile semantic logic"),
            symbol("⊩", R.string.designer_logic_forces, "forcing turnstile logic"),
            symbol("⊣", R.string.designer_logic_left_turnstile, "left tack logic"),
            symbol("⊼", R.string.designer_logic_nand, "sheffer logic"),
            symbol("↑", R.string.designer_logic_nand_arrow, "sheffer stroke logic"),
            symbol("∣", R.string.designer_logic_nand_stroke, "nand logic such that"),
            symbol("⊽", R.string.designer_logic_nor, "logic"),
            symbol("↓", R.string.designer_logic_nor_arrow, "peirce quine dagger logic"),
            symbol("⊙", R.string.designer_logic_xnor, "equivalence circled dot logic"),
            symbol("□", R.string.designer_logic_necessarily, "modal logic box square"),
            symbol("◇", R.string.designer_logic_possibly, "modal logic diamond"),
            symbol("⥽", R.string.designer_logic_strict_implies, "modal logic fishhook"),
            symbol("≔", R.string.designer_logic_defined, "definition assign colon equals logic"),
            symbol("≝", R.string.designer_logic_defined_def, "definition logic"),
            symbol("≜", R.string.designer_logic_defined_triangle, "definition delta equal logic"),
            symbol("∈", R.string.designer_logic_element, "member in set belongs logic"),
            symbol("∉", R.string.designer_logic_not_element, "member in set logic"),
            symbol("∋", R.string.designer_logic_contains, "member set such that logic"),
            symbol("⊆", R.string.designer_logic_subset, "set contained logic"),
            symbol("⊊", R.string.designer_logic_proper_subset, "set contained logic"),
            symbol("⊇", R.string.designer_logic_superset, "set contains logic"),
            symbol("∩", R.string.designer_logic_intersection, "set and logic"),
            symbol("∪", R.string.designer_logic_union, "set or logic"),
            symbol("∖", R.string.designer_logic_set_minus, "set minus logic"),
            symbol("∁", R.string.designer_logic_complement, "set not logic"),
            symbol("∅", R.string.designer_logic_empty_set, "null nothing logic"),
            symbol("℘", R.string.designer_logic_power_set, "weierstrass subsets logic"),
            symbol("≠", R.string.designer_logic_not_equal, "different identity logic"),
            symbol("℩", R.string.designer_logic_iota, "definite description russell logic"),
            symbol("λ", R.string.designer_logic_lambda, "function abstraction logic"),
            symbol("∎", R.string.designer_logic_qed, "qed tombstone halmos logic"),
            symbol("⌜", R.string.designer_logic_quine_left, "corner quasi quotation logic"),
            symbol("⌝", R.string.designer_logic_quine_right, "corner quasi quotation logic"),
            symbol("⊸", R.string.designer_logic_linear_implies, "lollipop multimap logic"),
            symbol("⅋", R.string.designer_logic_par, "linear logic turned ampersand"),
        ) + chars("⋀ ⋁ ⨁ ⋂ ⋃ ⟹ ⟸ ⟺ ⟶ ⟵ ⟷ ⇏ ⇍ ⇎ ⇸ ⊅ ⊄ ⊈ ⊉ ⊋ ∌ ⊦ ⊧ ⊪ ⊫ ⊮ ⊯ ⫤ ⟂ ⊗ ⊖ ⊓ ⊔ ⊏ ⊐ ⊑ ⊒ ≺ ≻ ≼ ≽ ⋄ ◊ ◻ ⟡ ∘ ∙ • ∗ ⋆ ≈ ≅ ≃ ≐ ≟ ∷ ∶ ⟨ ⟩ ⟦ ⟧ ⌞ ⌟ ⊲ ⊳ ⊴ ⊵ ϵ ε ι φ ψ χ Γ Δ Σ Φ Ψ Ω ℕ ℤ ℚ ℝ ℂ 𝔹 𝔽 𝒫 ℵ ′ ″ ‾ ⏉ ⏊")),
        CatalogGroup(R.string.designer_group_scripts, chars(ScriptShift.allCharacters.joinToString(" "))),
        CatalogGroup(R.string.designer_group_currency, listOf(
            label(KeyLabel.CURRENCY, R.string.designer_key_currency, words = "money dollar euro")
        ) + chars("$ € £ ¥ ¢ ₹ ₽ ₩ ₿ ₺ ₴ ₦ ₫ ₪ ฿ ₱ ₡ ₲ ₵ ₸ ₼ ₾ ₭ ₮ ₨ ₣ ₤ ₧ ₠ ₢ ₥ ₯ ₰ ₳ ₶ ₷ ₻ ৳ ؋ ﷼ ƒ ¤")),
        CatalogGroup(R.string.designer_group_arrows, chars(
            "← → ↑ ↓ ↔ ↕ ↖ ↗ ↘ ↙ ⇐ ⇒ ⇑ ⇓ ⇔ ⇕ ↩ ↪ ↰ ↱ ↲ ↳ ↵ ↶ ↷ ↺ ↻ ⇄ ⇅ ⇆ ⇋ ⇌ ⇤ ⇥ ⇧ ⇪ ↦ ↤ ↠ ↞ ↯ ⟵ ⟶ ⟷ ⟸ ⟹ ⟺ ➔ ➜ ➤ ➡ ⬅ ⬆ ⬇ ▲ ▼ ◀ ▶ △ ▽ ◁ ▷ ⏎ ⌫ ⌦ ⌘ ⌥ ⌃ ⎋")),
        CatalogGroup(R.string.designer_group_shapes, chars(
            "★ ☆ ✦ ✧ ✩ ✪ ✯ ✶ ✻ ❖ ✓ ✔ ✗ ✘ ☐ ☑ ☒ ♥ ♡ ❤ ❥ ♦ ♢ ♣ ♧ ♠ ♤ ♪ ♫ ♩ ♬ ♭ ♮ ♯ ● ○ ◉ ◎ ◌ ◆ ◇ ◈ ■ □ ▪ ▫ ▢ ▣ ◐ ◑ ◒ ◓",
            "☀ ☁ ☂ ☃ ☄ ☎ ☏ ✆ ✉ ✂ ✎ ✏ ✒ ☞ ☜ ☝ ☟ ☺ ☹ ☻ ☮ ☯ ☠ ☢ ☣ ⚠ ⚡ ⚙ ⚓ ⚔ ⚖ ♀ ♂ ⚥ ♲ ♻ ⚐ ⚑ ⌂ ⌚ ⌛ ⏰ ∎ ♔ ♕ ♖ ♗ ♘ ♙ ♚ ♛ ♜ ♝ ♞ ♟ ⚀ ⚁ ⚂ ⚃ ⚄ ⚅ ✝ ☪ ✡ ☸ ॐ",
            "─ │ ┌ ┐ └ ┘ ├ ┤ ┬ ┴ ┼ ═ ║ ╔ ╗ ╚ ╝ ╠ ╣ ╦ ╩ ╬ ░ ▒ ▓ █ ▀ ▄ ▌ ▐")),
        CatalogGroup(R.string.designer_group_accents, letters(0xDF..0xFF, 0x100..0x17F, 0x180..0x24F, 0x1E00..0x1EFF), KeyTab.LETTERS),
        CatalogGroup(R.string.designer_group_greek, letters(0x3AC..0x3CE) + chars("Γ Δ Θ Λ Ξ Π Σ Φ Ψ Ω"), KeyTab.LETTERS, isMore = true),
        CatalogGroup(R.string.designer_group_cyrillic, letters(0x430..0x45F, 0x490..0x4FF), KeyTab.LETTERS, isMore = true),
        CatalogGroup(R.string.designer_group_phonetic, letters(0x250..0x2AF) + chars("ˈ ˌ ː ˑ ʰ ʲ ʷ ˠ ˤ"), KeyTab.LETTERS, isMore = true),
        script("Armn", 0x531..0x556, 0x55A..0x58A),
        script("Geor", 0x10D0..0x10FA),
        script("Hebr", 0x5B0..0x5C7, 0x5D0..0x5EA, 0x5F0..0x5F4),
        script("Arab", 0x60C..0x61F, 0x620..0x66D, 0x670..0x6D5, 0x6EE..0x6FF, 0x750..0x77F),
        script("Syrc", 0x700..0x74F),
        script("Thaa", 0x780..0x7B1),
        script("Nkoo", 0x7C0..0x7FA),
        script("Deva", 0x900..0x97F),
        script("Beng", 0x980..0x9FE),
        script("Guru", 0xA00..0xA76),
        script("Gujr", 0xA80..0xAFF),
        script("Orya", 0xB00..0xB77),
        script("Taml", 0xB80..0xBFA),
        script("Telu", 0xC00..0xC7F),
        script("Knda", 0xC80..0xCF3),
        script("Mlym", 0xD00..0xD7F),
        script("Sinh", 0xD80..0xDF4),
        script("Thai", 0xE01..0xE5B),
        script("Laoo", 0xE80..0xEDF),
        script("Tibt", 0xF00..0xFDA),
        script("Mymr", 0x1000..0x109F),
        script("Khmr", 0x1780..0x17F9),
        script("Ethi", 0x1200..0x137C),
        script("Mong", 0x1800..0x18AA),
        script("Hira", 0x3041..0x309F),
        script("Kana", 0x30A1..0x30FF),
        script("Bopo", 0x3105..0x312F),
        script("Hang", 0x3131..0x318E),
        script("Cher", 0x13A0..0x13F5),
        script("Cans", 0x1401..0x167F),
        script("Olck", 0x1C50..0x1C7F),
        script("Tfng", 0x2D30..0x2D7F),
        script("Copt", 0x2C80..0x2CFF),
        script("Runr", 0x16A0..0x16F8),
    ) }

    /** whether the font of the phone has it, can't be known in tests */
    internal var hasGlyph: (String) -> Boolean = { PaintCompat.hasGlyph(paint, it) }
    private val paint by lazy { Paint() }

    private var visible: List<CatalogGroup>? = null

    /** everything the font of the phone can show, including emojis. Slow the first time */
    @Synchronized
    fun all(context: Context): List<CatalogGroup> {
        fun visible(groups: List<CatalogGroup>) = groups.map { it.withKeys(it.keys.filter(::canShow)) }.filter { it.keys.isNotEmpty() }
        val same = visible ?: visible(characters + emojis(context)).also { visible = it }
        // languages can be added at any time
        return functions + visible(languages(context)) + same
    }

    /** keys that open other sections. Main and symbols are not in here, they have keys in the group for keyboard functions */
    fun sections(context: Context): CatalogGroup = CatalogGroup(R.string.designer_group_sections,
        Sections.current().filter { it.id >= Sections.MORE_SYMBOLS }.map { sectionKey(it.id, sectionName(context, it)) }, KeyTab.ACTIONS)

    /** The groups of a tab, the most useful first. What languages need is not shown again if it's one of the symbols. */
    fun forTab(catalog: List<CatalogGroup>, tab: KeyTab): List<CatalogGroup> {
        val groups = catalog.filter { it.tab == tab }
        if (tab != KeyTab.LETTERS) return groups.sortedBy { it in functions } // special spaces are not the first symbols
        val symbols = characters.filter { it.tab == KeyTab.SYMBOLS }.flatMap { it.keys }.mapTo(HashSet()) { it.action }
        val (latin, others) = groups.partition { group -> group.keys.any { it.action.label == "a" } }
        return latin + others.map { group -> group.withKeys(group.keys.filter { it.action !in symbols }) }.filter { it.keys.isNotEmpty() }
    }

    /** what is often added to a keyboard */
    val common: CatalogGroup by lazy { CatalogGroup(R.string.designer_group_often, listOf(
        ToolbarKey.LEFT, ToolbarKey.RIGHT, ToolbarKey.UP, ToolbarKey.DOWN, ToolbarKey.EMOJI, ToolbarKey.CLIPBOARD, ToolbarKey.COPY, ToolbarKey.PASTE,
        ToolbarKey.UNDO, ToolbarKey.VOICE,
    ).map { find(toolbarKeyStrings[it]!!)!! } + listOf(KeyLabel.LANGUAGE_SWITCH, KeyLabel.TAB).map { find(it)!! }, KeyTab.COMMON) }

    /** the keys picked last, without those in [common] */
    fun recent(prefs: SharedPreferences): CatalogGroup = CatalogGroup(R.string.designer_group_recent, RecentKeys.get(prefs)
        .filter { action -> common.keys.none { it.action == action } && Sections.idOf(action.label) == null }
        .map { find(it) ?: CatalogKey(it) }.take(8), KeyTab.COMMON)

    private fun sectionKey(id: Int, name: String) =
        CatalogKey(KeyAction(Sections.label(id)), R.string.designer_key_section, words = "page switch layout", nameArg = name)

    fun sectionName(context: Context, section: Section): String = section.name ?: context.getString(when (section.id) {
        Sections.MAIN -> R.string.designer_section_main
        Sections.SYMBOLS -> R.string.designer_section_symbols
        else -> R.string.designer_section_more_symbols
    })

    fun pageName(context: Context, page: DesignPage, sections: List<Section>): String =
        if (page.isOther) context.getString(otherPages[page.type]!!.first) else sectionName(context, sections.first { it.id == page.section })

    /** when one of [DesignPage.others] is shown */
    fun pageDescription(context: Context, page: DesignPage): String = context.getString(otherPages[page.type]!!.second)

    private val otherPages = mapOf(
        LayoutType.NUMPAD to (R.string.designer_page_numpad to R.string.designer_page_numpad_about),
        LayoutType.NUMPAD_LANDSCAPE to (R.string.designer_page_numpad_landscape to R.string.designer_page_numpad_landscape_about),
        LayoutType.NUMBER to (R.string.designer_page_number to R.string.designer_page_number_about),
        LayoutType.PHONE to (R.string.designer_page_phone to R.string.designer_page_phone_about),
        LayoutType.PHONE_SYMBOLS to (R.string.designer_page_phone_symbols to R.string.designer_page_phone_symbols_about),
        LayoutType.DPAD to (R.string.designer_page_dpad to R.string.designer_page_dpad_about),
        LayoutType.EMOJI_BOTTOM to (R.string.designer_page_emoji to R.string.designer_page_emoji_about),
        LayoutType.CLIPBOARD_BOTTOM to (R.string.designer_page_clipboard to R.string.designer_page_clipboard_about),
    )

    /** ∃! are two characters, and there is no glyph for both together */
    private fun canShow(key: CatalogKey): Boolean {
        val text = key.action.text
        if (key.name != null || text == null) return true
        return hasGlyph(text) || key.meaning != null && text.all { hasGlyph(it.toString()) }
    }

    /** What the languages the user has added need besides a to z: their letters, accents, signs and digits. One group each */
    internal fun languages(context: Context): List<CatalogGroup> =
        SubtypeSettings.getEnabledSubtypes(true).groupBy { it.locale() }.map { (locale, subtypes) ->
            val actions = LinkedHashSet<KeyAction>()
            // not from designed layouts, they can have anything on them and letters may be missing
            (subtypes.filterNot { DesignStore.isDesigned(context, it, DesignPage.LETTERS) } + SubtypeSettings.getResourceSubtypesForLocale(locale)).distinctBy { it.toSettingsSubtype() }.forEach { subtype ->
                val rows = runCatching { DesignStore.load(context, subtype, DesignPage.LETTERS) }
                    .onFailure { Log.w("KeyCatalog", "can't read the layout for $locale", it) }.getOrNull().orEmpty()
                val keys = rows.flatten()
                keys.forEach { key -> key.action?.let { actions.add(it) }; key.shifted?.let { actions.add(it) } }
                keys.forEach { key -> (key.popups + key.shiftedPopups.orEmpty()).forEach { actions.add(KeyAction(it)) } }
            }
            LocaleKeyboardInfos.getOrCreate(context, locale).getAllKeys().filterNot { it.length > 1 && it.startsWith("!") }.forEach { actions.add(KeyAction(it)) }
            val texts = actions.mapNotNull { it.text }.filter { text -> text.any { it.code > 0x7F } }.distinct()
            CatalogGroup(0, texts.map { if (it.codePointCount(0, it.length) == 1) character(it.codePointAt(0)) else CatalogKey(KeyAction.ofText(it)) }, KeyTab.LETTERS) {
                locale.localizedDisplayName(it.resources)
            }
        }

    private fun emojis(context: Context) = listOf(
        "SMILEYS_AND_EMOTION" to R.string.spoken_description_emoji_category_eight_smiley,
        "PEOPLE_AND_BODY" to R.string.spoken_description_emoji_category_eight_smiley_people,
        "ANIMALS_AND_NATURE" to R.string.spoken_description_emoji_category_eight_animals_nature,
        "FOOD_AND_DRINK" to R.string.spoken_description_emoji_category_eight_food_drink,
        "TRAVEL_AND_PLACES" to R.string.spoken_description_emoji_category_eight_travel_places,
        "ACTIVITIES" to R.string.spoken_description_emoji_category_eight_activity,
        "OBJECTS" to R.string.spoken_description_emoji_category_objects,
        "SYMBOLS" to R.string.spoken_description_emoji_category_symbols,
        "FLAGS" to R.string.spoken_description_emoji_category_flags,
        "EMOTICONS" to R.string.spoken_description_emoji_category_emoticons,
    ).map { (file, title) ->
        CatalogGroup(title, context.assets.open("emoji/$file.txt").bufferedReader().useLines { lines ->
            // more in a line are the skin tones
            lines.map { it.substringBefore(' ').trim() }.filter { it.isNotEmpty() }.distinct().map { CatalogKey(KeyAction.ofText(it)) }.toList()
        }, KeyTab.EMOJIS)
    }

    private val functionsByAction by lazy { functions.flatMap { it.keys }.plus(characters.flatMap { g -> g.keys.filter { it.name != null } }).associateBy { it.action } }
    private val functionsByCode by lazy { functions.flatMap { it.keys }.filter { it.action.code < 0 }.associateBy { it.action.code } }

    /** the entry for a key of a layout, null if it's a text or something not in here */
    fun find(action: KeyAction): CatalogKey? = functionsByAction[action] ?: functionsByCode[action.code]
        ?: runCatching { functionsByCode[KeySpecParser.getCode(action.label)] }.getOrNull()

    fun find(spec: String): CatalogKey? = find(KeyAction(spec))

    fun name(context: Context, action: KeyAction): String {
        Sections.current().firstOrNull { it.id == Sections.idOf(action.label) }
            ?.let { return context.getString(R.string.designer_key_section, sectionName(context, it)) }
        val key = find(action)
        if (key?.name != null) return context.getString(key.name, key.nameArg)
        return action.text ?: shownText(action, true)
    }

    /** the Unicode name of a character, like "euro sign" */
    fun characterName(text: String): String? {
        if (text.isEmpty()) return null
        val first = text.codePointAt(0)
        val length = text.codePointCount(0, text.length)
        // emojis can have more than one, the first is enough to find them
        if (length > 1 && first < 0x2000) return null
        return runCatching { Character.getName(first) }.getOrNull()?.lowercase(Locale.ROOT)
    }

    /** what is written on the key, if there is no icon */
    fun shownText(action: KeyAction, isLetters: Boolean): String = when (action.label) {
        KeyLabel.SPACE -> "␣"
        KeyLabel.SYMBOL_ALPHA -> if (isLetters) Sections.first()?.let { shownText(it.id) } ?: "?123" else "ABC"
        KeyLabel.SYMBOL -> "?123"
        KeyLabel.ALPHA -> "ABC"
        KeyLabel.COMMA -> ","
        KeyLabel.PERIOD -> "."
        KeyLabel.COM -> ".com"
        KeyLabel.TIMESTAMP -> "⌚"
        KeyLabel.CURRENCY -> "$"
        KeyLabel.CURRENCY1, KeyLabel.CURRENCY2, KeyLabel.CURRENCY3, KeyLabel.CURRENCY4, KeyLabel.CURRENCY5 -> "¤" + action.label.last()
        KeyLabel.CTRL, KeyLabel.ALT, KeyLabel.FN, KeyLabel.META, KeyLabel.ESCAPE -> action.label.uppercase(Locale.US)
        else -> Sections.idOf(action.label)?.let { shownText(it) } ?: runCatching { KeySpecParser.getLabel(action.label) }.getOrNull() ?: action.label
    }

    private fun shownText(section: Int) = if (section == Sections.MORE_SYMBOLS) "=\\<" else Sections.shownText(section)

    fun iconName(action: KeyAction): String? =
        runCatching { KeySpecParser.getIconName(action.label) }.getOrNull() ?: find(action)?.takeIf { it.action.label == action.label }?.icon

    // ---------------------------------------- search -------------------------------------------

    private val otherCharacters by lazy {
        listOf(0xA1..0x2FF, 0x370..0x58F, 0xE3F..0xE3F, 0x1E00..0x2BFF, 0x2E00..0x2E7F, 0x3000..0x30FF, 0x1F100..0x1F1E5, 0x1F800..0x1F8FF).flatMap { range ->
            range.mapNotNull { char ->
                if (!Character.isDefined(char) || Character.isISOControl(char) || Character.isWhitespace(char)) null
                else Character.getName(char)?.lowercase(Locale.ROOT)?.let { char to it }
            }
        }
    }

    /** everything that writes text, without what every keyboard has. For the character search */
    fun characterGroups(context: Context): List<CatalogGroup> = all(context).let { it.drop(functions.size) + functions }.map { group ->
        group.withKeys(group.keys.filter { key -> key.action.text.let { it != null && !(it.length == 1 && it[0] < '\u0080' && it[0].isLetterOrDigit()) } })
    }.filter { it.keys.isNotEmpty() }

    /** like [search], but without functions, and the simplest names come first: "arrow" is → before any special arrow */
    fun searchCharacters(context: Context, term: String): List<CatalogKey> {
        val found = search(context, term).filter { it.action.text != null }
        val text = term.trim()
        if (text.startsWith("u+", true)) return found
        val words = text.lowercase(Locale.getDefault()).split(' ').filter { it.isNotEmpty() }
        return found.sortedBy { key ->
            val name = characterName(key.action.text!!).orEmpty().split(' ', '-')
            when {
                key.action.text == text -> 0
                words.all { word -> name.any { it.startsWith(word) } } -> name.size
                key.name != null || key.meaning != null -> 3 // found by what it means
                else -> 100
            }
        }
    }

    /** the entry for a character, with what is known about it */
    fun ofText(text: String): CatalogKey = functionsByText[text]
        ?: if (text.codePointCount(0, text.length) == 1) character(text.codePointAt(0)) else CatalogKey(KeyAction.ofText(text))
    // spaces have names, and show those as they can't be seen
    private val functionsByText by lazy { functions.flatMap { it.keys }.filter { it.action.text != null }.associateBy { it.action.text } }

    /** what it's called */
    fun describe(context: Context, key: CatalogKey): String {
        val text = key.action.text.orEmpty()
        val ownName = key.name ?: key.meaning?.takeIf { text.codePointCount(0, text.length) > 1 }
        if (ownName != null) return context.getString(ownName, key.nameArg)
        return characterName(text)?.replace("latin ", "")?.replace("small letter ", "") ?: text
    }

    /** only what has a name, which is fast. To be shown until [search] is done */
    fun searchFunctions(context: Context, term: String): List<CatalogKey> = search(context, term, functions, withOthers = false)

    /** by name, character or "U+20AC". Slow the first time. [withOthers] also finds characters that are not in the [catalog] */
    fun search(context: Context, term: String, catalog: List<CatalogGroup> = all(context), withOthers: Boolean = true): List<CatalogKey> {
        val text = term.trim()
        if (text.isEmpty()) return emptyList()
        val words = text.lowercase(Locale.getDefault()).split(' ').filter { it.isNotEmpty() }
        val known = sections(context).keys + catalog.flatMap { it.keys }
        val result = ArrayList<CatalogKey>()
        "(?:u\\+|0x|\\\\u)([0-9a-f]{2,6})".toRegex().matchEntire(words.first())?.let { match ->
            val char = match.groupValues[1].toInt(16)
            if (Character.isValidCodePoint(char) && !Character.isISOControl(char) && char !in 0xD800..0xDFFF)
                result.add(CatalogKey(KeyAction.ofText(String(Character.toChars(char)), if (Character.isLetterOrDigit(char) || char > 0x2100) null else words.first())))
        }
        fun rank(key: CatalogKey): Int {
            if (key.action.text == text) return 0
            val ownName = key.name ?: key.meaning
            val name = (if (ownName != null) context.getString(ownName, key.nameArg) else characterName(key.action.text.orEmpty()).orEmpty())
                .lowercase(Locale.getDefault())
            return when {
                name == words.joinToString(" ") -> 1
                ownName != null && words.all { word -> name.split(' ', '-', '“', '”').any { it.startsWith(word) } } -> 2
                ownName != null && words.all { word -> "$name ${key.words}".split(' ', '-').any { it.startsWith(word) } } -> 3
                words.all { word -> name.split(' ', '-').any { it.startsWith(word) } } -> 4
                withOthers && text.length > 2 && words.all { name.contains(it) } -> 5
                else -> -1
            }
        }
        known.map { it to rank(it) }.filter { it.second >= 0 }.sortedBy { it.second }.mapTo(result) { it.first }
        if (withOthers && text.length > 2) {
            otherCharacters.filter { (_, name) -> words.all { word -> name.contains(word) } }.take(300)
                .map { String(Character.toChars(it.first)) }.filter { hasGlyph(it) }
                .mapTo(result) { CatalogKey(KeyAction.ofText(it)) }
        }
        return result.distinctBy { it.action }.take(400)
    }
}
