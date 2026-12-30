// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.designer

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.serialization.json.Json

/** The keys that were picked last in the designer, newest first */
object RecentKeys {
    const val PREF = "designer_recent_keys"
    private const val MAX = 12

    fun get(prefs: SharedPreferences): List<KeyAction> = runCatching {
        Json.decodeFromString<List<String>>(prefs.getString(PREF, null) ?: return emptyList())
            .map { KeyAction(it.substringAfter(':'), it.substringBefore(':').toInt()) }
    }.getOrDefault(emptyList())

    fun add(prefs: SharedPreferences, action: KeyAction) {
        val new = (listOf(action) + get(prefs)).distinct().take(MAX).map { "${it.code}:${it.label}" }
        prefs.edit { putString(PREF, Json.encodeToString(new)) }
    }
}
