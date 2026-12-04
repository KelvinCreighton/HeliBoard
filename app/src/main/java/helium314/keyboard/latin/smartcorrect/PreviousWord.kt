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
        listOf("to", "too"), listOf("ill", "I'll"), listOf("well", "we'll"), listOf("cant", "can't"),
        listOf("wont", "won't"), listOf("whose", "who's"), listOf("loose", "lose"), listOf("of", "have"),
        listOf("id", "I'd"),
    )
    /** words separated by single spaces (no punctuation in between), ending the text */
    private val tail = Regex("((?:[\\p{L}']+ )*[\\p{L}']+)([.,!?]?) $")

    /** nats by which the model must prefer the other word */
    const val MARGIN = 0.0
    const val MAX_WORDS = 5

    /** previous-word swaps are remembered apart from ordinary autocorrections */
    fun key(word: String) = "prev:$word"

    /**
     * [text] is what is before the cursor, ending with the last word and a space. Each of the [count] words before
     * the last one is judged together with everything typed after it; the most convincing swap wins.
     */
    fun check(text: String, lm: ContextLm, memory: CorrectionMemory? = null, count: Int = 1, margin: Double = MARGIN): Fix? {
        val m = tail.find(text) ?: return null
        val words = m.groupValues[1].split(' ')
        var offset = m.range.first
        val starts = words.map { w -> offset.also { offset += w.length + 1 } }
        var best: Fix? = null
        var bestExcess = 0.0
        for (i in words.lastIndex - 1 downTo maxOf(0, words.lastIndex - count.coerceIn(1, MAX_WORDS))) {
            val word = words[i]
            val group = groups.firstOrNull { g -> g.any { it.equals(word, ignoreCase = true) } } ?: continue
            val options = listOf(word) + group.filter { !it.equals(word, ignoreCase = true) }
                .map { if (word[0].isUpperCase()) it.replaceFirstChar(Char::uppercaseChar) else it }
            val rest = words.subList(i + 1, words.size).joinToString(" ") + m.groupValues[2]
            val scores = lm.score(SmartCorrect.tidyContext(text.substring(0, starts[i])), options.map { "$it $rest" }) ?: continue
            for (j in 1 until options.size) {
                // what happened to this swap before moves the bar: a little down if kept, a lot up if undone
                val learned = memory?.bias(key(word), options[j])?.let { if (it < 0) it * 2 else it }?.coerceIn(-12.0, 1.0) ?: 0.0
                val excess = scores[j] - scores[0] - (margin - learned)
                if (excess > bestExcess) {
                    bestExcess = excess
                    best = Fix(text.substring(starts[i]), options[j] + text.substring(starts[i] + word.length))
                }
            }
        }
        return best
    }
}
