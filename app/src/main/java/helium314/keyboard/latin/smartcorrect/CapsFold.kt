package helium314.keyboard.latin.smartcorrect

/**
 * Text typed in capitals ("I THINK ITS GOING") is rare in what the language model learned from, so it reads it
 * badly and is unsure of every fix. It is given the words in lower case instead, the same for every candidate, so
 * the comparison stays fair.
 */
object CapsFold {
    private val word = Regex("[\\p{L}'’]+")

    /** a word of two letters or more, all capitals */
    fun isCaps(w: String): Boolean = w.count { it.isLetter() } > 1 && w.none { it.isLowerCase() }

    /** [text] with words in capitals in lower case, and a capital where a sentence starts, as it would be written */
    fun fold(text: String, sentenceStart: Boolean = true): String {
        if (text.none { it.isUpperCase() }) return text
        var start = sentenceStart
        var at = 0
        val sb = StringBuilder()
        for (m in word.findAll(text)) {
            val between = text.substring(at, m.range.first)
            sb.append(between)
            if (between.any { it in ".!?\n" }) start = true
            val w = m.value
            sb.append(if (!isCaps(w)) w else w.lowercase().let { l ->
                if (start || l == "i" || l.startsWith("i'") || l.startsWith("i’")) l.replaceFirstChar { it.uppercaseChar() } else l
            })
            start = false
            at = m.range.last + 1
        }
        return sb.append(text.substring(at)).toString()
    }

    /** the language model's score of [candidates] after [context], with capitals folded */
    fun score(lm: ContextLm, context: String, candidates: List<String>): DoubleArray? {
        if (context.none { it.isUpperCase() } && candidates.none { c -> c.any { it.isUpperCase() } })
            return lm.score(context, candidates)
        val ctx = fold(context)
        val atStart = ctx.isBlank() || ctx.trimEnd().last() in ".!?\n"
        return lm.score(ctx, candidates.map { c ->
            // what comes after the candidate goes on from the candidate, not from a new sentence
            val i = word.find(c)?.range?.last?.plus(1) ?: c.length
            fold(c.substring(0, i), atStart) + fold(c.substring(i), false)
        })
    }
}
