package com.nuvio.tv.asafnuvio.design

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The player's information larger, a choice (Asaf, 2026-12-23: the clock, "ends at", the times and the episode line were
 * very small even with the menu text at its largest, which leaves the player alone on purpose).
 *
 * Only the information grows: the clock and "ends at", the position and time left, the episode line under the title and
 * the badges, in every player design. The buttons and the panels keep their size. 100 = as before: the default. Kept on
 * the device.
 */
object PlayerInfoText {
    private const val PREFS = "asafnuvio"
    private const val KEY = "player_info_percent"
    const val MIN = 100
    const val MAX = 160
    const val STEP = 10

    private val state = MutableStateFlow(-1)

    private fun valid(percent: Int) = percent in MIN..MAX && (percent - MIN) % STEP == 0

    fun flow(context: Context): StateFlow<Int> {
        if (state.value < 0) {
            state.value = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, MIN)
                .takeIf(::valid) ?: MIN
        }
        return state.asStateFlow()
    }

    fun set(context: Context, percent: Int) {
        val value = percent.takeIf(::valid) ?: MIN
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY, value).apply()
        state.value = value
    }
}

/** Draws [content] at the chosen size: its text, its spacing and its pictures (the badges) together. */
@Composable
fun PlayerInfoScaled(content: @Composable () -> Unit) {
    val percent by PlayerInfoText.flow(LocalContext.current).collectAsState()
    if (percent <= PlayerInfoText.MIN) {
        content()
        return
    }
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * percent / 100f, density.fontScale)) {
        content()
    }
}
