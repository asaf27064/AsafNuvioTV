package com.nuvio.tv.asafnuvio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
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
 * which does the same and more). What is left: the tag on the sources page's card and the small star in the player's
 * lists, both on the link PlayBestForScreen picks (the one Arc's "Play the best for this TV" row plays).
 */

/** The sources page: "★ הכי טוב למסך הזה" on the card of the link the row plays (Asaf, 2026-12-22: the tag back). */
@Composable
internal fun BestMark(focused: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    // The card keeps its light text under the highlight in Pure Black too: no pale pill there, so no dark words.
    val content = when {
        !focused -> accent
        com.nuvio.tv.ui.v2.components.arcLook() == com.nuvio.tv.ui.v2.components.ArcLook.PURE_BLACK -> NuvioTheme.colors.TextPrimary
        else -> com.nuvio.tv.ui.v2.components.arcControlFocusContent(accent)
    }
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

/** The player's narrow source lists: a star, no text. */
@Composable
internal fun BestStar(focused: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    // As the row's own words: white on the highlight of the Arc looks, dark on the Original look's white row.
    val tint = when {
        !focused -> accent
        com.nuvio.tv.ui.v2.appearance.LocalV2Appearance.current != null -> androidx.compose.ui.graphics.Color.White
        else -> com.nuvio.tv.ui.v2.components.arcControlFocusContent(accent)
    }
    Icon(
        Icons.Default.Star,
        contentDescription = stringResource(R.string.asafnuvio_sources_best),
        modifier = Modifier.padding(horizontal = 6.dp).size(18.dp),
        tint = tint
    )
}
