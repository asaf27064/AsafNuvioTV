package com.nuvio.tv.asafnuvio

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.FilterChip
import androidx.tv.material3.FilterChipDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.settingsPickerRow
import com.nuvio.tv.ui.screens.settings.settingsPickerRowBorder
import com.nuvio.tv.ui.screens.settings.settingsPickerRowColors
import com.nuvio.tv.ui.screens.settings.settingsPickerText
import com.nuvio.tv.ui.screens.stream.StreamScreenViewModel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.v2.appearance.LocalV2Appearance
import com.nuvio.tv.ui.v2.components.LocalFilterPillOnPill
import com.nuvio.tv.ui.v2.components.NuvioFilterPill

/**
 * The bar above the addon chips on the sources page: the sort in use, the filters, and "best for this screen".
 * Reached with Up from the chips; the first focus on the page stays on the first source, as before.
 */
@Composable
internal fun SourceSortBar(
    viewModel: StreamScreenViewModel,
    best: Pair<Stream, String>?,
    onPlay: (Stream) -> Unit,
    onChanged: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by viewModel.sourceView.state.collectAsState()
    var dialogOpen by remember { mutableStateOf(false) }

    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)
    ) {
        item(key = "sort") {
            SourcePill(
                icon = Icons.AutoMirrored.Filled.Sort,
                text = stringResource(sortLabel(state.sort)),
                selected = state.sort != SourceSort.BUILD_ORDER,
                onClick = { dialogOpen = true }
            )
        }
        item(key = "filter") {
            SourcePill(
                icon = Icons.Default.FilterList,
                text = if (state.filters.active) stringResource(R.string.asafnuvio_sources_filter_count, state.filters.count)
                    else stringResource(R.string.asafnuvio_sources_filter),
                selected = state.filters.active,
                onClick = { dialogOpen = true }
            )
        }
        val pick = best
        if (pick != null) {
            item(key = "best") {
                SourcePill(
                    icon = Icons.Default.PlayArrow,
                    text = if (pick.second.isNotBlank()) stringResource(R.string.asafnuvio_sources_best_with, pick.second)
                        else stringResource(R.string.asafnuvio_sources_best),
                    selected = false,
                    onClick = { onPlay(pick.first) }
                )
            }
        }
        if (state.filters.active && state.total > 0) {
            item(key = "count") {
                Text(
                    text = stringResource(R.string.asafnuvio_sources_shown, state.shown, state.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }
    }

    if (dialogOpen) {
        val before = remember { state.sort to state.filters }
        SourceSortDialog(viewModel = viewModel, onDismiss = {
            dialogOpen = false
            val after = viewModel.sourceView.state.value.let { it.sort to it.filters }
            if (after != before) onChanged()
        })
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SourcePill(icon: ImageVector, text: String, selected: Boolean, onClick: () -> Unit) {
    if (LocalV2Appearance.current != null) {
        NuvioFilterPill(onClick = onClick, selected = selected) {
            val tint = if (LocalFilterPillOnPill.current) com.nuvio.tv.ui.v2.appearance.PureBlackLook.PillText
                else NuvioTheme.colors.TextPrimary
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
            Text(text, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        return
    }
    var focused by remember { mutableStateOf(false) }
    val content = if (focused) com.nuvio.tv.ui.v2.components.arcControlFocusContent(NuvioTheme.colors.OnSecondary)
        else if (selected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
        colors = FilterChipDefaults.colors(
            containerColor = com.nuvio.tv.ui.v2.components.arcControlRestFill(NuvioTheme.colors.BackgroundCard),
            focusedContainerColor = com.nuvio.tv.ui.v2.components.arcControlFocusFill(NuvioTheme.colors.Secondary),
            selectedContainerColor = com.nuvio.tv.ui.v2.components.arcControlRestFill(NuvioTheme.colors.BackgroundCard),
            focusedSelectedContainerColor = com.nuvio.tv.ui.v2.components.arcControlFocusFill(NuvioTheme.colors.Secondary),
            contentColor = content,
            focusedContentColor = content,
            selectedContentColor = content,
            focusedSelectedContentColor = content
        ),
        border = FilterChipDefaults.border(
            border = Border(
                border = BorderStroke(NuvioTheme.spacing.hairline, com.nuvio.tv.ui.v2.components.arcControlLine(NuvioTheme.colors.Border)),
                shape = RoundedCornerShape(20.dp)
            ),
            focusedBorder = Border(border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), shape = RoundedCornerShape(20.dp)),
            selectedBorder = Border(
                border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.Secondary),
                shape = RoundedCornerShape(20.dp)
            ),
            focusedSelectedBorder = Border(border = NuvioTheme.focusRing.border(NuvioTheme.spacing.xxs), shape = RoundedCornerShape(20.dp))
        ),
        shape = FilterChipDefaults.shape(shape = RoundedCornerShape(20.dp)),
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content) }
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = content, maxLines = 1)
    }
}

@Composable
private fun SourceSortDialog(viewModel: StreamScreenViewModel, onDismiss: () -> Unit) {
    val state by viewModel.sourceView.state.collectAsState()
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.requestFocusAfterFrames() }
    val f = state.filters

    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.asafnuvio_sources_dialog_title),
        width = 560.dp,
        suppressFirstKeyUp = false
    ) {
        Box(modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                contentPadding = PaddingValues(vertical = NuvioTheme.spacing.sm)
            ) {
                item(key = "h-sort") { Header(R.string.asafnuvio_sources_section_sort) }
                SourceSort.entries.forEach { sort ->
                    item(key = "sort-${sort.name}") {
                        PickRow(
                            title = stringResource(sortLabel(sort)),
                            description = stringResource(sortDescription(sort)),
                            checked = state.sort == sort,
                            modifier = if (state.sort == sort) Modifier.focusRequester(firstFocus) else Modifier,
                            onClick = { viewModel.setSourceSort(sort) }
                        )
                    }
                }
                item(key = "h-res") { Header(R.string.asafnuvio_sources_section_resolution) }
                ResBucket.entries.forEach { bucket ->
                    item(key = "res-${bucket.name}") {
                        PickRow(
                            title = stringResource(resLabel(bucket)),
                            checked = bucket in f.resolutions,
                            onClick = { viewModel.setSourceFilters(f.copy(resolutions = f.resolutions.toggle(bucket))) }
                        )
                    }
                }
                item(key = "h-hdr") { Header(R.string.asafnuvio_sources_section_hdr) }
                HdrBucket.entries.forEach { bucket ->
                    item(key = "hdr-${bucket.name}") {
                        PickRow(
                            title = stringResource(hdrLabel(bucket)),
                            checked = bucket in f.hdr,
                            onClick = { viewModel.setSourceFilters(f.copy(hdr = f.hdr.toggle(bucket))) }
                        )
                    }
                }
                item(key = "h-size") { Header(R.string.asafnuvio_sources_section_size) }
                (listOf<Int?>(null) + SourceFilters.SIZE_STEPS).forEach { gb ->
                    item(key = "size-${gb ?: 0}") {
                        PickRow(
                            title = if (gb == null) stringResource(R.string.asafnuvio_sources_size_any)
                                else stringResource(R.string.asafnuvio_sources_size_under, gb),
                            checked = f.maxSizeGb == gb,
                            onClick = { viewModel.setSourceFilters(f.copy(maxSizeGb = gb)) }
                        )
                    }
                }
                item(key = "h-more") { Header(R.string.asafnuvio_sources_section_more) }
                item(key = "low") {
                    PickRow(
                        title = stringResource(R.string.asafnuvio_sources_hide_low),
                        description = stringResource(R.string.asafnuvio_sources_hide_low_sub),
                        checked = f.hideLowQuality,
                        onClick = { viewModel.setSourceFilters(f.copy(hideLowQuality = !f.hideLowQuality)) }
                    )
                }
                item(key = "remember") {
                    PickRow(
                        title = stringResource(R.string.asafnuvio_sources_remember),
                        description = stringResource(R.string.asafnuvio_sources_remember_sub),
                        checked = state.rememberForAll,
                        onClick = { viewModel.setSourceRememberForAll(!state.rememberForAll) }
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.End)
        ) {
            SettingsDialogActionButton(
                text = stringResource(R.string.asafnuvio_sources_reset),
                onClick = { viewModel.resetSourceView() }
            )
            SettingsDialogActionButton(
                text = stringResource(R.string.asafnuvio_sources_show, state.shown),
                onClick = onDismiss,
                primary = true
            )
        }
    }
}

