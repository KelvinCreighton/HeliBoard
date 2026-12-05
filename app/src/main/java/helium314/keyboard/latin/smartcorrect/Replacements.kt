// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import java.io.File

/** Replacements the user defined, e.g. "tjo" -> "tho". They apply even if neither side is a dictionary word. */
class Replacements {
    private val map = LinkedHashMap<String, String>()
    private var file: File? = null
    private var source: String? = null
    private var sourceSince = 0L

    @Synchronized fun load(f: File) {
        file = f
        if (!f.exists()) return
        runCatching { f.forEachLine { l -> l.split('\t').takeIf { it.size == 2 }?.let { map[it[0]] = it[1] } } }
    }

    @Synchronized fun all(): List<Pair<String, String>> = map.map { it.key to it.value }

    @Synchronized fun add(from: String, to: String) {
        if (from.isBlank() || to.isBlank() || from.equals(to, true)) return
        map[from.lowercase()] = to
        save()
    }

    @Synchronized fun remove(from: String) { map.remove(from.lowercase()); save() }

    /** the replacement for [typed], following a capital first letter */
    @Synchronized fun get(typed: String): String? {
        val to = map[typed.lowercase()] ?: return null
        val result = if (typed.firstOrNull()?.isUpperCase() == true) to.replaceFirstChar(Char::uppercaseChar) else to
        return result.takeIf { it != typed }
    }

    /** the user asked to replace [from]; the next word they tap completes the pair */
    @Synchronized fun begin(from: String, now: Long = System.currentTimeMillis()) { source = from; sourceSince = now }

    /** a replacement was started and is waiting for the word that should replace [source] */
    @Synchronized fun isPending(now: Long = System.currentTimeMillis()): Boolean = source != null && now - sourceSince <= 120_000

    @Synchronized fun cancel() { source = null }

    /** returns the new pair if [picked] (the next word the user commits) completes a pending request (which expires after two minutes) */
    @Synchronized fun complete(picked: String, now: Long = System.currentTimeMillis()): Pair<String, String>? {
        val from = source ?: return null
        source = null // one word only: the next one completes it or ends it
        if (now - sourceSince > 120_000 || from.equals(picked, true) || picked.isBlank()) return null
        val to = picked.lowercase().takeIf { picked.drop(1).none(Char::isUpperCase) } ?: picked
        add(from, to)
        return from to to
    }

    private fun save() {
        val f = file ?: return
        runCatching { f.writeText(map.entries.joinToString("") { "${it.key}\t${it.value}\n" }) }
    }
}
