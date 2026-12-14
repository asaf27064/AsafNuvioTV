package com.nuvio.tv.core.player

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * State machine for the OLED idle screensaver (dim overlay) and the idle clock it shares
 * with Ambient Mode.
 *
 * - [notifyInteraction] records user input; it never engages or wakes by itself.
 * - [notifyWake] hides the overlay, lifts trailer suppression and restarts the idle clock.
 * - [setPlaybackActive] blocks engagement while playing or buffering; resuming wakes,
 *   pausing restarts the idle clock.
 * - [setTrailerWatched] blocks engagement while a trailer opened with the Trailer button fills the screen.
 * - [setWindowFocused] pauses eligibility while another window (e.g. a dialog) has focus.
 * - [maybeEngage] is the only entry point that can show the overlay, called from a 1 Hz ticker.
 * - [lastInteractionAt] is the idle clock (elapsed realtime), read by Ambient Mode too.
 *
 * On engage the trailer pool is stopped and suppressed, so a hero trailer cannot hold the
 * screen on or keep playing under the overlay.
 */
@Singleton
class ScreensaverController @Inject constructor(
    private val trailerPlayerPool: TrailerPlayerPool
) {

    private val _overlayVisible = MutableStateFlow(false)
    val overlayVisible: StateFlow<Boolean> = _overlayVisible.asStateFlow()

    private val _playbackActive = MutableStateFlow(false)
    val playbackActive: StateFlow<Boolean> = _playbackActive.asStateFlow()

    /** Counts the times the player stopped playing, so a page can tell whether something was watched while it was away. */
    private val _playbackStops = MutableStateFlow(0)
    val playbackStops: StateFlow<Int> = _playbackStops.asStateFlow()

    private val _lastInteractionAt = MutableStateFlow(SystemClock.elapsedRealtime())
    val lastInteractionAt: StateFlow<Long> = _lastInteractionAt.asStateFlow()

    @Volatile
    private var windowFocused: Boolean = true

    // AsafNuvio: choice-list windows (ScreensaverDialogEffect) that have focus. Main thread only.
    private val idleDialogsFocused = mutableSetOf<Any>()
    private var idleDialogSwallowUntilUp = false

    /** AsafNuvio: a choice-list window gained or lost focus; while one has it the screensaver may run. */
    fun setIdleDialogFocused(token: Any, focused: Boolean) {
        val changed = if (focused) idleDialogsFocused.add(token) else idleDialogsFocused.remove(token)
        if (changed && focused) notifyInteraction()
    }

    /**
     * AsafNuvio: a key in a choice-list window. Same rule as MainActivity.dispatchKeyEvent: while the screen is black the
     * first press wakes it and the whole press (down, repeats, its up) is swallowed. Returns true when consumed.
     */
    fun onIdleDialogKey(event: android.view.KeyEvent): Boolean {
        if (_overlayVisible.value) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                notifyWake()
                idleDialogSwallowUntilUp = true
            }
            return true
        }
        if (idleDialogSwallowUntilUp) {
            if (event.action == android.view.KeyEvent.ACTION_UP) idleDialogSwallowUntilUp = false
            return true
        }
        notifyInteraction()
        return false
    }

    /** AsafNuvio: a touch or pointer move in a choice-list window counts as use; while black it only wakes. */
    fun onIdleDialogMotion(event: android.view.MotionEvent): Boolean {
        if (_overlayVisible.value) {
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN ||
                event.actionMasked == android.view.MotionEvent.ACTION_HOVER_MOVE ||
                event.actionMasked == android.view.MotionEvent.ACTION_SCROLL
            ) notifyWake()
            return true
        }
        notifyInteraction()
        return false
    }

    /** Record user input. Timer bookkeeping only; wake/consume decisions live with the caller. */
    fun notifyInteraction() {
        _lastInteractionAt.value = SystemClock.elapsedRealtime()
    }

    /** Hide the overlay (if shown), lift trailer suppression, restart the idle clock. */
    fun notifyWake() {
        notifyInteraction()
        if (_overlayVisible.value) {
            _overlayVisible.value = false
            trailerPlayerPool.setScreensaverSuppressed(false)
            // The page under a pop-up goes back to its soft still only once the black has faded out (250 ms),
            // so the still is never taken of a dark page.
            ScreensaverPage.wakeHandler.removeCallbacksAndMessages(null)
            ScreensaverPage.wakeHandler.postDelayed({
                if (!_overlayVisible.value) ScreensaverPage.black = false
            }, 400L)
        }
    }

    fun setWindowFocused(focused: Boolean) {
        windowFocused = focused
        if (focused) {
            notifyInteraction()
        }
    }

    fun setPlaybackActive(active: Boolean) {
        val was = _playbackActive.value
        if (was == active) return
        _playbackActive.value = active
        if (!active) _playbackStops.value += 1
        com.nuvio.tv.data.repository.ArcBreadcrumbs.note(if (active) "playing" else "not playing")
        if (active) {
            // Resume can arrive via MediaSession without a key ever reaching the Activity.
            notifyWake()
        } else {
            // Pausing starts a fresh idle count; without this a two-hour film would dim
            // the moment it is paused (the last key press was hours ago).
            notifyInteraction()
        }
    }

    private val _trailerWatched = MutableStateFlow(false)

    /**
     * A full-screen trailer the viewer opened with the Trailer button is watched like a film: it holds the dim off,
     * and closing it starts a fresh idle count. Previews that start on their own do not call this.
     */
    fun setTrailerWatched(watched: Boolean) {
        if (_trailerWatched.value == watched) return
        _trailerWatched.value = watched
        if (watched) notifyWake() else notifyInteraction()
    }

    /** Called at ~1 Hz. Engages the overlay only when every condition holds. */
    fun maybeEngage(timeoutMs: Long) {
        if (!screensaverMayEngage(
                overlayVisible = _overlayVisible.value,
                windowFocused = windowFocused || idleDialogsFocused.isNotEmpty(),
                playbackActive = _playbackActive.value,
                trailerWatched = _trailerWatched.value,
                idleMs = SystemClock.elapsedRealtime() - _lastInteractionAt.value,
                timeoutMs = timeoutMs
            )
        ) return
        _overlayVisible.value = true
        ScreensaverPage.wakeHandler.removeCallbacksAndMessages(null)
        ScreensaverPage.black = true
        trailerPlayerPool.setScreensaverSuppressed(true)
        trailerPlayerPool.stop()
    }
}

internal fun screensaverMayEngage(
    overlayVisible: Boolean,
    windowFocused: Boolean,
    playbackActive: Boolean,
    trailerWatched: Boolean,
    idleMs: Long,
    timeoutMs: Long
): Boolean = !overlayVisible && windowFocused && !playbackActive && !trailerWatched && idleMs >= timeoutMs

/**
 * AsafNuvio: while the screen is black the page under a pop-up is drawn live, not as Arc's soft still of it
 * (PopupGlassSource), so the black layer on the page is what shows.
 */
object ScreensaverPage {
    var black by androidx.compose.runtime.mutableStateOf(false)
    internal val wakeHandler = android.os.Handler(android.os.Looper.getMainLooper())
}
