package com.nuvio.tv.asafnuvio

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * AsafNuvio TV: our sort and filter bar on the sources page was retired on 2026-12-22 (Asaf chose Arc's Stream choice,
 * which does the same and more). Only the small star the player's source lists can draw is left; nothing marks a link
 * with it now (PlayerBestSource.bestSourceKey is off).
 */

/** The player's narrow source lists: a star, no text. */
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
