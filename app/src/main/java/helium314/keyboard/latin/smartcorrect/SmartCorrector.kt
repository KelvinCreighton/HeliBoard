// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import kotlin.math.ln
import kotlin.math.max

/** A language model that can judge how well a word fits after some text. Log-probabilities. */
interface ContextLm {
    /** log P(candidate as next word | text before it) for each candidate, or null if unavailable. */
    fun score(contextText: String, candidates: List<String>): DoubleArray?
}

/** [whitelisted]: the dictionary explicitly wants this correction (e.g. "im" -> "I'm") */
class Candidate(val word: String, val nativeScore: Int, val whitelisted: Boolean = false)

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
    /** nats of evidence required to replace a word that is a valid word / user's own word */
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
        aggressiveness: Double = 0.5,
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

        // everything except the LM
        val base = DoubleArray(top.size)
        for ((i, c) in top.withIndex()) {
            val isTyped = c === typedCand
            var t = 0.0
            val rel = ln(max(c.nativeScore, 1).toDouble() / bestNative).coerceIn(-8.0, 0.0)
            t += wp.native * if (isTyped) (if (known) 0.0 else -4.0) else rel           // decoder: spatial + frequency
            if (!isTyped) t -= wp.edit * EditModel.cost(typed, c.word)                         // plausibility of this typo
            personal.logProb(prev, c.word)?.let { t += wp.personal * it }                      // your own n-grams
            if (!isTyped) t += wp.memory * memory.bias(typed, c.word)                          // accepted / rejected before
            if (!isTyped) t += wp.nativeAbs * ln(max(c.nativeScore, 1).toDouble() / 3e5).coerceIn(-2.0, 2.0)
            if (!isTyped && !known && c.word.contains('\'') && c.word.replace("'", "").equals(typed, ignoreCase = true)) t += wp.apostrophe
            if (c.whitelisted) t += wp.whitelist                                               // dictionary-authored fix
            base[i] = t
        }

        // neural LM, only for the typed word + the most plausible alternatives
        val totals = base.copyOf()
        var pending = false
        val scorer = neural
        if (scorer != null && top.size > 1) {
            val keep = top.indices.filter { it != 0 }.sortedByDescending { base[it] }.take(wp.lmCandidates)
            val idx = listOf(0) + keep
            val s = scorer.scores(contextText, idx.map { top[it].word })
            if (s == null) pending = scorer.isPending()
            else {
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

        val personalKnown = personal.unigram(typed) >= 2f
        // an upper-case start in the middle of a sentence is probably a name: be careful with it
        val looksLikeName = typed.length > 1 && typed[0].isUpperCase() && typed.drop(1).none { it.isUpperCase() } &&
            prev.lastOrNull() != PersonalNgram.BOS && prev.isNotEmpty()
        val needed = (if (known || personalKnown) wp.marginKnown else wp.marginUnknown) + (0.5 - aggressiveness) * 2.0 +
            (if (looksLikeName) wp.marginName else 0.0)
        val blocked = best !== typedCand && memory.isBlocked(typed, best.word)
        val verdict = if (best !== typedCand && margin >= needed && !blocked && typed.length > 1) Verdict.CORRECT else Verdict.KEEP
        val dbg = order.take(6).joinToString(" ") { String.format("%s=%.2f", top[it].word, totals[it]) }
        return Result(ranked, best, verdict, margin, pending,
            String.format("needed=%.2f margin=%.2f lm=%s %s", needed, margin, if (pending) "pending" else if (scorer != null) "yes" else "no", dbg))
    }
}
