package com.nuvio.tv.asafnuvio

import android.content.Context

/**
 * AsafNuvio TV: when a direct source (debrid / HTTP) fails to play after the player's own recovery gave up, the next
 * source in the list is tried by itself, as the official app does for Usenet only. Torrents (P2P) and external
 * players stay out: their start is slow by nature, and a "failure" there is not clear-cut. On unless switched off.
 */
object AsafNuvioFallback {
    private const val PREFS = "asafnuvio"
    private const val KEY = "http_fallback"
    const val MAX_ATTEMPTS = 3

    fun enabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY, true)

    fun setEnabled(context: Context, on: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY, on).apply()
    }
}
