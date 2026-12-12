package com.nuvio.tv.ui.screens.ambient

import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewTreeObserver
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

/**
 * AsafNuvio (Asaf, 2026-12-13): lets the idle screensaver run while a plain choice list is open (the settings
 * pickers), which used to hold it off for as long as the window stayed open. Opt-in only: windows that show a code or a
 * QR for another device, sign-ins and confirmations do not call this and keep the old rule (no screensaver while open).
 *
 * - Keys, touches and pointer moves in this window count as use, like in the main window.
 * - While the screen is black the window is hidden (not closed), so waking returns to the same place.
 * - The press that wakes the screen is swallowed (down, repeats and its up), so it never also picks an option.
 */
@Composable
fun ScreensaverDialogEffect(engage: Boolean = true) {
    val screensaver = LocalAmbientIdleController.current?.screensaver ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return

    // Only a choice list takes part. Other pop-ups stay as they were: one that opens by itself while the screen is
    // black must stay visible, since its keys never reach the screensaver.
    if (!engage) return

    LaunchedEffect(window, screensaver) {
        screensaver.overlayVisible.collect { black -> window.decorView.alpha = if (black) 0f else 1f }
    }

    DisposableEffect(window, screensaver) {
        val token = Any()
        val decor = window.decorView
        val original = window.callback
        val wrapper = if (original == null) null else object : Window.Callback by original {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean =
                if (screensaver.onIdleDialogKey(event)) true else original.dispatchKeyEvent(event)

            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (screensaver.onIdleDialogMotion(event)) return true
                return original.dispatchTouchEvent(event)
            }

            override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
                if (screensaver.onIdleDialogMotion(event)) return true
                return original.dispatchGenericMotionEvent(event)
            }
        }
        if (wrapper != null) window.callback = wrapper
        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { focused ->
            screensaver.setIdleDialogFocused(token, focused)
        }
        decor.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        screensaver.setIdleDialogFocused(token, decor.hasWindowFocus())
        onDispose {
            if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
            screensaver.setIdleDialogFocused(token, false)
            if (wrapper != null && window.callback === wrapper) window.callback = original
            decor.alpha = 1f
        }
    }
}
