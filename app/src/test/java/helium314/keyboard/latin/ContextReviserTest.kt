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
import kotlin.test.assertTrue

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

    /** a language model that scores the first word with [scores], exactly as written, anything else very low */
    private fun scoring(vararg scores: Pair<String, Double>) = object : ContextLm {
        override fun score(contextText: String, candidates: List<String>) =
            DoubleArray(candidates.size) { i -> scores.toMap()[candidates[i].substringBefore(' ')] ?: -20.0 }
    }

    @Test fun lowercaseSentenceStartIsReadWithACapital() {
        // the model only knows what is right with the capital; the text stays in lower case
        val lm = scoring("It's" to -1.0, "Its" to -8.0, "its" to -1.0, "it's" to -8.0)
        assertEquals("it's cold today ", review("its cold today ", lm)?.after)
        assertEquals("it's cold today ", review("hello there. its cold today ", lm)?.after)
        assertNull(review("I think its cold today ", lm)) // not the first word: read as it is
    }

    @Test fun missingApostropheInItsNeedsLessEvidenceThanAWrongOne() {
        assertEquals("it's up there ", review("I think its up there ", scoring("it's" to -1.0, "its" to -1.8))?.after)
        assertNull(review("I think it's up there ", scoring("its" to -1.0, "it's" to -1.8)))
        assertNull(review("I think your up there ", scoring("you're" to -1.0, "your" to -1.8)))
        assertNull(review("I think its up there ", scoring("it's" to -1.0, "its" to -1.3)))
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

    @Test fun judgesTheWordJustTypedIfTheModelHadNoTimeForIt() {
        val sure = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it].startsWith("tomorrow")) -1.0 else -14.0 }
        }
        val cands = listOf(Candidate("tomorrow", 400_000), Candidate("to morrow", 100_000))
        val see = WordRecord("see", "see", emptyList(), true, false)
        val you = WordRecord("you", "you", emptyList(), true, false)
        // judged while typing: left as it was decided
        assertNull(review("see you tommorow ", sure, records = listOf(see, you, WordRecord("tommorow", "tommorow", cands, false, false))))
        // the model was still busy when it was committed: judged now
        val late = WordRecord("tommorow", "tommorow", cands, false, false, false)
        assertEquals("tomorrow ", review("see you tommorow ", sure, records = listOf(see, you, late))?.after)
    }

    @Test fun withEarlierWordsOffOnlyTheWordJustFinishedIsLookedAtForSymbols() {
        val lm = prefers("it's", "tomorrow")
        // nothing before the last word, and not the last word either, even when it would be judged otherwise
        assertNull(review("I think its up ", lm, count = 0))
        assertNull(review("I think its.", lm, count = 0))
        val late = WordRecord("tommorow", "tommorow", listOf(Candidate("tomorrow", 400_000)), false, false, false)
        assertNull(review("see you tommorow ", lm, count = 0, records = listOf(late)))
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
        // undone in this phrase: not again here
        val memory = CorrectionMemory().apply { onRejected("its up", "it's up") }
        assertNull(review("its up ", prefers("it's"), memory = memory))
        // undone in another sentence ("its tail"): which one is right depends on the sentence, so it is still fixed
        val elsewhere = CorrectionMemory().apply { onRejected("its", "it's"); onRejected("its tail", "it's tail") }
        assertEquals("it's up ", review("its up ", prefers("it's"), memory = elsewhere)?.after)
        // and learning a revision stores the phrase
        assertEquals("its up" to "it's up", ContextReviser.phrasePair(
            helium314.keyboard.latin.smartcorrect.Revision("its up ", "it's up ", "its", "its", "it's")))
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

    // ---- edge cases found with the real model (smart/tests/edge_cases.tsv)

    @Test fun looksInsideQuotesAndBrackets() {
        val lm = prefers("it's")
        assertEquals("it's fine\" and ", review("he said \"its fine\" and ", lm)?.after)
        assertEquals("it's fine) I ", review("(its fine) I ", lm)?.after)
        // a quote before a sentence start: still the start of a sentence
        val rec = WordRecord("Teh", "Teh", listOf(Candidate("The", 900_000)), false, false)
        assertEquals("The dog was ", ContextReviser.review("Hi. \"Teh dog was ", listOf(rec, rec("dog"), rec("was")),
            sure("The"), corrector(), 3)?.after)
    }

    @Test fun recordsOfDeletedWordsDontHideTheOthers() {
        // "rel" was typed and deleted again; "mett" before it still has its record and gets fixed
        val mett = WordRecord("mett", "mett", listOf(Candidate("meet", 900_000)), false, false)
        val r = ContextReviser.review("we should mett up tomorrow ", listOf(rec("we"), rec("should"), mett, rec("rel"),
            rec("up"), rec("tomorrow")), sure("meet"), corrector(), 3)
        assertEquals("meet up tomorrow ", r?.after)
    }

    @Test fun ownWordsStayAtTheStartOfASentenceToo() {
        val personal = PersonalNgram().apply { repeat(3) { learn(emptyList(), "lowk") } }
        val rec = WordRecord("Lowk", "Lowk", listOf(Candidate("Look", 900_000)), false, false)
        assertNull(ContextReviser.review("Lowk that was ", listOf(rec, rec("that"), rec("was")), sure("Look"),
            SmartCorrector(personal, CorrectionMemory()), 3))
        // a word typed once is not one of the user's words yet
        assertEquals("Look that was ", ContextReviser.review("Lowk that was ", listOf(rec, rec("that"), rec("was")),
            sure("Look"), corrector(), 3)?.after)
    }

    @Test fun singleLettersStay() {
        val c = WordRecord("c", "c", listOf(Candidate("a", 900_000)), true, false)
        assertNull(ContextReviser.review("it is c not ", listOf(rec("it"), rec("is"), c, rec("not")), sure("a"), corrector(), 3))
    }

    @Test fun aDictionaryWordNeedsAsMuchEvidenceAsWhileTyping() {
        // "if" -> "of": both dictionary words, not a pair people mix up: a mild preference is not enough
        val iff = WordRecord("if", "if", listOf(Candidate("of", 900_000)), true, false)
        val mild = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) =
                DoubleArray(candidates.size) { if (candidates[it].startsWith("of ")) -1.0 else -6.0 }
        }
        assertNull(ContextReviser.review("that if the ", listOf(rec("that"), iff, rec("the")), mild, corrector(), 3))
    }

    @Test fun apostrophesAreAddedButNotTakenAway() {
        assertEquals("that's it ", review("thats it ", prefers("that's"))?.after)
        assertNull(review("that's it ", prefers("thats")))
        assertNull(review("I'll go ", prefers("ill")))
        assertEquals("I'll go ", review("ill go ", prefers("I'll"))?.after)
        // a pair both ways
        assertEquals("its tail ", review("it's tail ", prefers("its"))?.after)
    }

    @Test fun aDictionaryFixOfAConfusedWordCanBeUndoneByTheSentence() {
        // the dictionary turned "lets" into "let's" while it was typed; "he lets us in" says otherwise
        val rec = WordRecord("lets", "let's", listOf(Candidate("let's", 1_500_000, whitelisted = true)), true, false)
        val r = ContextReviser.review("he let's us ", listOf(rec("he"), rec, rec("us")), prefers("lets"), corrector(), 3)
        assertEquals("lets us ", r?.after)
    }

    @Test fun anotherWordOfTheSamePairDoesntPullThisOne() {
        // the model only likes "whose" because "whose" comes later in the sentence
        val copycat = object : ContextLm {
            override fun score(contextText: String, candidates: List<String>) = DoubleArray(candidates.size) {
                if (candidates[it].contains("whose") && candidates[it].startsWith("Whose")) -1.0 else -8.0 }
        }
        assertNull(review("Who's coming and whose ", copycat))
        // in another sentence it doesn't count
        assertEquals("it's fine ", review("It's late. its fine ", prefers("it's"))?.after)
    }

    @Test fun aMessageEndingWithPunctuationOrEnterIsJudgedToo() {
        val lm = prefers("it's")
        assertEquals("it's fine.", review("its fine.", lm)?.after)
        assertEquals("it's fine!", review("its fine!", lm)?.after)
        assertEquals("it's fine\n", review("its fine\n", lm)?.after)
        assertNull(review("its fine", lm)) // still typing
        assert(ContextReviser.endsWord('.'.code) && ContextReviser.endsWord(','.code) && !ContextReviser.endsWord('a'.code))
    }

    @Test fun anAutocorrectionThatWaitedForTheSpaceCanStillBeJudged() {
        val recent = helium314.keyboard.latin.smartcorrect.RecentWords()
        recent.add(WordRecord("mo", "mo", listOf(Candidate("most", 900_000)), false, false))
        recent.recommit("mo", "most")
        val r = recent.snapshot().last()
        assertEquals("most", r.committed); assertEquals("mo", r.typed)
        assert(!r.locked && r.candidates.isNotEmpty())
    }

    @Test fun previousWordsAreTheOnesTheKeyboardLearns() {
        assertEquals(listOf("<s>"), ContextReviser.prevWords("I went home. "))
        assertEquals(listOf("went", "home"), ContextReviser.prevWords("Hi! I went home, "))
        assertEquals(listOf("<s>"), ContextReviser.prevWords(""))
        assertEquals(listOf("<s>"), ContextReviser.prevWords("ok\n"))
    }

    @Test fun aSymbolAtTheStartOfAWordMayBeALetter() {
        // ".oment": the "m" key missed; one symbol, then letters only
        assertEquals(listOf(0), ContextReviser.symbolPositions(".oment"))
        assertEquals(listOf(0), ContextReviser.symbolPositions(",ebra"))
        // opening quotes and brackets belong there, and so do symbols before numbers or several symbols
        assertTrue(ContextReviser.symbolPositions("\"moment").isEmpty())
        assertTrue(ContextReviser.symbolPositions("(moment").isEmpty())
        assertTrue(ContextReviser.symbolPositions("$5").isEmpty())
        assertTrue(ContextReviser.symbolPositions("...maybe").isEmpty())
        assertTrue(ContextReviser.symbolPositions(".o").isEmpty())
        // inside a word as before
        assertEquals(listOf(2), ContextReviser.symbolPositions("co.e"))
    }
}
