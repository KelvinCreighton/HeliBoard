// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.swipe

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Where the letter keys are: centres by lower case letter, and the usual key width (any unit, the same as the swipe). */
class SwipeKeys(val centers: Map<Char, Pair<Float, Float>>, val keyWidth: Float)

/** a word the swipe may have meant. [cost] is how badly its shape fits (0 = perfect), [score] includes how common it is */
class SwipeCandidate(val word: String, val freq: Int, val cost: Float, val score: Float)

/**
 * Finds the words whose letters fit the path of a finger.
 *
 * The path is cut into points at even distances. Every letter of a word is assigned to a point, in order, the first
 * letter to the first point and the last letter to the last. It costs something when a letter's key is away from its
 * point, and when the finger between two letters is away from the straight line between the keys, or moves in another
 * direction. The cheapest assignment is found letter by letter down the word tree, so words with the same beginning
 * share the work, and a branch is left as soon as nothing below it can still be good enough.
 */
class SwipeDecoder(private val w: Weights = Weights()) {
    /** measured with real swipes, see smart/README.md */
    class Weights(
        val key: Float = 0.39f, val start: Float = 1.6f, val end: Float = 0.625f, val line: Float = 0.195f,
        val direction: Float = 1.28f, val letter: Float = 0.1f, val slow: Float = 0.48f, val freq: Float = 0.02f,
        val farKey: Float = 5.6f, val farLine: Float = 3.75f,
    )

    /** the [count] best words for the path [xs], [ys] with [times] (ms), best first */
    fun decode(xs: IntArray, ys: IntArray, times: IntArray?, size: Int, keys: SwipeKeys, lexicon: SwipeLexicon,
               count: Int = 20): List<SwipeCandidate> {
        val path = resample(xs, ys, times, size, keys.keyWidth) ?: return emptyList()
        val run = Run(path, keys, lexicon, count)
        // most swipes are clean: look for close matches first, and further away only if there are too few
        for (limit in LIMITS) {
            run.search(limit)
            if (run.found >= count) break
        }
        return run.results()
    }

    internal class Path(val n: Int, val x: FloatArray, val y: FloatArray, val dx: FloatArray, val dy: FloatArray,
                        val step: Float, val fast: FloatArray)

    /** points at even distances (in key widths); fast = 0 where the finger was slowest, 1 where it was at least average */
    internal fun resample(xs: IntArray, ys: IntArray, times: IntArray?, size: Int, keyWidth: Float): Path? {
        if (size < 1 || keyWidth <= 0) return null
        var length = 0.0
        for (i in 1 until size) length += hypot((xs[i] - xs[i - 1]).toDouble(), (ys[i] - ys[i - 1]).toDouble())
        length /= keyWidth
        val n = (length / SPACING).toInt().coerceIn(2, MAX_POINTS - 1) + 1
        val step = length / (n - 1)
        val x = FloatArray(n); val y = FloatArray(n); val t = FloatArray(n)
        var i = 0
        var walked = 0.0 // up to point i
        for (k in 0 until n) {
            val target = step * k
            while (i < size - 1) {
                val seg = hypot((xs[i + 1] - xs[i]).toDouble(), (ys[i + 1] - ys[i]).toDouble()) / keyWidth
                if (walked + seg >= target && seg > 0) break
                if (i == size - 2) break
                walked += seg; i++
            }
            val j = min(i + 1, size - 1)
            val seg = hypot((xs[j] - xs[i]).toDouble(), (ys[j] - ys[i]).toDouble()) / keyWidth
            val f = if (seg > 0) ((target - walked) / seg).coerceIn(0.0, 1.0).toFloat() else 0f
            x[k] = (xs[i] + f * (xs[j] - xs[i])) / keyWidth
            y[k] = (ys[i] + f * (ys[j] - ys[i])) / keyWidth
            if (times != null) t[k] = times[i] + f * (times[j] - times[i])
        }
        val dx = FloatArray(n); val dy = FloatArray(n); val fast = FloatArray(n) { 1f }
        for (k in 1 until n) {
            val d = hypot(x[k] - x[k - 1], y[k] - y[k - 1])
            if (d > 1e-4f) { dx[k] = (x[k] - x[k - 1]) / d; dy[k] = (y[k] - y[k - 1]) / d }
        }
        val total = t[n - 1] - t[0]
        if (times != null && total > 0) {
            val average = total / (n - 1)
            for (k in 1 until n - 1) {
                val here = (t[k + 1] - t[k - 1]) / 2
                fast[k] = if (here <= 0) 1f else min(1f, average / here)
            }
        }
        return Path(n, x, y, dx, dy, step.toFloat(), fast)
    }

