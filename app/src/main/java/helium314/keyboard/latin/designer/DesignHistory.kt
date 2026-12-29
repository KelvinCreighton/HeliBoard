// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.Context
import helium314.keyboard.latin.utils.DeviceProtectedUtils
import helium314.keyboard.latin.utils.Log
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** What a page or toolbar was like before it was changed at [time]. [key] tells which one, [text] is the design. */
@Serializable
data class DesignVersion(val key: String, val time: Long, val text: String)

/**
 * Earlier designs of the user, to go back to. Changes are saved right away, so not every one is a version:
 * there is a new one when something is changed after a break ([isAfterBreak]), or replaced as a whole.
 * Belongs to the profile, and is in backups.
 */
object DesignHistory {
    const val FILE_NAME = "design_history.json"
    const val MAX_VERSIONS = 10
    private const val BREAK_MS = 30 * 60 * 1000L

    private fun file(context: Context) = File(DeviceProtectedUtils.getFilesDir(context), FILE_NAME)

    /** [lastChange] is 0 if there was none. A time in the future is one from before the clock was changed. */
    fun isAfterBreak(lastChange: Long, now: Long = System.currentTimeMillis()) = now - lastChange !in 0..BREAK_MS

    private fun readAll(context: Context): List<DesignVersion> {
        val file = file(context)
        if (!file.isFile) return emptyList()
        return runCatching { Json.decodeFromString<List<DesignVersion>>(file.readText()) }
            .onFailure { Log.w("DesignHistory", "can't read the earlier versions", it) }.getOrDefault(emptyList())
    }

    private fun writeAll(context: Context, versions: List<DesignVersion>) {
        val file = file(context)
        // a new file first, so that nothing is lost if this is interrupted
        val new = File(file.path + ".new")
        new.writeText(Json.encodeToString(versions))
        if (!new.renameTo(file)) new.delete()
    }

    /** the newest first */
    @Synchronized fun read(context: Context, key: String): List<DesignVersion> =
        readAll(context).filter { it.key == key }.sortedByDescending { it.time }

    /** The same design is only kept once. Never fails: a change must not be lost because the old state can't be kept. */
    @Synchronized fun add(context: Context, key: String, text: String, time: Long = System.currentTimeMillis()) {
        runCatching {
            val (own, others) = readAll(context).partition { it.key == key }
            val versions = own.filter { it.text != text } + DesignVersion(key, time, text)
            writeAll(context, others + versions.sortedByDescending { it.time }.take(MAX_VERSIONS))
        }.onFailure { Log.w("DesignHistory", "can't keep the earlier version", it) }
    }

    @Synchronized fun remove(context: Context, key: String) {
        runCatching {
            val all = readAll(context)
            if (all.any { it.key == key }) writeAll(context, all.filter { it.key != key })
        }.onFailure { Log.w("DesignHistory", "can't remove the earlier versions", it) }
    }
}
