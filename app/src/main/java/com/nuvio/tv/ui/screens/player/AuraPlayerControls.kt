package com.nuvio.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import com.nuvio.tv.ui.v2.player.V2PlayerActions
import com.nuvio.tv.ui.v2.player.V2PlayerControl
import com.nuvio.tv.ui.v2.player.V2PlayerFocusState

private val AuraPanel = Color(0xE80C0E14)
private val AuraBlue = Color(0xFF38A8FF)
private val AuraViolet = Color(0xFF7B6CFF)

/**
 * AsafNuvio "Aura" player (Asaf, 2026-12-20): one floating panel at the bottom. On top the time, the seek bar and the
 * time left; below it the play buttons, the title, and buttons that say what is chosen now (the subtitle and audio
 * language). Solid, no blur, so slow boxes pay nothing for it.
 */
@Composable
internal fun AuraPlayerControls(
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
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(320.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .66f)))))
        if (playerBadges.isNotEmpty()) PlayerBadges(playerBadges, Modifier.align(Alignment.TopStart).padding(top = 24.dp, start = 40.dp))

        Column(Modifier.align(Alignment.BottomCenter).padding(start = 36.dp, end = 36.dp, bottom = 22.dp).fillMaxWidth()) {
        // The show above the panel at the start: its logo (or name) at a size that reads, and the episode under it.
        if (uiState.activeSkipInterval == null) AuraTitle(uiState,
            Modifier.padding(start = 10.dp, bottom = 12.dp).hideUnderSeekThumbnails().reportControlsTitleBlock(onTitleBlockChanged))
        Column(
            Modifier.fillMaxWidth()
                .onFocusChanged { controlsFocused = it.hasFocus }
                .designControlsEntry(pauseOnTimeline, playFocus, progressFocus, returnTarget)
                .clip(RoundedCornerShape(22.dp)).background(AuraPanel)
                .border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(22.dp))
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp)
        ) {
            // Live streams have no bar to seek. The times read the position on their own, so the row does not
            // recompose with every tick.
            if (hasTimeline) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    AuraTime(viewModel, remaining = false, Modifier.widthIn(min = 58.dp))
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f).onGloballyPositioned { c ->
                        onSkipAnchorChanged(with(density) { (view.height - c.positionInRoot().y).toDp() } + 12.dp)
                    }) {
                        PlayerControlsProgressBarHost(viewModel, progressFocus,
                            upFocusRequester = progressUpFocus ?: FocusRequester.Cancel,
                            downFocusRequester = playFocus, onFocused = actions.interaction, onClick = actions.playPause)
                    }
                    Spacer(Modifier.width(12.dp))
                    AuraTime(viewModel, remaining = true)
                }
            }
            Spacer(Modifier.height(10.dp))
            }
            // The play buttons on the left in every language, under the bar's start; who and the chips keep the
            // language's order.
            val textDirection = LocalLayoutDirection.current
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hasTimeline) AuraRound(Icons.Default.Replay10, stringResource(R.string.asafnuvio_player_back10),
                            null, progressFocus, actions, actions.seekBack)
                        val canPause = uiState.isPlaying || uiState.isExoBufferingWithPlayIntent
                        AuraRound(if (canPause) Icons.Default.Pause else Icons.Default.PlayArrow,
                            stringResource(if (canPause) R.string.player_pill_pause else R.string.player_pill_play),
                            playFocus, progressFocus, actions, actions.playPause, big = true)
                        if (hasTimeline) AuraRound(Icons.Default.Forward10, stringResource(R.string.asafnuvio_player_fwd10),
                            null, progressFocus, actions, actions.seekForward)
                        if (uiState.nextEpisode?.hasAired == true &&
                            (uiState.postPlayMode as? PostPlayMode.AutoPlay)?.let { !it.searching && it.countdownSec == null } != false) {
                            AuraRound(Icons.Default.SkipNext, stringResource(R.string.player_pill_next_episode),
                                null, progressFocus, actions, actions.playNext)
                        }
                    }
                Spacer(Modifier.width(16.dp))
                // What is chosen now, and the rest: at the far edge, scrolling rather than squeezing when there are many.
                Box(Modifier.weight(1f), contentAlignment = androidx.compose.ui.AbsoluteAlignment.CenterRight) {
                CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Keyed by id: More opening adds chips before it, and focus must stay on the same chip.
                    buttons.forEach { item -> androidx.compose.runtime.key(item.id) {
                        val requester = if (item.id == V2PlayerControl.STATS) statsFocus else focus.target(item.id)
                        val worded = !uiState.showMoreDialog && item.id in AURA_WORDED
                        AuraChip(item.icon ?: cinemaIcon(item.id), item.label, if (worded) (item.value ?: item.label) else null,
                            requester, progressFocus, actions, enabled = item.enabled) {
                            if (item.panel) focus.pendingReturn = item.id
                            item.action()
                        }
                    } }
                }
                }
                }
            }
            }
        }
        }
    }
}