@Composable
private fun Header(text: Int) {
    Text(
        text = stringResource(text),
        style = MaterialTheme.typography.labelMedium,
        color = NuvioTheme.colors.TextSecondary,
        modifier = Modifier.padding(top = NuvioTheme.spacing.sm, start = NuvioTheme.spacing.xs, end = NuvioTheme.spacing.xs)
    )
}

@Composable
private fun PickRow(
    title: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null
) {
    var focused by remember { mutableStateOf(false) }
    val titleColor = if (checked) NuvioTheme.colors.Secondary else NuvioTheme.colors.TextPrimary
    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .settingsPickerRow(focused, checked)
            .semantics {
                role = Role.Checkbox
                selected = checked
            },
        colors = settingsPickerRowColors(checked),
        border = settingsPickerRowBorder(),
        shape = CardDefaults.shape(RoundedCornerShape(10.dp)),
        scale = CardDefaults.scale(focusedScale = 1f)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = settingsPickerText(titleColor, focused), style = MaterialTheme.typography.bodyLarge)
                if (!description.isNullOrBlank()) {
                    Text(description, color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (checked) {
                Spacer(modifier = Modifier.width(NuvioTheme.spacing.md))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = if (focused) com.nuvio.tv.ui.v2.components.arcControlFocusContent(NuvioTheme.colors.Secondary)
                        else NuvioTheme.colors.Secondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun <T> Set<T>.toggle(item: T): Set<T> = if (item in this) this - item else this + item

private fun sortLabel(sort: SourceSort): Int = when (sort) {
    SourceSort.BUILD_ORDER -> R.string.asafnuvio_sources_sort_build
    SourceSort.BEST_MATCH -> R.string.asafnuvio_sources_sort_match
    SourceSort.BEST_QUALITY -> R.string.asafnuvio_sources_sort_best
    SourceSort.RESOLUTION_THEN_SIZE -> R.string.asafnuvio_sources_sort_resolution
    SourceSort.LARGEST -> R.string.asafnuvio_sources_sort_largest
    SourceSort.SMALLEST -> R.string.asafnuvio_sources_sort_smallest
}

private fun sortDescription(sort: SourceSort): Int = when (sort) {
    SourceSort.BUILD_ORDER -> R.string.asafnuvio_sources_sort_build_sub
    SourceSort.BEST_MATCH -> R.string.asafnuvio_sources_sort_match_sub
    SourceSort.BEST_QUALITY -> R.string.asafnuvio_sources_sort_best_sub
    SourceSort.RESOLUTION_THEN_SIZE -> R.string.asafnuvio_sources_sort_resolution_sub
    SourceSort.LARGEST -> R.string.asafnuvio_sources_sort_largest_sub
    SourceSort.SMALLEST -> R.string.asafnuvio_sources_sort_smallest_sub
}

private fun resLabel(bucket: ResBucket): Int = when (bucket) {
    ResBucket.UHD -> R.string.asafnuvio_sources_res_4k
    ResBucket.FHD -> R.string.asafnuvio_sources_res_1080
    ResBucket.HD_OR_LOWER -> R.string.asafnuvio_sources_res_720
}

private fun hdrLabel(bucket: HdrBucket): Int = when (bucket) {
    HdrBucket.DV -> R.string.asafnuvio_sources_hdr_dv
    HdrBucket.HDR -> R.string.asafnuvio_sources_hdr_hdr
    HdrBucket.SDR -> R.string.asafnuvio_sources_hdr_sdr
}

/** The link "best for this screen" plays, marked on its card in the list, as the phone marks its best match. */
@Composable
internal fun BestMark(focused: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    val content = if (focused) com.nuvio.tv.ui.v2.components.arcControlFocusContent(accent) else accent
    Row(
        modifier = Modifier
            .background(accent.copy(alpha = if (focused) 0.28f else 0.16f), RoundedCornerShape(50))
            .border(NuvioTheme.spacing.hairline, accent.copy(alpha = 0.55f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(14.dp), tint = content)
        Text(
            text = stringResource(R.string.asafnuvio_sources_best),
            style = MaterialTheme.typography.labelMedium,
            color = content,
            maxLines = 1
        )
    }
}

/** The player's narrow source lists: only the star of [BestMark], no text. */
@Composable
internal fun BestStar(focused: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    val tint = if (focused) com.nuvio.tv.ui.v2.components.arcControlFocusContent(accent) else accent
    Icon(
        Icons.Default.Star,
        contentDescription = stringResource(R.string.asafnuvio_sources_best),
        modifier = Modifier.padding(horizontal = 6.dp).size(18.dp),
        tint = tint
    )
}

/** Settings ← Playback: the sort and filter bar on the sources page. Off, the page is Arc's own, in the build's order. */
@Composable
internal fun SourceSortSettingRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var on by remember { mutableStateOf(SourceView.isEnabled(context)) }
    com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
        title = stringResource(R.string.asafnuvio_sources_setting),
        subtitle = stringResource(R.string.asafnuvio_sources_setting_sub),
        checked = on,
        onToggle = {
            on = !on
            SourceView.setEnabled(context, on)
        }
    )
}
