package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.v2.player.V2PlayerControl
import com.nuvio.tv.ui.v2.player.V2PlayerFocusState
import java.util.Locale

/*
 * AsafNuvio designs: what the Cinema and Aura players share. Both are drawn over the same player as the app's own
 * controls, with the same actions, focus targets and seek bar; only the look differs.
 */

/** One of a design player's buttons: its id (for focus coming back from a panel), label, action and whether it opens a panel. */
internal data class DesignPlayerItem(
    val id: V2PlayerControl,
    val label: String,
    val action: () -> Unit,
    val panel: Boolean = false,
    val enabled: Boolean = true,
    /** What is chosen now (Aura shows it on the button: the audio or subtitle language). */
    val value: String? = null,
    /** Its own icon, for a button without a control id of its own (watch party). */
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null
)

/** A language code as the viewer's own word for it ("heb" -> "עברית" / "Hebrew"); the code itself when unknown. */
internal fun languageLabel(code: String?, locale: Locale): String? {
    val c = code?.trim()?.takeIf { it.isNotEmpty() && !it.equals("und", true) } ?: return null
    val name = runCatching { Locale.forLanguageTag(c).getDisplayLanguage(locale) }.getOrNull()
        ?.takeIf { it.isNotBlank() && !it.equals(c, true) }
        ?: runCatching { Locale.Builder().setLanguage(c).build().getDisplayLanguage(locale) }.getOrNull()?.takeIf { it.isNotBlank() && !it.equals(c, true) }
    return (name ?: c).replaceFirstChar { it.titlecase(locale) }
}

private fun channelsLabel(count: Int?): String? = when (count) {
    null, 0 -> null
    1 -> "1.0"
    2 -> "2.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> "${count}ch"
}

/** The audio track playing now: its language and channels, e.g. "English · 5.1". */
@Composable
internal fun designAudioValue(uiState: PlayerUiState): String? {
    val locale = LocalConfiguration.current.locales[0]
    val track = uiState.audioTracks.firstOrNull { it.isSelected }
        ?: uiState.audioTracks.firstOrNull { it.index == uiState.selectedAudioTrackIndex } ?: return null
    return listOfNotNull(languageLabel(track.language, locale) ?: track.name.takeIf { it.isNotBlank() }, channelsLabel(track.channelCount))
        .joinToString(" · ").takeIf { it.isNotBlank() }
}

/** The subtitles shown now (an addon's or the file's), or "Off". */
@Composable
internal fun designSubtitleValue(uiState: PlayerUiState): String {
    val locale = LocalConfiguration.current.locales[0]
    uiState.selectedAddonSubtitle?.let { sub -> return languageLabel(sub.lang, locale) ?: sub.label ?: sub.lang }
    val track = uiState.subtitleTracks.firstOrNull { it.isSelected }
        ?: uiState.subtitleTracks.firstOrNull { it.index == uiState.selectedSubtitleTrackIndex && it.index >= 0 }
    return track?.let { languageLabel(it.language, locale) ?: it.name } ?: stringResource(R.string.asafnuvio_player_subs_off)
}

/**
 * A design button's keys: up goes to the seek bar, down hides the controls (as in the app's own player), and the
 * button reports itself so the hide timer restarts.
 */
internal fun Modifier.designPlayerKeys(requester: FocusRequester?, progress: FocusRequester, onDown: () -> Unit): Modifier =
    then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
        .focusProperties { up = progress }
        .onPreviewKeyEvent { event ->
            if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (event.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) onDown()
                true
            } else false
        }

/**
 * The controls never show with nothing chosen. The screen puts focus on the timeline (paused) or on play once the
 * controls settle; on a slower box that request can come before the controls are there, and the next key then lands
 * on whichever button the system picks first. If nothing here holds focus once the screen has had its turn, the
 * timeline (paused) or play takes it.
 */
