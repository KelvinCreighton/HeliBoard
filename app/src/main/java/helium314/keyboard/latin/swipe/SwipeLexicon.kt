// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.swipe

import java.text.Normalizer

/**
 * The words that can be swiped, as a letter tree (trie) over the letters the finger passes. Double letters are one
 * point ("good" -> g o d), characters that are not a key are left out ("don't" -> d o n t) or stand on the key of
 * their base letter ("é" -> e), so one place in the tree can hold several words.
 *
 * The tree is packed into arrays: a full dictionary has some 150000 words, too many for objects on a phone.
 */
class SwipeLexicon private constructor(
    /** the letter keys the tree was built for; a node's letter is an index into this */
    val letters: CharArray,
    internal val nodeLetter: ByteArray,
    /** the children of node n are the nodes firstChild[n] until firstChild[n + 1] */
    internal val firstChild: IntArray,
    /** the highest word frequency at or below a node */
    internal val maxFreq: ShortArray,
    /** the words at node n are firstWord[n] until firstWord[n + 1] */
    internal val firstWord: IntArray,
    internal val words: Array<String>,
    internal val freqs: ShortArray,
) {
    val size get() = words.size

    companion object {
        const val MAX_LETTERS = 32

        /** the keys passed when swiping [word], as indices into the keys, or null if it can't be swiped */
        fun path(word: String, index: Map<Char, Int>): ByteArray? {
            val out = ByteArray(word.length * 2)
            var n = 0
            fun add(i: Int) { if ((n == 0 || out[n - 1].toInt() != i) && n < out.size) out[n++] = i.toByte() }
            for (ch in word) {
                val c = ch.lowercaseChar()
                val i = index[c]
                if (i != null) { add(i); continue }
                if (c == '\'' || c == '’' || c == '-') continue
                if (!c.isLetter()) return null
                val base = if (c == 'ß') "ss" else if (c == 'ı') "i" else Normalizer.normalize(c.toString(), Normalizer.Form.NFD)
                var found = false
                for (b in base) index[b]?.let { add(it); found = true }
                if (!found) return null
            }
            return if (n == 0 || n > MAX_LETTERS) null else out.copyOf(n)
        }

        /** [words] with their frequency (0-255, logarithmic like in the dictionaries); [letters] are the letter keys */
        fun build(words: Iterable<Pair<String, Int>>, letters: Collection<Char>): SwipeLexicon {
            val keys = letters.map { it.lowercaseChar() }.distinct().sorted().toCharArray()
            val index = keys.withIndex().associate { (i, c) -> c to i }
            class Entry(val path: ByteArray, val word: String, val freq: Int)
            val best = HashMap<String, Entry>()
            for ((w, f) in words) {
                val old = best[w]
                if (old != null) { if (old.freq < f) best[w] = Entry(old.path, w, f); continue }
                best[w] = Entry(path(w, index) ?: continue, w, f)
            }
            val sorted = best.values.sortedWith { a, b ->
                val n = minOf(a.path.size, b.path.size)
                for (i in 0 until n) if (a.path[i] != b.path[i]) return@sortedWith a.path[i] - b.path[i]
                if (a.path.size != b.path.size) a.path.size - b.path.size else b.freq - a.freq
            }
            // breadth first, so that the children of a node are next to each other
            val total = 1 + sorted.indices.sumOf { i ->
                val p = sorted[i].path
                val q = if (i == 0) ByteArray(0) else sorted[i - 1].path
                var same = 0
                while (same < p.size && same < q.size && p[same] == q[same]) same++
                p.size - same
            }
            val letter = ByteArray(total)
            val child = IntArray(total + 1)
            val max = ShortArray(total)
            val wordAt = IntArray(total + 1)
            val outWords = ArrayList<String>(sorted.size)
            val outFreqs = ShortArray(sorted.size)
            val from = IntArray(total); val to = IntArray(total); val depth = ByteArray(total)
            to[0] = sorted.size
            var count = 1
            for (n in 0 until total) {
                var i = from[n]
                val d = depth[n].toInt()
                wordAt[n] = outWords.size
                while (i < to[n] && sorted[i].path.size == d) {
                    outFreqs[outWords.size] = sorted[i].freq.toShort(); outWords.add(sorted[i].word); i++
                }
                max[n] = (from[n] until to[n]).maxOfOrNull { sorted[it].freq }?.toShort() ?: 0
                child[n] = count
                while (i < to[n]) {
                    val l = sorted[i].path[d]
                    val start = i
                    while (i < to[n] && sorted[i].path[d] == l) i++
                    letter[count] = l; from[count] = start; to[count] = i; depth[count] = (d + 1).toByte()
                    count++
                }
            }
            child[total] = count
            wordAt[total] = outWords.size
            return SwipeLexicon(keys, letter, child, max, wordAt, outWords.toTypedArray(), outFreqs)
        }
    }
}
