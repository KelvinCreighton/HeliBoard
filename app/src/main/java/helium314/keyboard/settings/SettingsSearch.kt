// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings

/** Finds settings by what people type. Every typed word has to be found somewhere. */
object SettingsSearch {
    class Texts(val title: String, val description: String?, val words: String, val location: String)

    /** how well [query] fits, smaller is better; null if it does not */
    fun rank(query: String, texts: Texts): Int? {
        val terms = split(query)
        if (terms.isEmpty()) return null
        val title = split(texts.title)
        // "auto correct", "auto-correct" and "autocorrect" are the same
        val joinedQuery = terms.joinToString("")
        val joinedTitle = title.joinToString("")
        if (joinedTitle == joinedQuery) return 0
        if (joinedTitle.startsWith(joinedQuery)) return 1
        if (joinedQuery.length >= 4 && joinedTitle.contains(joinedQuery)) return 2
        val words = split(texts.words)
        val description = split(texts.description.orEmpty())
        val location = split(texts.location)
        return terms.maxOf { term ->
            when {
                title.any { it.startsWith(term) } -> 2
                words.any { it.startsWith(term) } -> 3
                term.length >= 3 && joinedTitle.contains(term) -> 4
                description.any { it.startsWith(term) } -> 5
                location.any { it.startsWith(term) } -> 6
                else -> return null
            }
        }
    }

    private fun split(text: String) = text.lowercase().replace(Regex("[-'’]"), "").split(Regex("[^\\p{L}\\p{M}\\p{N}]+")).filter { it.isNotEmpty() }
}