@Composable
internal fun DesignSettleFocus(controlsFocused: () -> Boolean, paused: () -> Boolean, allowed: () -> Boolean,
    playFocus: FocusRequester, progressFocus: FocusRequester) {
    // The newest answers, not the ones from when the controls appeared (the next-episode card can come meanwhile).
    val focusedNow by androidx.compose.runtime.rememberUpdatedState(controlsFocused)
    val pausedNow by androidx.compose.runtime.rememberUpdatedState(paused)
    val allowedNow by androidx.compose.runtime.rememberUpdatedState(allowed)
    LaunchedEffect(Unit) {
        repeat(4) {
            kotlinx.coroutines.delay(if (it == 0) 420L else 160L)
            // Skip intro and the next-episode card keep the focus they take.
            if (focusedNow() || !allowedNow()) return@LaunchedEffect
            val target = if (pausedNow()) progressFocus else playFocus
            if (!runCatching { target.requestFocus() }.getOrDefault(false)) runCatching { playFocus.requestFocus() }
        }
    }
}

/** Focus that comes into the controls from outside (the system's own pick) lands on the timeline when paused, else play. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.designControlsEntry(paused: () -> Boolean, playFocus: FocusRequester, progressFocus: FocusRequester,
    returnTarget: FocusRequester? = null): Modifier =
    focusProperties {
        @Suppress("DEPRECATION")
        enter = { returnTarget ?: if (paused()) progressFocus else playFocus }
    }.then(Modifier.focusGroup())

/**
 * Whether a pause lands on the timeline, as in the app's own player (PauseOnTimeline): paused, with a timeline, and
 * with seek thumbnails on; otherwise play is the place.
 */
@Composable
internal fun rememberPauseOnTimeline(uiState: PlayerUiState, hasTimeline: Boolean): () -> Boolean {
    val context = androidx.compose.ui.platform.LocalContext.current
    val thumbs = androidx.compose.runtime.remember { com.nuvio.tv.core.player.thumbnail.SeekThumbnailPreferences.enabledFlow(context) }
        .collectAsState(initial = false)
    val state = androidx.compose.runtime.rememberUpdatedState(uiState)
    val timeline = androidx.compose.runtime.rememberUpdatedState(hasTimeline)
    return androidx.compose.runtime.remember {
        { timeline.value && thumbs.value && !(state.value.isPlaying || state.value.isExoBufferingWithPlayIntent) }
    }
}

/** Whether the stream has a timeline to seek (not live, length known); changes rarely, so this does not tick. */
@Composable
internal fun rememberDesignHasTimeline(viewModel: PlayerViewModel): Boolean {
    val flow = androidx.compose.runtime.remember(viewModel) {
        viewModel.playbackTimeline.map { !it.isLive && it.duration > 0L }.distinctUntilChanged()
    }
    return flow.collectAsState(initial = true).value
}

