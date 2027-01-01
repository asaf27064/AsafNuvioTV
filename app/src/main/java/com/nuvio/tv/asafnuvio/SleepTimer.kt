@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
package com.nuvio.tv.asafnuvio

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.PageDialog
import com.nuvio.tv.ui.components.PlayerPanelRow
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.v2.appearance.LocalV2Appearance
import com.nuvio.tv.ui.v2.components.NuvioSideSheet
import com.nuvio.tv.ui.v2.components.SurfaceKind
import com.nuvio.tv.ui.v2.components.arcSurface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** AsafNuvio: pauses the film by itself, after some minutes or when this episode ends. */
object SleepTimer {
    val MINUTES = listOf(15, 30, 45, 60, 90, 120)

    sealed interface Choice {
        data class After(val minutes: Int) : Choice
        /** Belongs to the episode it was chosen on, so it never stops a later one. */
        data class EndOfEpisode(val videoId: String) : Choice
    }

    private val scope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private var clock: Job? = null
    private val _choice = MutableStateFlow<Choice?>(null)
    private val _minutesLeft = MutableStateFlow<Int?>(null)
    private val _ranOut = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val choice: StateFlow<Choice?> = _choice
    val minutesLeft: StateFlow<Int?> = _minutesLeft
    val ranOut: SharedFlow<Unit> = _ranOut

    fun set(choice: Choice?) {
        clock?.cancel()
        clock = null
        _choice.value = choice
        _minutesLeft.value = null
        if (choice !is Choice.After) return
        // elapsedRealtime also counts while the TV sleeps: a timer never waits for the next evening.
        val deadline = SystemClock.elapsedRealtime() + choice.minutes * 60_000L
        _minutesLeft.value = choice.minutes
        clock = scope.launch {
            while (true) {
                val left = deadline - SystemClock.elapsedRealtime()
                if (left <= 0L) break
                _minutesLeft.value = minutesShown(left)
                delay(minOf(left, 1_000L))
            }
            clock = null
            _choice.value = null
            _minutesLeft.value = null
            _ranOut.tryEmit(Unit)
        }
    }

    /** True while the episode being watched is the one to stop after: nothing follows it by itself. */
    fun stopsAfter(videoId: String?): Boolean =
        stopsAfter(_choice.value, videoId)

    internal fun stopsAfter(choice: Choice?, videoId: String?): Boolean =
        videoId != null && (choice as? Choice.EndOfEpisode)?.videoId == videoId

    internal fun minutesShown(leftMs: Long): Int = ((leftMs.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
}

/** The button's text: what is left of a running timer, else its name. */
@Composable
internal fun sleepTimerLabel(videoId: String? = null): String {
    val choice by SleepTimer.choice.collectAsState()
    val left by SleepTimer.minutesLeft.collectAsState()
    val minutes = left
    return when {
        choice is SleepTimer.Choice.After && minutes != null ->
            stringResource(R.string.asafnuvio_sleep_left, stringResource(R.string.asafnuvio_sleep), minutes)
        videoId != null && SleepTimer.stopsAfter(choice, videoId) ->
            stringResource(R.string.asafnuvio_sleep_on, stringResource(R.string.asafnuvio_sleep), stringResource(R.string.asafnuvio_sleep_episode))
        else -> stringResource(R.string.asafnuvio_sleep)
    }
}

/** Opens in the place of the speed list, drawn the same way. [episodeId] is null for a film or a live channel. */
@Composable
internal fun SleepTimerDialog(episodeId: String?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val choice by SleepTimer.choice.collectAsState()
    val rows: List<Pair<SleepTimer.Choice?, String>> = buildList {
        add(null to stringResource(R.string.asafnuvio_sleep_off))
        if (episodeId != null) add(SleepTimer.Choice.EndOfEpisode(episodeId) to stringResource(R.string.asafnuvio_sleep_episode))
        SleepTimer.MINUTES.forEach { add(SleepTimer.Choice.After(it) to stringResource(R.string.asafnuvio_sleep_minutes, it)) }
    }
    val selected = rows.indexOfFirst { it.first == choice }.coerceAtLeast(0)
    val requesters = remember(rows.size) { rows.map { FocusRequester() } }
    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { requesters[selected].requestFocus() }
    }
    val list: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEachIndexed { index, (value, text) ->
                PlayerPanelRow(title = text, selected = index == selected,
                    onClick = { SleepTimer.set(value); onDismiss() },
                    modifier = Modifier.focusRequester(requesters[index]))
            }
        }
    }
    if (LocalV2Appearance.current != null) {
        NuvioSideSheet(onDismiss, requestInitialFocus = false) {
            Text(sleepTimerLabel(episodeId), style = MaterialTheme.typography.headlineSmall, color = Color.White,
                modifier = Modifier.padding(bottom = 20.dp))
            list()
        }
        return
    }
    PageDialog(onDismissRequest = onDismiss) {
        Box(modifier.width(300.dp).clip(RoundedCornerShape(NuvioTheme.radii.xxl))
            .arcSurface(SurfaceKind.POPUP, RoundedCornerShape(NuvioTheme.radii.xxl), Color.Black.copy(alpha = 0.85f))) {
            Column(Modifier.padding(NuvioTheme.spacing.xl)) {
                Text(sleepTimerLabel(episodeId), style = MaterialTheme.typography.headlineSmall, color = NuvioTheme.colors.TextPrimary,
                    modifier = Modifier.padding(bottom = NuvioTheme.spacing.lg))
                list()
            }
        }
    }
}
