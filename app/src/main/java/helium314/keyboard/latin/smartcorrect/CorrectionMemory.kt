// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.smartcorrect

import java.io.File

/**
 * Remembers what happened to corrections: which `typed -> corrected` autocorrections the user
 * accepted, which they reverted (backspace right after the correction), and which fixes the user
 * picked by hand from the suggestion strip. This is the "learns from your corrections" part.
 */
class CorrectionMemory {
    class Stat(var accepted: Int = 0, var rejected: Int = 0, var picked: Int = 0)

    private val stats = HashMap<String, Stat>()
    @Volatile var dirty = false; private set

    private fun key(typed: String, corrected: String) = "${typed.lowercase()}\t${corrected.lowercase()}"

    @Synchronized fun clear() { stats.clear(); dirty = false }

    @Synchronized fun stat(typed: String, corrected: String): Stat? = stats[key(typed, corrected)]

    class Entry(val typed: String, val corrected: String, val accepted: Int, val rejected: Int, val picked: Int)

    /** everything remembered, most used first */
    @Synchronized fun all(): List<Entry> = stats.map { (k, s) ->
        val (t, c) = k.split('\t', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        Entry(t, c, s.accepted, s.rejected, s.picked)
    }.sortedByDescending { it.accepted + it.rejected + it.picked }

    @Synchronized fun size() = stats.size

    @Synchronized fun remove(typed: String, corrected: String) { if (stats.remove(key(typed, corrected)) != null) dirty = true }

    @Synchronized fun onAccepted(typed: String, corrected: String) { stats.getOrPut(key(typed, corrected)) { Stat() }.accepted++; dirty = true }

    /** user pressed backspace right after we corrected [typed] to [corrected] */
    @Synchronized fun onRejected(typed: String, corrected: String) {
        val s = stats.getOrPut(key(typed, corrected)) { Stat() }
        if (s.accepted > 0) s.accepted--
        s.rejected++
        dirty = true
    }

    /** user explicitly chose [corrected] for [typed] from the suggestion strip */
    @Synchronized fun onPicked(typed: String, corrected: String) {
        val s = stats.getOrPut(key(typed, corrected)) { Stat() }
        s.picked++
        // a manual choice is also evidence that an earlier rejection was about a different, worse option
        dirty = true
    }

    /** user kept the word they typed although we would have/did offer [alternative] */
    @Synchronized fun onKeptTyped(typed: String, alternative: String) = onRejected(typed, alternative)

    /** how strongly the history favours (+) or opposes (-) correcting [typed] to [corrected] */
    @Synchronized fun bias(typed: String, corrected: String): Double {
        val s = stats[key(typed, corrected)] ?: return 0.0
        return 1.2 * kotlin.math.ln(1.0 + s.picked * 2 + s.accepted) - 2.5 * s.rejected
    }

    /** true when the user has rejected this exact correction at least [n] times more often than accepting it */
    @Synchronized fun isBlocked(typed: String, corrected: String, n: Int = 1): Boolean {
        val s = stats[key(typed, corrected)] ?: return false
        return s.rejected - s.picked >= n && s.rejected > s.accepted
    }

    @Synchronized fun save(file: File) {
        if (!dirty) return
        val tmp = File(file.path + ".tmp")
        tmp.bufferedWriter().use { w -> for ((k, s) in stats) w.write("$k\t${s.accepted}\t${s.rejected}\t${s.picked}\n") }
        tmp.renameTo(file)
        dirty = false
    }

    @Synchronized fun load(file: File) {
        if (!file.exists()) return
        runCatching {
            file.forEachLine { l ->
                val t = l.split('\t')
                if (t.size == 5) stats["${t[0]}\t${t[1]}"] = Stat(t[2].toInt(), t[3].toInt(), t[4].toInt())
            }
        }
    }
}
