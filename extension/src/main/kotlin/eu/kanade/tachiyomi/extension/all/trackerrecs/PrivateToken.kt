package eu.kanade.tachiyomi.extension.all.trackerrecs

import android.content.SharedPreferences

/**
 * Where the MangaBaka token is saved. The apps leave settings whose key starts with "__PRIVATE_" out of their
 * backups unless sensitive settings are included. Up to 1.6.16 the key was a plain one, so every backup had the token.
 */
object PrivateToken {
    const val KEY = "__PRIVATE_mangabaka_token"
    const val OLD_KEY = "mangabaka_token"

    /** Moves a token saved under the old key. One that is already under the new key is newer, so it stays. */
    fun move(prefs: SharedPreferences) {
        if (!prefs.contains(OLD_KEY)) return
        val old = prefs.getString(OLD_KEY, "").orEmpty()
        val edit = prefs.edit().remove(OLD_KEY)
        if (old.isNotBlank() && prefs.getString(KEY, "").isNullOrBlank()) edit.putString(KEY, old)
        edit.apply()
    }
}