    private inner class Run(val p: Path, keys: SwipeKeys, val lex: SwipeLexicon, val count: Int) {
        val n = p.n
        val letters = lex.letters.size
        val kx = FloatArray(letters); val ky = FloatArray(letters); val there = BooleanArray(letters)
        /** cost of assigning a letter to a point */
        val keyCost = Array(letters) { FloatArray(n) }
        /** for two letters: the cost of the path between them, summed up to each point */
        val lineCost = arrayOfNulls<FloatArray>(letters * letters)
        val rows = Array(SwipeLexicon.MAX_LETTERS + 1) { FloatArray(n) }
        // the best words so far, worst last
        val bestScore = FloatArray(count); val bestCost = FloatArray(count); val bestWord = IntArray(count)
        var found = 0
        var limit = 0f

        init {
            for (l in 0 until letters) {
                val c = keys.centers[lex.letters[l]] ?: continue
                kx[l] = c.first / keys.keyWidth; ky[l] = c.second / keys.keyWidth; there[l] = true
                for (i in 0 until n) {
                    val d = sq(p.x[i] - kx[l]) + sq(p.y[i] - ky[l])
                    keyCost[l][i] = w.key * min(d, w.farKey) + w.slow * p.fast[i] + w.letter
                }
            }
        }

        fun search(limit: Float) {
            this.limit = limit; found = 0
            for (c in lex.firstChild[0] until lex.firstChild[1]) {
                val l = lex.nodeLetter[c].toInt()
                if (!there[l]) continue
                val cost = w.start * (sq(p.x[0] - kx[l]) + sq(p.y[0] - ky[l]))
                val row = rows[1]
                java.util.Arrays.fill(row, INF)
                row[0] = cost
                visit(c, l, 1, cost)
            }
        }

        private fun bound() = if (found < count) limit else min(limit, bestScore[count - 1])
        private fun rarity(freq: Int) = w.freq * (255 - freq)

        private fun visit(node: Int, l: Int, depth: Int, least: Float) {
            if (least + rarity(lex.maxFreq[node].toInt()) >= bound()) return
            val row = rows[depth]
            val firstWord = lex.firstWord[node]; val lastWord = lex.firstWord[node + 1]
            if (lastWord > firstWord) {
                // the last letter is where the finger was lifted
                val end = if (depth == 1) singleLetter(l)
                    else row[n - 1] - keyCost[l][n - 1] + w.end * (sq(p.x[n - 1] - kx[l]) + sq(p.y[n - 1] - ky[l]))
                for (i in firstWord until lastWord) add(i, end)
            }
            if (depth >= SwipeLexicon.MAX_LETTERS) return
            val next = rows[depth + 1]
            for (c in lex.firstChild[node] until lex.firstChild[node + 1]) {
                val m = lex.nodeLetter[c].toInt()
                if (!there[m]) continue
                val line = lineCost[l * letters + m] ?: line(l, m).also { lineCost[l * letters + m] = it }
                val key = keyCost[m]
                var from = INF
                var min = INF
                // the last point may be assigned with the cost of a letter in the middle or of the last one
                for (i in 0 until n) {
                    val f = row[i] - line[i]
                    if (f < from) from = f
                    val v = from + line[i] + key[i]
                    next[i] = v
                    val least = if (i == n - 1) v - key[i] else v
                    if (least < min) min = least
                }
                visit(c, m, depth + 1, min)
            }
        }

        private fun line(a: Int, b: Int): FloatArray {
            val out = FloatArray(n)
            val vx = kx[b] - kx[a]; val vy = ky[b] - ky[a]
            val len = max(hypot(vx, vy), 1e-3f)
            var sum = 0f
            for (i in 1 until n) {
                // halfway between two points
                val px = (p.x[i] + p.x[i - 1]) / 2 - kx[a]; val py = (p.y[i] + p.y[i - 1]) / 2 - ky[a]
                val t = ((px * vx + py * vy) / (len * len)).coerceIn(0f, 1f)
                val d = sq(px - t * vx) + sq(py - t * vy)
                val cos = (p.dx[i] * vx + p.dy[i] * vy) / len
                sum += p.step * (w.line * min(d, w.farLine) + w.direction * (1 - cos))
                out[i] = sum
            }
            return out
        }

        /** a word on one key ("I", "a"): the whole path has to stay there */
        private fun singleLetter(l: Int): Float {
            var worst = 0f
            for (i in 0 until n) worst = max(worst, sq(p.x[i] - kx[l]) + sq(p.y[i] - ky[l]))
            return 4 * worst
        }

        private fun add(word: Int, cost: Float) {
            val s = cost + rarity(lex.freqs[word].toInt())
            if (s >= bound()) return
            var i = if (found < count) found++ else count - 1
            while (i > 0 && bestScore[i - 1] > s) {
                bestScore[i] = bestScore[i - 1]; bestCost[i] = bestCost[i - 1]; bestWord[i] = bestWord[i - 1]; i--
            }
            bestScore[i] = s; bestCost[i] = cost; bestWord[i] = word
        }

        fun results() = (0 until found).map {
            SwipeCandidate(lex.words[bestWord[it]], lex.freqs[bestWord[it]].toInt(), bestCost[it], bestScore[it])
        }
    }

    companion object {
        private const val INF = 1e9f
        /** distance between the points, in key widths */
        private const val SPACING = 0.3
        private const val MAX_POINTS = 120
        private val LIMITS = floatArrayOf(12f, 24f, 60f)
        private fun sq(a: Float) = a * a
    }
}
