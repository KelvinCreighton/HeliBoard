// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.swipe

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SwipeDecoderTest {
    private val keys = SwipeKeys(HashMap<Char, Pair<Float, Float>>().apply {
        listOf("qwertyuiop" to 0f, "asdfghjkl" to 50f, "zxcvbnm" to 150f).forEachIndexed { y, (row, x) ->
            row.forEachIndexed { i, c -> put(c, x + 50f + i * 100f to 70f + y * 140f) }
        }
    }, 100f)
    private val lexicon = SwipeLexicon.build(listOf("the" to 222, "good" to 200, "god" to 150, "hello" to 170, "help" to 180,
        "don't" to 190, "I" to 210, "café" to 120, "world" to 190, "would" to 200, "Monday" to 160, "a" to 215, "as" to 200,
        "well" to 190, "we'll" to 160, "x-ray" to 100), ('a'..'z').toList())

    private fun swipe(letters: String, noise: Int = 0, seed: Int = 1): List<String> {
        val r = Random(seed)
        val points = ArrayList<Pair<Float, Float>>()
        letters.map { keys.centers[it]!! }.let { c ->
            if (c.size == 1) points.add(c[0])
            c.zipWithNext { a, b -> for (i in 0..9) points.add(a.first + (b.first - a.first) * i / 9 to a.second + (b.second - a.second) * i / 9) }
        }
        fun n() = if (noise == 0) 0 else r.nextInt(-noise, noise + 1)
        val x = IntArray(points.size) { points[it].first.toInt() + n() }; val y = IntArray(points.size) { points[it].second.toInt() + n() }
        return SwipeDecoder().decode(x, y, IntArray(x.size) { it * 15 }, x.size, keys, lexicon).map { it.word }
    }

    @Test fun cleanSwipes() {
        for (w in listOf("the", "hello", "help", "world", "would", "as")) assertEquals(w, swipe(w).first())
    }
    @Test fun shakySwipes() {
        for (w in listOf("the", "hello", "world", "would")) for (seed in 1..5) assertEquals(w, swipe(w, 20, seed).first(), "$w $seed")
    }
    @Test fun doubleLettersAndApostrophes() {
        assertEquals(listOf("good", "god"), swipe("god").take(2)) // same path: the more common word first
        assertEquals("don't", swipe("dont").first())
        assertEquals(listOf("well", "we'll"), swipe("wel").take(2))
        assertEquals("café", swipe("cafe").first())
        assertEquals("Monday", swipe("monday").first())
    }
    @Test fun oneLetter() = assertEquals("I", swipe("i").first())
    @Test fun strangeInput() {
        val d = SwipeDecoder()
        assertTrue(d.decode(IntArray(0), IntArray(0), null, 0, keys, lexicon).isEmpty())
        d.decode(IntArray(5) { 300 }, IntArray(5) { 100 }, IntArray(5), 5, keys, lexicon) // finger did not move
        d.decode(IntArray(400) { (it * 7919) % 1000 }, IntArray(400) { (it * 104729) % 420 }, null, 400, keys, lexicon)
        d.decode(intArrayOf(1, 2), intArrayOf(1, 2), null, 2, SwipeKeys(emptyMap(), 100f), lexicon)
        assertTrue(d.decode(intArrayOf(1, 500), intArrayOf(1, 2), null, 2, keys, SwipeLexicon.build(emptyList(), ('a'..'z').toList())).isEmpty())
    }
    @Test fun lexiconSkipsWhatCanNotBeSwiped() {
        val index = ('a'..'z').withIndex().associate { (i, c) -> c to i }
        assertNull(SwipeLexicon.path("3rd", index))
        assertNull(SwipeLexicon.path("привет", index))
        assertEquals(listOf(6, 14, 3), SwipeLexicon.path("good", index)!!.map { it.toInt() })
    }
    @Test fun languageModelDecidesCloseOnes() {
        val c = listOf(SwipeCandidate("or", 200, 1f, 1f), SwipeCandidate("our", 200, 1.2f, 1.2f), SwipeCandidate("pier", 90, 9f, 9f))
        assertEquals(listOf("our", "or", "pier"), SwipeRanker.rank(c, doubleArrayOf(-9.0, -2.0, -8.0)).map { it.word })
        assertEquals(c, SwipeRanker.rank(c, null))
        assertEquals("or", SwipeRanker.rank(c, doubleArrayOf(-3.0, -3.0, -0.1)).first().word) // a bad shape stays behind
    }
    @Test fun sentenceStart() {
        assertTrue(SwipeRanker.isSentenceStart("") && SwipeRanker.isSentenceStart("Hi there. ") && !SwipeRanker.isSentenceStart("I am, "))
    }
}