/** The logo (or the name) and the episode line, drawn over the picture above the panel. */
@Composable
private fun AuraTitle(uiState: PlayerUiState, modifier: Modifier) {
    Column(modifier) {
        val name = uiState.contentName ?: uiState.title
        var logoFailed by remember(uiState.logo) { mutableStateOf(false) }
        if (!uiState.logo.isNullOrBlank() && !logoFailed && !com.nuvio.tv.ui.components.titlesAsText()) {
            AsyncImage(uiState.logo, name, Modifier.sizeIn(maxWidth = 320.dp, maxHeight = 64.dp),
                contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, onError = { logoFailed = true })
        } else Text(name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val designation = if (uiState.currentSeason != null && uiState.currentEpisode != null)
            stringResource(R.string.season_episode_format, uiState.currentSeason, uiState.currentEpisode) else ""
        val episodeTitle = uiState.currentEpisodeTitle?.localizeEpisodeTitle(androidx.compose.ui.platform.LocalContext.current)
        playerSecondaryMetadata(uiState, designation, episodeTitle)?.let { line ->
            com.nuvio.tv.asafnuvio.design.PlayerInfoScaled {
                Text(line, color = Color.White.copy(alpha = .85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

private val AURA_WORDED = setOf(V2PlayerControl.SUBTITLES, V2PlayerControl.AUDIO)

/** The position, or the time left, read here alone so only this text redraws as the film plays. */
@Composable
private fun AuraTime(viewModel: PlayerViewModel, remaining: Boolean, modifier: Modifier = Modifier) {
    val timeline by viewModel.playbackTimeline.collectAsState()
    val shown = if (ScrubGlide.active) ScrubGlide.positionMs else timeline.currentPosition
    val text = if (remaining) "-" + formatSeekTime((timeline.duration - shown).coerceAtLeast(0L)) else formatSeekTime(shown)
    Box(modifier) {
        com.nuvio.tv.asafnuvio.design.PlayerInfoScaled {
            Text(text, color = Color.White.copy(alpha = .88f), fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AuraRound(icon: ImageVector, label: String, requester: FocusRequester?, progress: FocusRequester,
    actions: V2PlayerActions, onClick: () -> Unit, big: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val size = if (big) 48.dp else 38.dp
    Button(onClick, modifier = Modifier.size(size).designPlayerKeys(requester, progress, actions.hide)
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) actions.interaction() }
        .then(if (focused) Modifier.drawBehind {
            // A soft blue-violet light behind the focused button (two circles, no blur).
            drawCircle(Brush.radialGradient(listOf(AuraViolet.copy(alpha = .45f), Color.Transparent)), radius = this.size.minDimension * .95f)
        } else Modifier)
        .semantics { contentDescription = label },
        scale = ButtonDefaults.scale(focusedScale = 1.08f), shape = ButtonDefaults.shape(CircleShape),
        colors = ButtonDefaults.colors(
            containerColor = if (big) Color.White else Color.White.copy(alpha = .08f),
            focusedContainerColor = Color.White,
            contentColor = if (big) Color(0xFF0B0D12) else Color.White,
            focusedContentColor = Color(0xFF0B0D12)),
        contentPadding = PaddingValues(0.dp)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(if (big) 30.dp else 22.dp))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AuraChip(icon: ImageVector, label: String, words: String?, requester: FocusRequester?, progress: FocusRequester,
    actions: V2PlayerActions, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, enabled = enabled, modifier = Modifier.height(34.dp).designPlayerKeys(requester, progress, actions.hide)
        .onFocusChanged { if (it.isFocused) actions.interaction() }
        .semantics { contentDescription = if (words != null && words != label) "$label: $words" else label },
        scale = ButtonDefaults.scale(focusedScale = 1.05f), shape = ButtonDefaults.shape(RoundedCornerShape(17.dp)),
        border = ButtonDefaults.border(border = androidx.tv.material3.Border(
            androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = .10f)), shape = RoundedCornerShape(17.dp))),
        colors = ButtonDefaults.colors(containerColor = Color.White.copy(alpha = .07f), focusedContainerColor = Color.White,
            contentColor = Color.White.copy(alpha = .92f), focusedContentColor = Color(0xFF0B0D12),
            disabledContainerColor = Color.White.copy(alpha = .04f), disabledContentColor = Color.White.copy(alpha = .4f)),
        contentPadding = PaddingValues(horizontal = if (words == null) 8.dp else 12.dp)) {
        Icon(icon, null, Modifier.size(18.dp))
        if (words != null) {
            Spacer(Modifier.width(6.dp))
            Text(words, style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
        }
    }
}