/** Focus comes back to the button whose panel was open, as in the app's own player. */
@Composable
internal fun DesignFocusReturn(focus: V2PlayerFocusState, items: List<DesignPlayerItem>, statsFocus: FocusRequester): FocusRequester? {
    // The controls are drawn afresh when a panel closes; the button that opened it is known at that moment (the screen
    // clears it a little later), so it is kept here. Focus cannot be placed while the panel is still leaving, so the
    // button is also where focus goes when it next enters the controls (designControlsEntry), and it is asked for a few
    // times until the screen can take it.
    val returnTo = androidx.compose.runtime.remember { focus.pendingReturn }
    val returnTarget = returnTo?.let { if (it == V2PlayerControl.STATS) statsFocus else focus.target(it) }
    LaunchedEffect(Unit) {
        val target = returnTarget ?: return@LaunchedEffect
        // After the key that closed the panel is released (as the screen waits too): taken earlier, that key's release
        // reaches the controls as Back and hides them.
        kotlinx.coroutines.delay(300)
        repeat(30) {
            withFrameNanos { }
            if (runCatching { target.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    val requested = focus.requestedControl
    LaunchedEffect(requested, items.map { it.id }) {
        val item = items.firstOrNull { it.id == requested } ?: return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        if (focus.requestedControl == requested) {
            val target = if (item.id == V2PlayerControl.STATS) statsFocus else focus.target(item.id)
            if (runCatching { target.requestFocus() }.getOrDefault(false)) focus.requestedControl = null
        }
    }
    return returnTarget
}

/** The buttons both designs offer, in the order they show them; the More items join while More is open. */
@Composable
internal fun designPlayerItems(
    uiState: PlayerUiState,
    actions: com.nuvio.tv.ui.v2.player.V2PlayerActions,
    reportCodeVisible: Boolean,
    hasTimeline: Boolean = true
): Pair<List<DesignPlayerItem>, List<DesignPlayerItem>> {
    val main = buildList {
        if (uiState.currentSeason != null && uiState.currentEpisode != null)
            add(DesignPlayerItem(V2PlayerControl.EPISODES, stringResource(R.string.player_pill_episodes), actions.episodes, panel = true))
        if (uiState.subtitleTracks.isNotEmpty() || uiState.addonSubtitles.isNotEmpty())
            add(DesignPlayerItem(V2PlayerControl.SUBTITLES, stringResource(R.string.asafnuvio_player_subs), actions.subtitles, panel = true,
                value = designSubtitleValue(uiState)))
        if (uiState.audioTracks.isNotEmpty())
            add(DesignPlayerItem(V2PlayerControl.AUDIO, stringResource(R.string.asafnuvio_player_audio), actions.audio, panel = true,
                value = designAudioValue(uiState)))
        add(DesignPlayerItem(V2PlayerControl.SOURCES, stringResource(R.string.cd_sources), actions.sources, panel = true))
        if (uiState.chapters.isNotEmpty())
            add(DesignPlayerItem(V2PlayerControl.CHAPTERS, stringResource(R.string.player_chapters), actions.chapters, panel = true))
        if (uiState.offersDiscTitles)
            add(DesignPlayerItem(V2PlayerControl.DISC_TITLES, stringResource(R.string.player_disc_titles), actions.discTitles))
        add(DesignPlayerItem(V2PlayerControl.SPEED, stringResource(R.string.asafnuvio_player_speed), actions.speed, panel = true))
    }
    // The same buttons, under the same rules, as the app's own player (PlayerControlAvailability).
    val more = if (!uiState.showMoreDialog) emptyList() else buildList {
        add(DesignPlayerItem(V2PlayerControl.SLEEP, com.nuvio.tv.asafnuvio.sleepTimerLabel(uiState.currentVideoId), actions.sleep, panel = true))
        if (hasTimeline) add(DesignPlayerItem(V2PlayerControl.RESTART, stringResource(R.string.player_pill_restart), actions.seekToStart,
            icon = Icons.Default.RestartAlt))
        val exoTunnelFitFill = uiState.tunnelingEnabled && uiState.internalPlayerEngine != com.nuvio.tv.data.local.InternalPlayerEngine.MVP_PLAYER
        if (!uiState.tunnelingEnabled || exoTunnelFitFill)
            add(DesignPlayerItem(V2PlayerControl.ASPECT, stringResource(R.string.cd_aspect_ratio), actions.aspect))
        if (!uiState.isServerStream) add(DesignPlayerItem(V2PlayerControl.EXTERNAL, stringResource(R.string.cd_open_external_player), actions.external))
        add(DesignPlayerItem(V2PlayerControl.ENGINE, stringResource(R.string.cd_switch_player_engine), actions.engine))
        add(DesignPlayerItem(V2PlayerControl.INFO, stringResource(R.string.party_title), actions.party,
            icon = Icons.Default.Groups))
        if (reportButtonSwitchedOn(uiState.playbackIssueReportsEnabled)) add(DesignPlayerItem(V2PlayerControl.REPORT,
            if (reportCodeVisible && uiState.playbackIssueReportId != null) uiState.playbackIssueReportId else stringResource(R.string.player_report_issue),
            actions.report, enabled = !uiState.playbackIssueReportStatus.isReportBusyOrDone))
    }
    return main to more
}
