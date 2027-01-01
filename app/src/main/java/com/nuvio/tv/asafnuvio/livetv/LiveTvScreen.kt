package com.nuvio.tv.asafnuvio.livetv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.EmptyScreenState
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.v2.appearance.LocalV2Appearance
import com.nuvio.tv.ui.v2.appearance.V2Atmosphere
import com.nuvio.tv.ui.v2.components.GlassRole
import com.nuvio.tv.ui.v2.components.nuvioGlass
import com.nuvio.tv.ui.v2.components.nuvioRemoteClick
import com.nuvio.tv.ui.v2.components.nuvioV2Focus
import com.nuvio.tv.ui.v2.components.sidebarPageContent
import kotlinx.coroutines.delay

@Composable
fun LiveTvScreen(
    viewModel: LiveTvViewModel = hiltViewModel(),
    onPlay: (String) -> Unit
) {
    val state by viewModel.state.collectAsState()
    val v2 = LocalV2Appearance.current
    var minute by remember { mutableIntStateOf(LiveSchedule.minuteNow()) }
    val grid = rememberLazyGridState()
    val landing = remember { FocusRequester() }
    val lists = remember { FocusRequester() }
    // True while the page itself moves the focus to a channel.
    val jumping = remember { booleanArrayOf(false) }
    var landed by remember { mutableStateOf(false) }
    val channels = state.channels
    // Where the page opens, and where it returns to after the player: the channel watched last.
    val landOn = remember(channels == null, state.tab?.key) {
        channels?.let { list -> viewModel.last().let { last -> list.firstOrNull { it.id == last } ?: list.firstOrNull() }?.id }
    }

    LaunchedEffect(Unit) {
        viewModel.refresh()
        while (true) {
            delay(30_000L)
            minute = LiveSchedule.minuteNow()
        }
    }
    LaunchedEffect(landOn) {
        if (landed || landOn == null || channels == null) return@LaunchedEffect
        landed = true
        val at = channels.indexOfFirst { it.id == landOn }
        if (at > 0) grid.scrollToItem(at)
        jumping[0] = true
        try { landing.requestFocusAfterFrames() } finally { jumping[0] = false }
    }
    BackHandler(enabled = state.opening != null) { viewModel.cancelOpening() }

    Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background)) {
        if (v2 != null) {
            V2Atmosphere(background = v2.settingsBackground)
            // The page is read, not looked at: the pictures behind it stay a hint.
            Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background.copy(alpha = .62f)))
        }
        Column(
            Modifier
                .sidebarPageContent()
                .fillMaxSize()
                // Down from the menu reaches the lists; the channels are one more press away.
                .focusProperties { onEnter = { if (!jumping[0]) runCatching { lists.requestFocus() } } }
                .focusGroup()
                .padding(top = NuvioTheme.spacing.xl)
        ) {
            Text(
                text = stringResource(R.string.asafnuvio_live),
                style = MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xxxl)
            )
            Spacer(Modifier.height(NuvioTheme.spacing.sm))
            val tab = state.tab
            if (state.tabs.size > 1) LivePills(
                options = state.tabs.map { it.source to it.catalog.name },
                chosen = tab?.source,
                requester = lists,
                onChoose = { source -> state.tabs.firstOrNull { it.source == source }?.let(viewModel::choose) }
            )
            if (tab != null && tab.groups.isNotEmpty()) LivePills(
                options = listOf("" to stringResource(R.string.asafnuvio_live_all)) + tab.groups.map { it to it },
                chosen = tab.genre.orEmpty(),
                requester = lists.takeIf { state.tabs.size == 1 },
                onChoose = { group -> viewModel.choose(tab.copy(genre = group.ifEmpty { null })) }
            )
            when {
                channels == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
                channels.isEmpty() -> EmptyScreenState(title = stringResource(R.string.asafnuvio_live_none))
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = grid,
                    contentPadding = PaddingValues(
                        start = NuvioTheme.spacing.xxxl, end = NuvioTheme.spacing.xxxl,
                        top = NuvioTheme.spacing.sm, bottom = NuvioTheme.spacing.xxxl
                    ),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(channels, key = { it.id }) { channel ->
                        LiveSurface(
                            selected = false,
                            shape = RoundedCornerShape(14.dp),
                            onClick = { viewModel.play(channel, onPlay) },
                            modifier = if (channel.id == landOn) Modifier.focusRequester(landing) else Modifier
                        ) {
                            LiveChannelLine(
                                channel = channel,
                                minute = minute,
                                note = when (channel.id) {
                                    state.opening -> stringResource(R.string.asafnuvio_live_opening)
                                    state.failed -> stringResource(R.string.asafnuvio_live_failed)
                                    else -> null
                                },
                                modifier = Modifier.fillMaxWidth().height(92.dp).padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LivePills(options: List<Pair<String, String>>, chosen: String?, requester: FocusRequester?, onChoose: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.xxxl, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        items(options, key = { it.first }) { (id, name) ->
            LiveSurface(
                selected = id == chosen, shape = RoundedCornerShape(12.dp), onClick = { onChoose(id) },
                modifier = if (requester != null && id == chosen) Modifier.focusRequester(requester) else Modifier
            ) { bright ->
                Text(
                    text = name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (bright) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

/** A button of the page, in Arc's glass look or in the original one. */
@Composable
private fun LiveSurface(
    selected: Boolean,
    shape: Shape,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (bright: Boolean) -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val look = if (LocalV2Appearance.current != null) {
        Modifier.nuvioV2Focus(focused, shape, stationary = true).nuvioGlass(GlassRole.CONTROL, selected, shape)
    } else {
        Modifier
            .clip(shape)
            .background(if (focused || selected) NuvioTheme.colors.FocusBackground else NuvioTheme.colors.BackgroundCard)
            .border(2.dp, if (focused) NuvioTheme.colors.FocusRing else Color.Transparent, shape)
    }
    Box(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .then(look)
            .nuvioRemoteClick(onClick)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) { content(focused || selected) }
}

/** The channel's picture, its name, and what is on now and next when the add-on says. */
@Composable
internal fun LiveChannelLine(channel: LiveChannel, minute: Int, modifier: Modifier = Modifier, number: Int? = null, note: String? = null, art: Dp = 76.dp) {
    val onAir = remember(channel.description, minute) { LiveSchedule.onAir(LiveSchedule.slots(channel.description), minute) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AsyncImage(
            model = channel.card,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            // Dark and white logos without a background of their own both show on this grey.
            modifier = Modifier.size(art).clip(RoundedCornerShape(10.dp)).background(Color(0xFF66738A))
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = if (number != null) "$number · ${channel.name}" else channel.name,
                style = MaterialTheme.typography.titleSmall,
                color = NuvioTheme.colors.TextPrimary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val now = note ?: onAir.now?.title ?: channel.group
            if (!now.isNullOrBlank()) Text(
                text = now,
                style = MaterialTheme.typography.bodySmall,
                color = NuvioTheme.colors.TextPrimary.copy(alpha = .85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (note == null) onAir.part?.let { part ->
                Spacer(Modifier.height(5.dp))
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .18f))) {
                    Box(Modifier.fillMaxWidth(part.coerceIn(0f, 1f)).height(3.dp).background(NuvioTheme.colors.Secondary))
                }
                Spacer(Modifier.height(4.dp))
            }
            if (note == null) onAir.next.firstOrNull()?.let { next ->
                Text(
                    text = "${next.clock}  ${next.title}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NuvioTheme.colors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Over the player while the channel changes. */
@Composable
fun LiveZapBanner(modifier: Modifier = Modifier) {
    val banner by LiveZap.banner.collectAsState()
    val shown = banner ?: return
    Box(
        modifier
            .padding(40.dp)
            .widthIn(max = 440.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black.copy(alpha = .78f))
    ) {
        LiveChannelLine(
            channel = shown.channel,
            minute = LiveSchedule.minuteNow(),
            number = shown.number,
            note = if (shown.failed) stringResource(R.string.asafnuvio_live_failed) else null,
            modifier = Modifier.width(440.dp).padding(12.dp)
        )
    }
}
