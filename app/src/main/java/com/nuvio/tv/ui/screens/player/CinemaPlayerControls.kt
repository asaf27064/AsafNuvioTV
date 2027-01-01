package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.ui.v2.player.V2PlayerActions
import com.nuvio.tv.ui.v2.player.V2PlayerControl
import com.nuvio.tv.ui.v2.player.V2PlayerFocusState

/**
 * AsafNuvio "Cinema" player (Asaf, 2026-12-20): the title on top, a red seek bar across the bottom with the time left
 * beside it, the play and 10-second buttons at the start of the row below and the worded buttons after them; a
 * focused button turns white. The seek bar, actions and focus targets are the app's own.
 */
@Composable
internal fun CinemaPlayerControls(
    uiState: PlayerUiState,
    viewModel: PlayerViewModel,
    focus: V2PlayerFocusState,
    playFocus: FocusRequester,
    progressFocus: FocusRequester,
    statsFocus: FocusRequester,
    progressUpFocus: FocusRequester?,
    onSkipAnchorChanged: (Dp) -> Unit,
    actions: V2PlayerActions,
    reportCodeVisible: Boolean,
    playerBadges: List<PlayerBadge> = emptyList(),
    onTitleBlockChanged: (ControlsTitleBlock?) -> Unit = {}
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val hasTimeline = rememberDesignHasTimeline(viewModel)
    val pauseOnTimeline = rememberPauseOnTimeline(uiState, hasTimeline)
    val (main, more) = designPlayerItems(uiState, actions, reportCodeVisible, hasTimeline)
    val moreItem = DesignPlayerItem(V2PlayerControl.MORE, stringResource(R.string.player_more_actions_title), actions.more)
    val infoItem = DesignPlayerItem(V2PlayerControl.STATS, stringResource(R.string.asafnuvio_player_info), actions.stats)
    val buttons = main + more + moreItem + infoItem
    val returnTarget = DesignFocusReturn(focus, buttons, statsFocus)
    // Nothing chosen once the controls settle (a slower box): the timeline when paused, else play.
    var controlsFocused by remember { mutableStateOf(false) }
    DesignSettleFocus({ controlsFocused }, pauseOnTimeline,
        { !(uiState.activeSkipInterval != null && !uiState.skipIntervalDismissed) && uiState.postPlayMode !is PostPlayMode.AutoPlay },
        playFocus, progressFocus)

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(150.dp)
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .78f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp)
            .background(Brush.verticalGradient(0f to Color.Transparent, .45f to Color.Black.copy(alpha = .55f), 1f to Color.Black.copy(alpha = .92f))))

        // The show's name: by default on the side above the bar (as in the app's own player), or on top in the middle.
        val titleTop by com.nuvio.tv.asafnuvio.design.Designs.cinemaTitleTop.collectAsState()
        if (titleTop && uiState.activeSkipInterval == null) CinemaTitleBlock(uiState, playerBadges, centred = true,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 22.dp, start = 140.dp, end = 140.dp)
                .hideUnderSeekThumbnails().reportControlsTitleBlock(onTitleBlockChanged))

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = 22.dp)
            .onFocusChanged { controlsFocused = it.hasFocus }
                .designControlsEntry(pauseOnTimeline, playFocus, progressFocus, returnTarget)) {
            if (!titleTop && uiState.activeSkipInterval == null) CinemaTitleBlock(uiState, playerBadges, centred = false,
                modifier = Modifier.padding(bottom = 14.dp).hideUnderSeekThumbnails().reportControlsTitleBlock(onTitleBlockChanged))
            // Time runs left to right in every language, like the remote's arrows. Live streams have no bar to seek.
            if (hasTimeline) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).onGloballyPositioned { c ->
                        onSkipAnchorChanged(with(density) { (view.height - c.positionInRoot().y).toDp() } + 12.dp)
                    }) {
                        PlayerControlsProgressBarHost(viewModel, progressFocus,
                            upFocusRequester = progressUpFocus ?: FocusRequester.Cancel,
                            downFocusRequester = playFocus, onFocused = actions.interaction, onClick = actions.playPause)
                    }
                    Spacer(Modifier.width(16.dp))
                    CinemaTimeLeft(viewModel)
                }
            }
            Spacer(Modifier.height(10.dp))
            // Play and the jumps sit on the left in every language (under the bar's start); the worded buttons keep
            // the language's order on the right.
            val textDirection = LocalLayoutDirection.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val canPause = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent
                        CinemaRoundButton(if (canPause) Icons.Default.Pause else Icons.Default.PlayArrow,
                            stringResource(if (canPause) R.string.player_pill_pause else R.string.player_pill_play),
                            playFocus, progressFocus, actions, actions.playPause, big = true)
                        if (hasTimeline) {
                            CinemaRoundButton(Icons.Default.Replay10, stringResource(R.string.asafnuvio_player_back10),
                                null, progressFocus, actions, actions.seekBack)
                            CinemaRoundButton(Icons.Default.Forward10, stringResource(R.string.asafnuvio_player_fwd10),
                                null, progressFocus, actions, actions.seekForward)
                        }
                    }
                Spacer(Modifier.width(16.dp))
                // The worded buttons fill the rest at the far edge; with many buttons (or a large UI scale) they scroll
                // rather than squeeze, and focus brings the hidden ones into view.
                Box(Modifier.weight(1f), contentAlignment = androidx.compose.ui.AbsoluteAlignment.CenterRight) {
                CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (uiState.nextEpisode?.hasAired == true &&
                        (uiState.postPlayMode as? PostPlayMode.AutoPlay)?.let { !it.searching && it.countdownSec == null } != false) {
                        CinemaWordButton(Icons.Default.SkipNext, stringResource(R.string.player_pill_next_episode), null,
                            progressFocus, actions, actions.playNext)
                    }
                    // Keyed by id: More opening adds buttons before it, and focus must stay on the same button.
                    buttons.forEach { item -> androidx.compose.runtime.key(item.id) {
                        val requester = if (item.id == V2PlayerControl.STATS) statsFocus else focus.target(item.id)
                        // Worded: the everyday four; the rest are icons, and all are icons while More is open.
                        val iconOnly = uiState.showMoreDialog || item.id !in CINEMA_WORDED
                        CinemaWordButton(item.icon ?: cinemaIcon(item.id), item.label, requester, progressFocus, actions, {
                            if (item.panel) focus.pendingReturn = item.id
                            item.action()
                        }, iconOnly = iconOnly, enabled = item.enabled)
                    } }
                }
                }
                }
            }
            }
        }
    }
}

