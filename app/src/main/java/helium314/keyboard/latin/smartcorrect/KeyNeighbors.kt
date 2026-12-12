// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import helium314.keyboard.keyboard.Keyboard
import kotlin.math.hypot

/**
 * Where the keys are on the keyboard that is on screen, as a first guess at which letter a symbol was meant as:
 * letter keys right next to the symbol's key, and letter keys that have it on long press. Read from the layout in
 * use, so nothing is tied to one layout. It is only where learning starts: any letter of the keyboard can be meant,
 * and what the user keeps or undoes decides in the end (see [ContextReviser]).
 */
class KeyNeighbors(keys: List<KeyInfo>) {
    /** one key: its character, centre and size (any unit), and the characters on its long press */
    class KeyInfo(val char: Char, val centerX: Float, val centerY: Float, val width: Float, val height: Float,
                  val popup: List<Char> = emptyList())

    /** a letter and how far its key is from the symbol, in key sizes (long press counts as [POPUP_DISTANCE]) */
    class Neighbor(val letter: Char, val distance: Double)

    private val map: Map<Char, List<Neighbor>>
    /** symbols that are keys of their own on this keyboard (not only on a long press) */
    val shown: Set<Char> = keys.filter { !it.char.isLetter() && !it.char.isWhitespace() }.map { it.char }.toSet()
    /** every letter on the keyboard, lower case */
    val letters: Set<Char> = keys.filter { it.char.isLetter() }.map { it.char.lowercaseChar() }.toSet()

    init {
        val letters = keys.filter { it.char.isLetter() }
        val found = HashMap<Char, HashMap<Char, Double>>()
        fun note(symbol: Char, letter: Char, d: Double) {
            val m = found.getOrPut(symbol) { HashMap() }
            val l = letter.lowercaseChar()
            if (d < (m[l] ?: Double.MAX_VALUE)) m[l] = d
        }
        for (k in keys) {
            if (k.char.isLetter() || k.char.isWhitespace()) continue
            for (l in letters) {
                val w = maxOf((k.width + l.width) / 2f, 1f)
                val h = maxOf((k.height + l.height) / 2f, 1f)
                val d = hypot(((k.centerX - l.centerX) / w).toDouble(), ((k.centerY - l.centerY) / h).toDouble())
                if (d < MAX_DISTANCE) note(k.char, l.char, d)
            }
        }
        for (l in letters) for (p in l.popup) if (!p.isLetter() && !p.isWhitespace()) note(p, l.char, POPUP_DISTANCE)
        map = found.mapValues { (_, m) -> m.map { Neighbor(it.key, it.value) }.sortedBy { it.distance }.take(MAX_NEIGHBORS) }
    }

    /** the letters [symbol] may have been meant as, nearest first; empty if it is not near any letter on this keyboard */
    fun of(symbol: Char): List<Neighbor> = map[symbol] ?: emptyList()

    companion object {
        /** the neighbours on [keyboard] as it is shown */
        fun from(keyboard: Keyboard): KeyNeighbors = KeyNeighbors(keyboard.sortedKeys.mapNotNull { k ->
            val code = k.code
            if (code <= 0 || Character.charCount(code) != 1) return@mapNotNull null
            val popup = k.popupKeys?.mapNotNull { p -> p.mCode.takeIf { it > 0 && Character.charCount(it) == 1 }?.toChar() }
            KeyInfo(code.toChar(), k.x + k.width / 2f, k.y + k.height / 2f, k.width.toFloat(), k.height.toFloat(),
                popup ?: emptyList())
        })

        /** further away than this (in key sizes) is not a slip of the finger */
        const val MAX_DISTANCE = 1.6
        /** a long press that brought up the wrong character: about as likely as hitting the key next to it */
        const val POPUP_DISTANCE = 1.0
        private const val MAX_NEIGHBORS = 4
    }
}
