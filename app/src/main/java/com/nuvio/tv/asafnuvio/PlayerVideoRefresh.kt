package com.nuvio.tv.asafnuvio

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceView
import android.view.View

/**
 * AsafNuvio (Asaf, 2026-12-14, Homatics and Shield on an LG OLED, a Dolby Vision film paused): the box's own screensaver
 * comes on after five minutes over the app's black screensaver. After a long while away, coming back left the picture
 * black for good: the film played (sound) but showed nothing, and only Home and back brought it back. Home and back
 * gives the player a new video surface after the TV's picture mode has settled. This does the same on the first remote
 * press after the player was away for [MIN_AWAY_MS] or more: the video layer is taken down and put back, so the decoder
 * draws to a fresh surface, and a paused film draws its frame again.
 */
object PlayerVideoRefresh {
    private const val TAG = "AsafNuvioVideoRefresh"
    private const val MIN_AWAY_MS = 30_000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var stoppedAt = 0L
    @Volatile private var pending = false

    /** Set by the player surface on screen; null when no player is shown. */
    @Volatile var refresher: (() -> Unit)? = null

    /** The player screen saw the app leave the foreground. */
    fun onAppStopped() {
        stoppedAt = SystemClock.elapsedRealtime()
    }

    /** The player screen is in front again. */
    fun onAppResumed() {
        val since = stoppedAt
        stoppedAt = 0L
        if (since > 0L && SystemClock.elapsedRealtime() - since >= MIN_AWAY_MS) pending = true
    }

    /** Every key press reaches this first (MainActivity). Only the first one after a long time away does anything. */
    fun onKeyDown() {
        if (!pending) return
        pending = false
        val refresh = refresher ?: return
        main.post { runCatching(refresh).onFailure { Log.w(TAG, "refresh failed", it) } }
    }

    /** Takes a video [SurfaceView] down and puts it back on the next frame; [after] runs once it is back. */
    fun recreate(view: SurfaceView, after: () -> Unit = {}) {
        if (view.visibility != View.VISIBLE || !view.isAttachedToWindow) return
        Log.i(TAG, "video surface recreated after the app was away")
        view.visibility = View.GONE
        view.post {
            view.visibility = View.VISIBLE
            view.post { runCatching(after) }
        }
    }
}
