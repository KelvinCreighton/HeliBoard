// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import kotlin.math.ln
import kotlin.math.max

/** A language model that can judge how well a word fits after some text. Log-probabilities. */
interface ContextLm {
    /** log P(candidate as next word | text before it) for each candidate, or null if unavailable. */
    fun score(contextText: String, candidates: List<String>): DoubleArray?
}

/**
 * [whitelisted]: the dictionary explicitly wants this correction (e.g. "im" -> "I'm").
 * [confusable]: a word people often type instead of this one (its / it's); spelling distance hardly matters.
 */
class Candidate(val word: String, val nativeScore: Int, val whitelisted: Boolean = false, val confusable: Boolean = false)

/** Texting words that are meant as typed: never autocorrected. */
object CasualWords {
    private val words = setOf(
        "lol", "lmao", "lmfao", "rofl", "omg", "omw", "idk", "idc", "tbh", "btw", "brb", "imo", "imho", "ikr", "tho",
        "thx", "thnx", "pls", "plz", "ur", "ya", "yea", "yeah", "yep", "yup", "nah", "nope", "gonna", "wanna", "gotta",
        "kinda", "sorta", "dunno", "aight", "smh", "fr", "ngl", "rn", "ty", "np", "wyd", "hbu", "wbu", "lmk", "ttyl",
        "bc", "cuz", "coz", "ok", "okay", "kk", "hmm", "hmmm", "haha", "hahaha", "hehe", "xd", "xoxo", "jk", "fyi",
        "asap", "irl", "bff", "dm", "dms", "pm", "gf", "bf", "bday", "gn", "gm", "gg", "af", "tmr", "tmrw", "tmw",
        "nvm", "obv", "ofc", "srsly", "sry", "bout", "ain't", "y'all", "yall", "mins", "hrs", "info", "pic", "pics",
        "vid", "vids", "app", "apps", "convo", "fave", "fav", "abt", "w/", "wtf", "wth", "omfg", "istg", "icymi",
        "tldr", "iirc", "afaik", "ily", "ilysm", "bruh", "bro", "sis", "fam", "lil", "ppl", "msg", "txt", "u", "r", "k",
        "babe", "bae", "boo", "hun", "hon", "wat", "wats", "mayb", "fren", "hee", "heh", "amp", "nite", "luv", "cya",
    )
    fun contains(word: String) = word.lowercase() in words
}

class Weights(
    var native: Double = 0.4,
    var edit: Double = 1.8,
    var personal: Double = 0.45,
    var neural: Double = 0.5,
    var memory: Double = 1.0,
    var whitelist: Double = 6.0,
    /** weight of the decoder's absolute (not relative) score: how confident the decoder is in a candidate */
    var nativeAbs: Double = 0.5,
    /** bonus for restoring a missing apostrophe (dont -> don't) of an unknown word */
    var apostrophe: Double = 3.0,
    /** nats of evidence required to replace a word that is not in any dictionary */
    var marginUnknown: Double = 4.0,
    /** nats of evidence required to replace a dictionary word */
    var marginKnown: Double = 2.5,
    /** extra evidence needed to change a capitalised word in mid-sentence (probably a name) */
    var marginName: Double = 2.0,
    /** how many candidates (besides the typed word) are sent to the LM */
    var lmCandidates: Int = 5,
    /** LM score given to candidates that were not sent to the LM, relative to the worst scored one (nats) */
    var lmPrunedPenalty: Double = 1.0,
)

enum class Verdict { CORRECT, KEEP }

class Result(
    /** candidates ordered best-first by combined score (typed word included) */
    val ranked: List<Candidate>,
    val best: Candidate,
    val verdict: Verdict,
    val margin: Double,
    /** the LM scores for this input are still being computed; a refresh will follow */
    val neuralPending: Boolean = false,
    /** the language model took part. Without it the margins are too strict, so callers fall back to the decoder's decision */
    val lmUsed: Boolean = false,
    val debug: String = "",
)

