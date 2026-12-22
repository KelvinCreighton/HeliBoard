// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.swipe

/** Puts together what the shape of the swipe says and what the language model says. */
object SwipeRanker {
    /** how many of the best shapes the language model looks at: as many as it does in one go */
    const val LM_WORDS = 8
    /** shape cost that one nat of the language model outweighs; measured with real swipes, see smart/README.md */
    private const val LM_WEIGHT = 0.25

    /** [candidates] best first; [lm] has the language model's scores of the first ones, or is null without it */
    fun rank(candidates: List<SwipeCandidate>, lm: DoubleArray?): List<SwipeCandidate> {
        val n = minOf(lm?.size ?: 0, candidates.size)
        if (lm == null || n < 2 || (0 until n).any { !lm[it].isFinite() || lm[it] < -1e8 }) return candidates
        val order = (0 until n).sortedBy { candidates[it].score - LM_WEIGHT * lm[it] }
        return order.map { candidates[it] } + candidates.drop(n)
    }

    /** whether the next word starts a sentence, going by the text before it */
    fun isSentenceStart(before: String): Boolean {
        val t = before.trimEnd(' ')
        return t.isEmpty() || t.last() in ".!?\n"
    }
}
