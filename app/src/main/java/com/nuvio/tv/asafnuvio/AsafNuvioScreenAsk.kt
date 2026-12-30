package com.nuvio.tv.asafnuvio

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.ui.screens.settings.SettingsPickerOption
import com.nuvio.tv.ui.screens.settings.SettingsSingleChoiceDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * AsafNuvio (Asaf, 2026-12-13): one question per device, "which screen is connected": OLED -> the screensaver turns
 * the screen fully black; a regular screen -> the usual dim. Asked once, on the home screen, only while nobody on this
 * profile has picked a dim strength and the screensaver is on. The answer goes to every profile on this device that has
 * not picked its own strength; Back counts as an answer (regular, never asked again). The screensaver settings do not
 * sync between devices, so each box gets its own question. A profile added later on an OLED box gets pure black too.
 */
private const val PREFS = "asafnuvio_device"

/** The questions of a first start, one at a time (2026-12-29: the screen question opened over the Telegram one). */
internal object FirstStartQuestions {
    private var telegram by mutableStateOf(false)
    private var screen by mutableStateOf(false)
    var filmRateOpen by mutableStateOf(false)

    /** One of the first two questions opened since the app started: the film rate one waits for the next start. */
    var openedThisStart by mutableStateOf(false)
        private set
    var telegramOpen: Boolean
        get() = telegram
        set(open) { telegram = open; if (open) openedThisStart = true }
    var screenOpen: Boolean
        get() = screen
        set(open) { screen = open; if (open) openedThisStart = true }
}
private const val KEY_ASKED = "screen_kind_asked"
private const val KEY_OLED = "screen_kind_oled"

private fun asked(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ASKED, false)

private fun markAsked(context: Context, oled: Boolean = false) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(KEY_ASKED, true).putBoolean(KEY_OLED, oled).apply()
}

private fun answeredOled(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_OLED, false)

@Composable
fun AsafNuvioScreenAsk(
    context: Context,
    themeDataStore: ThemeDataStore,
    onHome: Boolean
) {
    var show by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(asked(context)) }
    val scope = rememberCoroutineScope()
    val enabled by themeDataStore.screensaverEnabled.collectAsState(initial = false)

    // A profile added on this box after the answer (or one that had none then) takes the box's answer too.
    LaunchedEffect(onHome, done) {
        if (done && onHome && answeredOled(context) && !themeDataStore.hasOwnScreensaverDim().first()) {
            themeDataStore.setScreensaverDimForUnsetProfiles(ThemeDataStore.SCREENSAVER_BLACK_PERCENT)
        }
    }

    val waiting = FirstStartQuestions.telegramOpen || FirstStartQuestions.filmRateOpen
    LaunchedEffect(onHome, done, enabled, waiting) {
        if (done || !onHome || !enabled || waiting) return@LaunchedEffect
        delay(4_000)
        if (themeDataStore.hasOwnScreensaverDim().first()) {
            markAsked(context); done = true
        } else {
            show = true
        }
    }

    if (show && !done) {
        DisposableEffect(Unit) {
            FirstStartQuestions.screenOpen = true
            onDispose { FirstStartQuestions.screenOpen = false }
        }
        fun answer(oled: Boolean) {
            markAsked(context, oled); done = true; show = false
            scope.launch {
                themeDataStore.setScreensaverDimForUnsetProfiles(
                    if (oled) ThemeDataStore.SCREENSAVER_BLACK_PERCENT else ThemeDataStore.DEFAULT_SCREENSAVER_DIM_PERCENT
                )
            }
        }
        SettingsSingleChoiceDialog(
            title = stringResource(R.string.asafnuvio_screen_ask_title),
            subtitle = stringResource(R.string.asafnuvio_screen_ask_sub),
            options = listOf(
                SettingsPickerOption<Boolean?>(true, stringResource(R.string.asafnuvio_screen_ask_oled), stringResource(R.string.asafnuvio_screen_ask_oled_sub)),
                SettingsPickerOption<Boolean?>(false, stringResource(R.string.asafnuvio_screen_ask_regular), stringResource(R.string.asafnuvio_screen_ask_regular_sub))
            ),
            selectedValue = null,
            onOptionSelected = { answer(it == true) },
            onDismiss = { answer(false) },
            width = 560.dp
        )
    }
}