/**
 * Combines the native decoder's candidates with a keyboard-aware error model, the user's own
 * n-gram history, a learned correction memory and (optionally) a neural language model.
 */
class SmartCorrector(
    val personal: PersonalNgram,
    val memory: CorrectionMemory,
    @Volatile var neural: NeuralScorer? = null,
    val weights: Weights = Weights(),
) {
    /**
     * @param typed the word as typed
     * @param typedKnown typed word exists in a dictionary (or user history)
     * @param candidates native suggestions (without the typed word), best first
     * @param prev previous words, oldest first
     * @param contextText raw text before the typed word (tail), for the neural LM
     * @param aggressiveness 0 (cautious) .. 1 (eager); shifts the required margin
     */
    fun evaluate(
        typed: String, typedKnown: Boolean, candidates: List<Candidate>, prev: List<String>, contextText: String,
        aggressiveness: Double = 0.5, useNeural: Boolean = true,
    ): Result {
        val wp = weights
        // a dictionary entry that only differs in case (e.g. typed "andrew", dictionary "Andrew") means the word is known
        val known = typedKnown || candidates.any { it.word.equals(typed, ignoreCase = true) }
        val bestNative = max(candidates.maxOfOrNull { it.nativeScore } ?: 1, 1)
        val typedCand = Candidate(typed, bestNative)
        val top = ArrayList<Candidate>()
        top.add(typedCand)
        for (c in candidates) if (!c.word.equals(typed, ignoreCase = true) && top.none { it.word == c.word }) top.add(c)
        if (top.size > 10) top.subList(10, top.size).clear()

        val base = baseScores(typed, known, top, prev, bestNative)

        // neural LM, only for the typed word + the most plausible alternatives
        val totals = base.copyOf()
        var pending = false
        var lmUsed = false
        val scorer = if (useNeural) neural else null
        if (scorer != null && top.size > 1) {
            val keep = top.indices.filter { it != 0 }.sortedByDescending { base[it] }.take(wp.lmCandidates)
            val idx = listOf(0) + keep
            val s = scorer.scores(contextText, idx.map { top[it].word })
            if (s == null) pending = scorer.isPending()
            else {
                lmUsed = true
                val mx = s.max(); val mn = s.min()
                val lmRel = DoubleArray(top.size) { mn - wp.lmPrunedPenalty - mx }
                idx.forEachIndexed { j, i -> lmRel[i] = s[j] - mx }
                for (i in top.indices) totals[i] += wp.neural * lmRel[i]
            }
        }

        val order = top.indices.sortedByDescending { totals[it] }
        val ranked = order.map { top[it] }
        val bestIdx = order[0]
        val best = top[bestIdx]
        val margin = totals[bestIdx] - totals[0] // index 0 is the typed word

        // an upper-case start in the middle of a sentence is probably a name: be careful with it
        val looksLikeName = typed.length > 1 && typed[0].isUpperCase() && typed.drop(1).none { it.isUpperCase() } &&
            prev.lastOrNull() != PersonalNgram.BOS && prev.isNotEmpty()
        val needed = requiredMargin(typed, known, aggressiveness) + (if (looksLikeName) wp.marginName else 0.0)
        val blocked = best !== typedCand && memory.isBlocked(typed, best.word)
        // texting words stay as typed, except for a fix the dictionary insists on (im -> I'm)
        val casual = CasualWords.contains(typed) && !best.whitelisted
        // a dictionary word is not swapped for one it is often confused with (too -> to) before the words after it
        // are known: the earlier-word check decides that with them (a dictionary-authored fix like ill -> I'll stays)
        val confusedPair = known && !best.whitelisted && ContextReviser.alternatives(typed).any { it.equals(best.word, true) }
        val verdict = if (best !== typedCand && margin >= needed && !blocked && !casual && !confusedPair && typed.length > 1) Verdict.CORRECT else Verdict.KEEP
        val dbg = order.take(6).joinToString(" ") { String.format("%s=%.2f", top[it].word, totals[it]) }
        return Result(ranked, best, verdict, margin, pending, lmUsed,
            String.format("needed=%.2f margin=%.2f lm=%s %s", needed, margin, if (pending) "pending" else if (scorer != null) "yes" else "no", dbg))
    }

    /** true when the decoder knows [typed]: it is a dictionary word, or a candidate that only differs in case */
    fun isKnown(typed: String, typedKnown: Boolean, candidates: List<Candidate>) =
        typedKnown || candidates.any { it.word.equals(typed, ignoreCase = true) }

    /** the user has written [typed] themselves, as typed, often enough that it counts as one of their words */
    fun isUserWord(typed: String) = personal.unigram(typed) >= USER_WORD_COUNT

    /**
     * How much better (nats) an alternative must score before a word that is still as typed gets replaced.
     * The same rule for the word being typed and for earlier words ([ContextReviser]), so both respect the same
     * dictionary and the same words learned from the user.
     * A word the dictionary doesn't know but the user keeps writing (slang, names, their own spellings) is protected
     * at least as well as a word nobody knows: the full [Weights.marginUnknown], and [baseScores] doesn't count it
     * as a likely typo. A misspelling that gets corrected is never learned, so only words the user kept end up here.
     */
    fun requiredMargin(typed: String, known: Boolean, aggressiveness: Double): Double =
        (if (known) weights.marginKnown else weights.marginUnknown) + (0.5 - aggressiveness) * 2.0

    /**
     * Everything except the language model, for [top] (the typed word first). Also used to re-judge words
     * that were already committed ([ContextReviser]), so both decide the same way.
     */
    fun baseScores(typed: String, known: Boolean, top: List<Candidate>, prev: List<String>, bestNative: Int): DoubleArray {
        val wp = weights
        // the user's own words are no more likely to be typos than dictionary words
        val own = known || isUserWord(typed)
        return DoubleArray(top.size) { i ->
            val c = top[i]
            val isTyped = i == 0
            var t = 0.0
            val rel = ln(max(c.nativeScore, 1).toDouble() / bestNative).coerceIn(-8.0, 0.0)
            t += wp.native * if (isTyped) (if (own) 0.0 else -4.0) else rel                // decoder: spatial + frequency
            if (!isTyped) {
                val edit = EditModel.cost(typed, c.word)
                t -= wp.edit * (if (c.confusable) minOf(edit, CONFUSABLE_COST) else edit)       // plausibility of this typo
            }
            personal.logProb(prev, c.word)?.let { t += wp.personal * it }                       // your own n-grams
            if (!isTyped) t += wp.memory * memory.bias(typed, c.word)                           // accepted / undone before
            if (!isTyped) t += wp.nativeAbs * ln(max(c.nativeScore, 1).toDouble() / 3e5).coerceIn(-2.0, 2.0)
            if (!isTyped && !own && c.word.contains('\'') && c.word.replace("'", "").equals(typed, ignoreCase = true)) t += wp.apostrophe
            // dictionary-authored fix; for a typed word that is a word itself ("hum" -> "him", "nut" -> "but") only a hint:
            // the sentence decides ("the low hum of the fridge")
            if (c.whitelisted) t += if (own) minOf(wp.whitelist, WHITELIST_FOR_WORD) else wp.whitelist
            t
        }
    }

    companion object {
        /** edit cost of swapping a word for one it is often confused with (its -> it's, then -> than) */
        const val CONFUSABLE_COST = 0.3
        /** what a dictionary-authored fix counts (nats) when the typed word is a word too */
        const val WHITELIST_FOR_WORD = 1.5
        /** how often a word must have been written as is before it counts as the user's own word */
        const val USER_WORD_COUNT = 2f
    }
}
