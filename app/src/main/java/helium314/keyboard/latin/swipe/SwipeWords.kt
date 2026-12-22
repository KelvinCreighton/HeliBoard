// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.swipe

import helium314.keyboard.keyboard.Key
import helium314.keyboard.keyboard.Keyboard
import helium314.keyboard.latin.common.InputPointers
import helium314.keyboard.latin.dictionary.Dictionary
import helium314.keyboard.latin.smartcorrect.SmartCorrect
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.utils.Log
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Swipe typing for the dictionaries of one language. The word tree is made from the dictionary in use the first time
 * the keyboard is shown, in the background (a second or so), so any dictionary works and nothing extra is stored.
 */
class SwipeWords {
    private class Built(val dict: Dictionary, val letters: Set<Char>, val offensive: Boolean, val lexicon: Future<SwipeLexicon?>)
    private var built: Built? = null
    private var ownWords: SwipeLexicon? = null
    private var ownLetters: Set<Char> = emptySet()
    @Volatile private var ownTime = 0L
    private val decoder = SwipeDecoder()

    /** makes sure the words are there, or on their way, for this dictionary and keyboard; returns at once */
    @Synchronized private fun main(dict: Dictionary, letters: Set<Char>, offensive: Boolean): Future<SwipeLexicon?> {
        built?.let { if (it.dict === dict && it.letters == letters && it.offensive == offensive) return it.lexicon }
        built?.lexicon?.cancel(false)
        val future = worker.submit<SwipeLexicon?> {
            val t = System.currentTimeMillis()
            runCatching {
                val words = ArrayList<Pair<String, Int>>(1 shl 17)
                // offensive words have frequency 0: left out, or rare words if they are allowed
                dict.forEachWord { w, f -> if (f > 0) words.add(w to f) else if (offensive) words.add(w to RARE) }
                SwipeLexicon.build(words, letters)
            }.onSuccess { Log.i(TAG, "${it.size} words ready for swiping in ${System.currentTimeMillis() - t} ms") }
                .onFailure { Log.w(TAG, "no words for swiping", it) }.getOrNull()
        }
        built = Built(dict, letters, offensive, future)
        return future
    }

    /** the user's own words: personal dictionary, contacts, app names (if switched on) and learned words */
    private fun own(dicts: List<Dictionary>, letters: Set<Char>) {
        val now = System.currentTimeMillis()
        if (letters == ownLetters && now - ownTime < OWN_WORDS_MS) return
        ownTime = now
        worker.execute {
            runCatching {
                val words = ArrayList<Pair<String, Int>>()
                dicts.forEach { d -> d.forEachWord { w, f -> if (f > 0) words.add(w to OWN) } }
                if (SmartCorrect.enabled) SmartCorrect.personal.words().forEach { (w, count) ->
                    if (count >= SmartCorrector.USER_WORD_COUNT) words.add(w to OWN)
                }
                ownWords = SwipeLexicon.build(words, letters)
                ownLetters = letters
            }.onFailure { Log.w(TAG, "no own words for swiping", it) }
        }
    }

    fun prepare(dict: Dictionary, own: List<Dictionary>, keyboard: Keyboard, offensive: Boolean) {
        val keys = keysOf(keyboard) ?: return
        main(dict, keys.centers.keys, offensive)
        own(own, keys.centers.keys)
    }

    /** the words the swipe may mean, best first. Waits up to [waitMs] if the words are still being read. */
    fun decode(pointers: InputPointers, dict: Dictionary, own: List<Dictionary>, keyboard: Keyboard, offensive: Boolean,
               waitMs: Long): List<SwipeCandidate> {
        val keys = keysOf(keyboard) ?: return emptyList()
        val letters = keys.centers.keys
        own(own, letters)
        val lexicon = runCatching { main(dict, letters, offensive).get(waitMs, TimeUnit.MILLISECONDS) }.getOrNull() ?: return emptyList()
        val size = pointers.pointerSize
        val found = decoder.decode(pointers.xCoordinates, pointers.yCoordinates, pointers.times, size, keys, lexicon, COUNT)
        val mine = ownWords?.takeIf { ownLetters == letters && it.size > 0 } ?: return found
        val more = decoder.decode(pointers.xCoordinates, pointers.yCoordinates, pointers.times, size, keys, mine, COUNT)
        // learned words are kept in lower case: the dictionary knows how to write them ("Monday")
        val known = found.mapTo(HashSet()) { it.word.lowercase() }
        return (found + more.filter { it.word.lowercase() !in known }).sortedBy { it.score }.take(COUNT)
    }

    companion object {
        private const val TAG = "SwipeWords"
        private const val COUNT = 16
        /** frequency (of 255) given to the user's own words: like a fairly common word */
        private const val OWN = 130
        private const val RARE = 30
        private const val OWN_WORDS_MS = 60_000L
        private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "swipe-words").apply { isDaemon = true; priority = 3 } }

        /** the letter keys of the keyboard on screen; null if it has too few letters to swipe on */
        fun keysOf(keyboard: Keyboard): SwipeKeys? {
            val centers = HashMap<Char, Pair<Float, Float>>()
            val letterKeys = ArrayList<Key>()
            for (k in keyboard.sortedKeys) {
                if (k.code <= 0 || Character.charCount(k.code) != 1 || !Character.isLetter(k.code)) continue
                letterKeys.add(k)
                centers.putIfAbsent(k.code.toChar().lowercaseChar(), k.x + k.width / 2f to k.y + k.height / 2f)
            }
            if (centers.size < 10) return null
            // the distance between neighbours, which includes the gap between keys
            val distances = letterKeys.groupBy { it.y }.values.flatMap { row ->
                row.map { it.x + it.width / 2f }.sorted().zipWithNext { a, b -> abs(b - a) }
            }.filter { it > 0 }.sorted()
            val width = distances.getOrNull(distances.size / 2) ?: letterKeys[0].width.toFloat()
            return if (width > 0) SwipeKeys(centers, width) else null
        }
    }
}