/** The logo (or the name), the episode line and the badges, centred on top or at the start above the bar. */
@Composable
private fun CinemaTitleBlock(uiState: PlayerUiState, playerBadges: List<PlayerBadge>, centred: Boolean, modifier: Modifier) {
    Column(modifier, horizontalAlignment = if (centred) Alignment.CenterHorizontally else Alignment.Start) {
        val name = uiState.contentName ?: uiState.title
        var logoFailed by remember(uiState.logo) { mutableStateOf(false) }
        if (!uiState.logo.isNullOrBlank() && !logoFailed && !com.nuvio.tv.ui.components.titlesAsText()) {
            coil3.compose.AsyncImage(uiState.logo, name, Modifier.sizeIn(maxWidth = 300.dp, maxHeight = 60.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                alignment = if (centred) Alignment.Center else Alignment.CenterStart,
                onError = { logoFailed = true })
        } else Text(name, color = Color.White, fontSize = if (centred) 19.sp else 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = if (centred) TextAlign.Center else TextAlign.Start)
        // The episode (or the film's year) under the name.
        val designation = if (uiState.currentSeason != null && uiState.currentEpisode != null)
            stringResource(R.string.season_episode_format, uiState.currentSeason, uiState.currentEpisode) else ""
        val episodeTitle = uiState.currentEpisodeTitle?.localizeEpisodeTitle(androidx.compose.ui.platform.LocalContext.current)
        playerSecondaryMetadata(uiState, designation, episodeTitle)?.let { line ->
            com.nuvio.tv.asafnuvio.design.PlayerInfoScaled {
                Text(line, color = Color.White.copy(alpha = .78f), fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = if (centred) TextAlign.Center else TextAlign.Start,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        // The badges under the name, never over it (the clock keeps the top corner).
        if (playerBadges.isNotEmpty()) PlayerBadges(playerBadges, Modifier.padding(top = 8.dp))
    }
}

private val CINEMA_WORDED = setOf(V2PlayerControl.EPISODES, V2PlayerControl.SUBTITLES, V2PlayerControl.AUDIO, V2PlayerControl.SOURCES)

internal fun cinemaIcon(id: V2PlayerControl): ImageVector = when (id) {
    V2PlayerControl.EPISODES -> Icons.Default.VideoLibrary
    V2PlayerControl.SUBTITLES -> Icons.Default.Subtitles
    V2PlayerControl.AUDIO -> Icons.Default.GraphicEq
    V2PlayerControl.SOURCES -> Icons.Default.Cloud
    V2PlayerControl.CHAPTERS -> Icons.Default.Bookmarks
    V2PlayerControl.DISC_TITLES -> Icons.Default.Album
    V2PlayerControl.SPEED -> Icons.Default.Speed
    V2PlayerControl.ASPECT -> Icons.Default.AspectRatio
    V2PlayerControl.SLEEP -> Icons.Default.Bedtime
    V2PlayerControl.EXTERNAL -> Icons.AutoMirrored.Filled.OpenInNew
    V2PlayerControl.ENGINE -> Icons.Default.SwapHoriz
    V2PlayerControl.REPORT -> Icons.Default.BugReport
    V2PlayerControl.STATS, V2PlayerControl.INFO -> Icons.Default.Info
    else -> Icons.Default.MoreHoriz
}

@Composable
private fun CinemaTimeLeft(viewModel: PlayerViewModel) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    val shown = if (ScrubGlide.active) ScrubGlide.positionMs else timeline.currentPosition
    val left = (timeline.duration - shown).coerceAtLeast(0L)
    com.nuvio.tv.asafnuvio.design.PlayerInfoScaled {
        Text("-" + formatSeekTime(left), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.widthIn(min = 64.dp), textAlign = TextAlign.End)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CinemaRoundButton(icon: ImageVector, label: String, requester: FocusRequester?, progress: FocusRequester,
    actions: V2PlayerActions, onClick: () -> Unit, big: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val size = if (big) 46.dp else 40.dp
    Button(onClick, modifier = Modifier.size(size).designPlayerKeys(requester, progress, actions.hide)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) actions.interaction() }
        .semantics { contentDescription = label },
        scale = ButtonDefaults.scale(focusedScale = 1.06f), shape = ButtonDefaults.shape(CircleShape),
        colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.White,
            contentColor = Color.White, focusedContentColor = Color.Black),
        contentPadding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (big) 30.dp else 26.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CinemaWordButton(icon: ImageVector, label: String, requester: FocusRequester?, progress: FocusRequester,
    actions: V2PlayerActions, onClick: () -> Unit, iconOnly: Boolean = false, enabled: Boolean = true) {
    Button(onClick, enabled = enabled, modifier = Modifier.height(38.dp).designPlayerKeys(requester, progress, actions.hide)
        .onFocusChanged { if (it.isFocused) actions.interaction() }
        .semantics { contentDescription = label },
        scale = ButtonDefaults.scale(focusedScale = 1f), shape = ButtonDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ButtonDefaults.colors(containerColor = Color.Transparent, focusedContainerColor = Color.White,
            contentColor = Color.White.copy(alpha = .9f), focusedContentColor = Color.Black,
            disabledContainerColor = Color.Transparent, disabledContentColor = Color.White.copy(alpha = .4f)),
        contentPadding = PaddingValues(horizontal = if (iconOnly) 9.dp else 12.dp)) {
        Icon(icon, null, Modifier.size(21.dp))
        if (!iconOnly) {
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
        }
    }
}
