package com.streamlinemyjob.inspect.photo

import android.content.Context

/**
 * How many times a one-line hint has been shown (not data about a car, so it is kept in a small preferences file, not the database).
 * A hint shows its first [SHOW_TIMES] times, or until the owner has done what it teaches ([dismiss]).
 */
class HintStore(context: Context) {
    private val prefs = context.getSharedPreferences("hints", Context.MODE_PRIVATE)

    fun shownCount(name: String): Int = prefs.getInt(name, 0)

    /** True while the hint [name] should still be shown. */
    fun wanted(name: String): Boolean = shownCount(name) < SHOW_TIMES

    /** Counts one showing of [name]. */
    fun shown(name: String) {
        prefs.edit().putInt(name, shownCount(name) + 1).apply()
    }

    /** The owner has done it: no more showings of [name]. */
    fun dismiss(name: String) {
        prefs.edit().putInt(name, SHOW_TIMES).apply()
    }

    /** Forgets every count (the debug build's test reset). */
    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        const val SHOW_TIMES = 3
        const val MOVE_PHOTO = "move-photo"
        const val MOVE_PHOTO_TEXT = "Hold a photo to move it"
    }
}
