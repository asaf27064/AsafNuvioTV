package com.nuvio.tv.asafnuvio

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.player.DisplayCapabilities
import com.nuvio.tv.data.local.PlayerSettingsDataStore
import com.nuvio.tv.ui.screens.settings.SettingsPickerOption
import com.nuvio.tv.ui.screens.settings.SettingsSingleChoiceDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * AsafNuvio (Asaf, 2026-12-30): one question per device, "smoother films?". Yes turns frame rate matching on (at the
 * start and the end) for every profile here that has not chosen for itself, films and episodes only: a live channel
 * would go black on every change of channel. Asked only where the screen has a rate films fit and is not in it already,
 * and never on a start that opened another first-start question. Back counts as no.
 */
private const val PREFS = "asafnuvio_device"
private const val KEY_ASKED = "film_rate_asked"
private const val KEY_YES = "film_rate_yes"

internal object FilmRates {
    private val FILM = floatArrayOf(24_000f / 1_001f, 24f)

    /** 24 frames a second, or each of them shown the same whole number of times. */
    fun fits(hz: Float): Boolean = FILM.any { film ->
        val times = (hz / film).roundToInt()
        times in 1..5 && abs(hz - film * times) <= film * times * 0.0005f
    }

    /** The screen can go to a film's rate at its present size, and does not stand in one now. */
    fun worthAsking(currentHz: Float, sameSizeHz: List<Float>): Boolean = !fits(currentHz) && sameSizeHz.any(::fits)

    /** "tv" is also a word for a series, which always comes with an episode. */
    fun isChannel(contentType: String?, season: Int?, episode: Int?): Boolean =
        contentType.equals("channel", ignoreCase = true) ||
            (contentType.equals("tv", ignoreCase = true) && season == null && episode == null)
}

private fun screenIsWorthAsking(activity: Activity): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
    val screen = DisplayCapabilities.detect(activity)
    val now = screen.supportedModes.firstOrNull { it.modeId == screen.currentModeId } ?: return false
    return FilmRates.worthAsking(
        now.refreshRate,
        screen.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.map { it.refreshRate }
    )
}

@Composable
fun AsafNuvioFrameRateAsk(
    activity: Activity,
    playerSettings: PlayerSettingsDataStore,
    onHome: Boolean
) {
    val prefs = remember { activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var show by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(prefs.getBoolean(KEY_ASKED, false)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(onHome, done, FirstStartQuestions.openedThisStart) {
        if (!onHome) return@LaunchedEffect
        if (done) {
            // A profile added on this device after a yes takes it too.
            if (prefs.getBoolean(KEY_YES, false)) playerSettings.matchFilmRateWhereUnset()
            return@LaunchedEffect
        }
        if (FirstStartQuestions.openedThisStart) return@LaunchedEffect
        delay(8_000) // the other questions come first
        if (!FirstStartQuestions.openedThisStart && !playerSettings.hasOwnFrameRateChoice() && screenIsWorthAsking(activity)) show = true
    }

    if (show && !done) {
        DisposableEffect(Unit) {
            FirstStartQuestions.filmRateOpen = true
            onDispose { FirstStartQuestions.filmRateOpen = false }
        }
        fun answer(yes: Boolean) {
            prefs.edit().putBoolean(KEY_ASKED, true).putBoolean(KEY_YES, yes).apply()
            done = true; show = false
            if (yes) scope.launch { playerSettings.matchFilmRateWhereUnset() }
        }
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.asafnuvio_film_rate_ask_title),
            subtitle = stringResource(R.string.asafnuvio_film_rate_ask_sub),
            options = listOf(
                SettingsPickerOption<Boolean?>(true, stringResource(R.string.asafnuvio_film_rate_ask_yes)),
                SettingsPickerOption<Boolean?>(false, stringResource(R.string.asafnuvio_film_rate_ask_no))
            ),
            selectedValue = null,
            onOptionSelected = { answer(it == true) },
            onDismiss = { answer(false) },
            width = 560.dp
        )
    }
}
