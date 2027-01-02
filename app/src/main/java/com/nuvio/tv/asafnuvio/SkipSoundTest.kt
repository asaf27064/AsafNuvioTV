package com.nuvio.tv.asafnuvio

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast

/**
 * Only in the test version (branch skip-sound-test), never in a release: each film started uses the other way of
 * keeping the receiver's sound through a skip, and says which one on the screen and in the report.
 */
object SkipSoundTest {
    private const val NOTE_AFTER_MS = 7_000L
    private var way = 0

    fun next(context: Context, note: ((String) -> Unit)?): Int {
        way = if (way == 1) 2 else 1
        val now = way
        note?.invoke("skip_sound_test way=$now")
        Handler(Looper.getMainLooper()).postDelayed({
            Toast.makeText(context, "בדיקת דילוגים: דרך $now", Toast.LENGTH_LONG).show()
        }, NOTE_AFTER_MS)
        return now
    }
}
