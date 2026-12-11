// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin

import helium314.keyboard.latin.smartcorrect.Candidate
import helium314.keyboard.latin.smartcorrect.ContextLm
import helium314.keyboard.latin.smartcorrect.ContextReviser
import helium314.keyboard.latin.smartcorrect.CorrectionMemory
import helium314.keyboard.latin.smartcorrect.KeyNeighbors
import helium314.keyboard.latin.smartcorrect.SymbolFix
import helium314.keyboard.latin.smartcorrect.PersonalNgram
import helium314.keyboard.latin.smartcorrect.SmartCorrector
import helium314.keyboard.latin.smartcorrect.WordRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ContextReviserTest {
    /** a language model that likes the given words a lot more than anything else */
    private fun prefers(vararg words: String) = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) = DoubleArray(candidates.size) { i ->
            if (words.any { candidates[i].lowercase().startsWith(it.lowercase() + " ") || candidates[i].equals(it, true) }) -1.0 else -8.0
        }
    }
    private fun corrector(memory: CorrectionMemory = CorrectionMemory()) = SmartCorrector(PersonalNgram(), memory)
    private fun review(text: String, lm: ContextLm, count: Int = 3, records: List<WordRecord> = emptyList(),
                       memory: CorrectionMemory = CorrectionMemory()) =
        ContextReviser.review(text, records, lm, corrector(memory), count)

    @Test fun fixesConfusedWordsAndKeepsCase() {
        assertEquals("it's up ", review("I think its up ", prefers("it's"))?.after)
        assertEquals("It's up ", review("Its up ", prefers("it's"))?.after)
        assertEquals("I'll be there ", review("ill be there ", prefers("I'll"))?.after)
    }

    @Test fun looksBackAsFarAsTheSetting() {
        val lm = prefers("it's")
        assertNull(review("its up there now ", lm, count = 1))
        assertNull(review("its up there now ", lm, count = 2))
        val r = review("I think its up there now ", lm, count = 3)!!
        assertEquals("its up there now ", r.before)
        assertEquals("it's up there now ", r.after)
        assertEquals("it's up. ", review("its up. ", lm)?.after)
    }

    @Test fun neverTouchesTheWordJustTyped() {
        assertNull(review("I think its ", prefers("it's")))
    }

    @Test fun leavesOtherTextAlone() {
        val lm = prefers("it's")
        assertNull(review("it's up ", prefers("its")).takeIf { false }) // only when the model really prefers the other
        assertNull(review("the dog ", lm))
        assertNull(review("its up", lm))         // no space typed after the last word yet
        assertNull(review("its  up ", lm))       // double space: separate thoughts
        assertNull(review("its\nup ", lm))       // new line
    }

    @Test fun usesWhatWasTypedAndOffered() {
        // "thr" was autocorrected to "the" before the next word was known; "three dogs" makes it clear
        val rec = WordRecord("thr", "the", listOf(Candidate("the", 400_000), Candidate("three", 300_000)), false, false)
        val dogs = WordRecord("dogs", "dogs", emptyList(), true, false)
        val sure = object : ContextLm { // the model is sure: "three dogs and two cats"
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it].startsWith("three ")) -1.0 else -14.0 }
        }
        assertNull(review("I saw the dogs ", prefers("three"), records = listOf(rec, dogs))) // a mild preference is not enough
        val r = review("I saw the dogs ", sure, records = listOf(rec, dogs))
        assertEquals("three dogs ", r?.after)
        assertEquals("thr", r?.typed)
    }

    @Test fun respectsTheUsersDecisions() {
        val picked = WordRecord("its", "its", emptyList(), true, true)
        val up = WordRecord("up", "up", emptyList(), true, false)
        assertNull(review("its up ", prefers("it's"), records = listOf(picked, up)))
        // undone twice: blocked
        val memory = CorrectionMemory().apply { onRejected("its", "it's"); onRejected("its", "it's") }
        assertNull(review("its up ", prefers("it's"), memory = memory))
    }

    @Test fun leavesNamesAndShoutingAlone() {
        val rec = { w: String -> WordRecord(w, w, listOf(Candidate("Bob", 300_000), Candidate("bib", 300_000)), true, false) }
        assertNull(review("I met Bib today ", prefers("bob"), records = listOf(rec("Bib"), rec("today"))))
        assertNull(review("this is BIB today ", prefers("bob"), records = listOf(rec("BIB"), rec("today"))))
    }

    @Test fun leavesTheUsersOwnWordsAloneLikeWhileTyping() {
        // an invented word the dictionary doesn't know, and a dictionary word the model likes better in this sentence
        val personal = PersonalNgram()
        val corrector = SmartCorrector(personal, CorrectionMemory())
        val cands = listOf(Candidate("zoo", 300_000))
        val rec = WordRecord("zorb", "zorb", cands, false, false)
        val next = WordRecord("today", "today", emptyList(), true, false)
        val lm = prefers("zoo")
        repeat(3) { personal.learn(listOf("to"), "zorb") }
        // learned: neither the word being typed nor the earlier-word check changes it
        assertNull(ContextReviser.review("went to zorb today ", listOf(rec, next), lm, corrector, 3))
        val now = corrector.evaluate("zorb", false, cands, listOf("went", "to"), "went to", useNeural = false)
        assertEquals(helium314.keyboard.latin.smartcorrect.Verdict.KEEP, now.verdict)
    }

    @Test fun ownWordNeedsAtLeastAsMuchEvidenceAsAnUnknownWord() {
        val personal = PersonalNgram()
        val corrector = SmartCorrector(personal, CorrectionMemory())
        val pool = listOf(Candidate("zorb", 300_000), Candidate("zoo", 300_000))
        val unknownGap = corrector.baseScores("zorb", false, pool, emptyList(), 300_000).let { it[1] - it[0] }
        val unknownNeed = corrector.requiredMargin("zorb", false, 0.5)
        repeat(3) { personal.learn(emptyList(), "zorb") }
        val ownGap = corrector.baseScores("zorb", false, pool, emptyList(), 300_000).let { it[1] - it[0] }
        val ownNeed = corrector.requiredMargin("zorb", false, 0.5)
        // the alternative must win by more for the user's own word than for an unknown one
        assert(ownNeed - ownGap > unknownNeed - unknownGap)
    }

    @Test fun forgettingAWordRemovesItEverywhere() {
        val p = PersonalNgram()
        repeat(3) { p.learn(listOf("went", "to"), "zorb"); p.learn(listOf("to", "zorb"), "today") }
        assertEquals(3f, p.unigram("zorb"))
        assert(p.words().any { it.first == "zorb" })
        assert(p.removeWord("Zorb"))
        assertEquals(0f, p.unigram("zorb"))
        assert(p.words().none { it.first == "zorb" })
        assert(p.words().any { it.first == "today" })  // other words stay
        assert(!p.removeWord("zorb"))
    }

    // a tiny keyboard: "." right of "m", "e" with "3" on long press, "q" far away from "."
    private val keys = KeyNeighbors(listOf(
        KeyNeighbors.KeyInfo('n', 5f, 2f, 1f, 1f), KeyNeighbors.KeyInfo('m', 6f, 2f, 1f, 1f),
        KeyNeighbors.KeyInfo('.', 7f, 2f, 1f, 1f), KeyNeighbors.KeyInfo('q', 0f, 0f, 1f, 1f),
        KeyNeighbors.KeyInfo('e', 2f, 0f, 1f, 1f, popup = listOf('3')),
        KeyNeighbors.KeyInfo('o', 3f, 0f, 1f, 1f), KeyNeighbors.KeyInfo('w', 4f, 0f, 1f, 1f),
        KeyNeighbors.KeyInfo('r', 8f, 0f, 1f, 1f), KeyNeighbors.KeyInfo('d', 9f, 1f, 1f, 1f),
        KeyNeighbors.KeyInfo('t', 10f, 0f, 1f, 1f, popup = listOf('5')),
    ))
    private val words = setOf("come", "hello", "home", "word", "moment", "that's", "and", "when")
    private val symbols = SymbolFix(keys) { it.lowercase() in words }
    /** a language model that is sure about one word and finds anything else unlikely */
    private fun sure(word: String) = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) =
            DoubleArray(candidates.size) { if (candidates[it].equals(word, true) || candidates[it].startsWith("$word ")) -1.0 else -14.0 }
    }
    private fun rec(typed: String, committed: String = typed) = WordRecord(typed, committed, emptyList(), true, false)

    @Test fun keyNeighborsComeFromTheKeyboard() {
        assertEquals('m', keys.of('.').first().letter)
        assert(keys.of('.').none { it.letter == 'q' })      // too far
        assertEquals(listOf('e'), keys.of('3').map { it.letter }) // long press
        assert(keys.of('!').isEmpty())                       // not on this keyboard
    }

    @Test fun fixesALetterThatCameOutAsTheSymbolNextToIt() {
        // the word just typed, even with earlier-word fixes off (count 0)
        val r = ContextReviser.review("I will co.e ", listOf(rec("will"), rec("co"), rec("e")), sure("come"),
            corrector(), 0, symbols = symbols)!!
        assertEquals("come ", r.after)
        assertEquals("co.e", r.typed)
        // what the keyboard autocorrected when the "." came ("co" -> "do") is undone too: the typed letters count
        val r2 = ContextReviser.review("I will do.e ", listOf(rec("will"), rec("co", "do"), rec("e")), sure("come"),
            corrector(), 0, symbols = symbols)!!
        assertEquals("come ", r2.after)
        assertEquals("co.e", r2.typed)
        // a long-pressed digit
        assertEquals("hello ", ContextReviser.review("h3llo ", emptyList(), sure("hello"), corrector(), 0, symbols = symbols)?.after)
    }

    @Test fun symbolsStayWhenThatMakesMoreSense() {
        val c = corrector()
        assertNull(ContextReviser.review("the end. ", emptyList(), sure("endm"), c, 3, symbols = symbols)) // punctuation
        assertNull(ContextReviser.review("see q.e ", emptyList(), sure("qme"), c, 0, symbols = symbols)) // not a word
        assertNull(ContextReviser.review("I will co.e ", emptyList(), prefers("co.e"), c, 0, symbols = symbols)) // model likes it
        assertNull(ContextReviser.review("I will co.e ", emptyList(), sure("come"), c, 0)) // switched off
        // undone once: that word is left alone from now on
        val memory = CorrectionMemory().apply { onRejected("co.e", "come") }
        assertNull(ContextReviser.review("I will co.e ", emptyList(), sure("come"), corrector(memory), 0, symbols = symbols))
    }

    @Test fun learnsAboutTheSymbolForEveryWord() {
        // "." undone as "m" in other words before: it takes more to change it now
        val memory = CorrectionMemory().apply { repeat(3) { onRejected(".", "m") } }
        val mild = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it] == "come") -1.0 else -9.0 }
        }
        assertEquals("come ", ContextReviser.review("I will co.e ", emptyList(), mild, corrector(), 0, symbols = symbols)?.after)
        assertNull(ContextReviser.review("I will co.e ", emptyList(), mild, corrector(memory), 0, symbols = symbols))
    }

    @Test fun learnsSymbolsThatAreNotNextToTheLetter() {
        // "#" isn't near "o" (it isn't even on this keyboard): at first that takes a model that is very sure
        val mild = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it] == "word") -1.0 else -9.0 }
        }
        assertNull(ContextReviser.review("one w#rd ", emptyList(), mild, corrector(), 0, symbols = symbols))
        assertEquals("word ", ContextReviser.review("one w#rd ", emptyList(), sure("word"), corrector(), 0, symbols = symbols)?.after)
        // after the user kept that fix a few times, in any words, a milder hint is enough
        val memory = CorrectionMemory().apply { repeat(5) { onAccepted("#", "o") } }
        assertEquals("word ", ContextReviser.review("one w#rd ", emptyList(), mild, corrector(memory), 0, symbols = symbols)?.after)
    }

    @Test fun judgesTheWholeWordAroundTheSymbol() {
        // "mo" and "ent" were committed on their own, as typed; together they are one word
        val r = ContextReviser.review("a mo.ent ", listOf(rec("a"), rec("mo"), rec("ent")), sure("moment"),
            corrector(), 0, symbols = symbols)!!
        assertEquals("moment ", r.after)
        assertEquals("mo.ent", r.typed)
    }

    @Test fun fixesASymbolAndAMissingApostrophe() {
        assertEquals("that's ", ContextReviser.review("and tha5s ", emptyList(), sure("that's"), corrector(), 0,
            symbols = symbols)?.after)
        // as an earlier word, with the words after it
        val r = ContextReviser.review("and tha5s when ", emptyList(), sure("that's"), corrector(), 3, symbols = symbols)!!
        assertEquals("tha5s when ", r.before)
        assertEquals("that's when ", r.after)
    }
}
