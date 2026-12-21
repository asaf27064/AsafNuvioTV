package com.nuvio.tv.ui.screens.player

import android.view.KeyEvent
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
    val value: String? = null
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
    LaunchedEffect(Unit) {
        repeat(4) {
            kotlinx.coroutines.delay(if (it == 0) 420L else 160L)
            // Skip intro and the next-episode card keep the focus they take.
            if (controlsFocused() || !allowed()) return@LaunchedEffect
            val target = if (paused()) progressFocus else playFocus
            if (!runCatching { target.requestFocus() }.getOrDefault(false)) runCatching { playFocus.requestFocus() }
        }
    }
}

/** Focus that comes into the controls from outside (the system's own pick) lands on the timeline when paused, else play. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
internal fun Modifier.designControlsEntry(paused: () -> Boolean, playFocus: FocusRequester, progressFocus: FocusRequester): Modifier =
    focusProperties {
        @Suppress("DEPRECATION")
        enter = { if (paused()) progressFocus else playFocus }
    }.then(Modifier.focusGroup())

/** Focus comes back to the button whose panel was open, as in the app's own player. */
@Composable
internal fun DesignFocusReturn(focus: V2PlayerFocusState, items: List<DesignPlayerItem>, statsFocus: FocusRequester) {
    val requested = focus.requestedControl
    LaunchedEffect(requested, items.map { it.id }) {
        val item = items.firstOrNull { it.id == requested } ?: return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        if (focus.requestedControl == requested) {
            val target = if (item.id == V2PlayerControl.STATS) statsFocus else focus.target(item.id)
            if (runCatching { target.requestFocus() }.getOrDefault(false)) focus.requestedControl = null
        }
    }
}

/** The buttons both designs offer, in the order they show them; the More items join while More is open. */
@Composable
internal fun designPlayerItems(
    uiState: PlayerUiState,
    actions: com.nuvio.tv.ui.v2.player.V2PlayerActions,
    reportCodeVisible: Boolean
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
    val more = if (!uiState.showMoreDialog) emptyList() else buildList {
        add(DesignPlayerItem(V2PlayerControl.ASPECT, stringResource(R.string.cd_aspect_ratio), actions.aspect))
        if (!uiState.isServerStream) add(DesignPlayerItem(V2PlayerControl.EXTERNAL, stringResource(R.string.cd_open_external_player), actions.external))
        add(DesignPlayerItem(V2PlayerControl.ENGINE, stringResource(R.string.cd_switch_player_engine), actions.engine))
        if (uiState.playbackIssueReportsEnabled) add(DesignPlayerItem(V2PlayerControl.REPORT,
            if (reportCodeVisible && uiState.playbackIssueReportId != null) uiState.playbackIssueReportId else stringResource(R.string.player_report_issue),
            actions.report, enabled = !uiState.playbackIssueReportStatus.isReportBusyOrDone))
    }
    return main to more
}
