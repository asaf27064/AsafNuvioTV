package com.nuvio.tv.asafnuvio

import android.content.Context

/**
 * How the Library shows saved titles (Asaf, 2026-12-19: long names were cut and only scrolled after a wait on the card).
 * Posters with the name on two lines is the default; the plain posters of before and a list are one choice away.
 * Kept on this device.
 */
enum class LibraryLook(val key: String) {
    POSTERS("posters"),
    POSTERS_FULL_NAMES("posters_full"),
    LIST("list");

    companion object {
        private const val PREFS = "asafnuvio"
        private const val KEY = "library_look"
        val DEFAULT = POSTERS_FULL_NAMES

        fun of(key: String?): LibraryLook = entries.firstOrNull { it.key == key } ?: DEFAULT

        fun read(context: Context): LibraryLook =
            of(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

        fun write(context: Context, look: LibraryLook) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, look.key).apply()
        }
    }
}
