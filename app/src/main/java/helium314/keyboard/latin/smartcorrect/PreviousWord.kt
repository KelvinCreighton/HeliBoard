// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

/** Re-judges the word before the last one, now that the word after it is known ("its up" -> "it's up"). */
object PreviousWord {
    /** replace [length] characters before the cursor ([before]) with [after] */
    class Fix(val before: String, val after: String) {
        val from get() = before.substringBefore(' ')
        val to get() = after.substringBefore(' ')
    }

    private val groups = listOf(
        listOf("its", "it's"), listOf("your", "you're"), listOf("were", "we're"),
        listOf("their", "there", "they're"), listOf("lets", "let's"), listOf("then", "than"),
    )
    private val tail = Regex("(?<![\\p{L}'])([\\p{L}']+) ([\\p{L}']+) $")

    /** nats by which the model must prefer the other word */
    const val MARGIN = 1.5

    /** previous-word swaps are remembered apart from ordinary autocorrections */
    fun key(word: String) = "prev:$word"

    /** [text] is what is before the cursor, ending with the last word and a space */
    fun check(text: String, lm: ContextLm, memory: CorrectionMemory? = null, margin: Double = MARGIN): Fix? {
        val m = tail.find(text) ?: return null
        val (prev, last) = m.destructured
        val words = groups.firstOrNull { prev.lowercase() in it } ?: return null
        val options = listOf(prev.lowercase()) + words.filter { it != prev.lowercase() }
        val cased = options.map { if (prev[0].isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
        val context = SmartCorrect.tidyContext(text.substring(0, m.range.first))
        val scores = lm.score(context, cased.map { "$it $last" }) ?: return null
        val best = scores.indices.maxByOrNull { scores[it] } ?: return null
        if (best == 0) return null
        // what happened to this swap before moves the bar: a little down if kept, a lot up if undone
        val learned = memory?.bias(key(cased[0]), cased[best])?.let { if (it < 0) it * 2 else it }?.coerceIn(-12.0, 1.0) ?: 0.0
        if (scores[best] - scores[0] < margin - learned) return null
        return Fix("$prev $last ", "${cased[best]} $last ")
    }
}
