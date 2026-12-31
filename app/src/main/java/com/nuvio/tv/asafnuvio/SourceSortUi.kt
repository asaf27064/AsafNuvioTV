package com.nuvio.tv.asafnuvio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * AsafNuvio TV: our sort and filter bar on the sources page was retired on 2026-12-22 (Asaf chose Arc's Stream choice,
 * which does the same and more). What is left: the tag on the sources page's card and the small star in the player's
 * lists, both on the link PlayBestForScreen picks (the one Arc's "Play the best for this TV" row plays).
 */

/** The sources page: "הטוב ביותר למסך" on the card of the link the row plays, a full pill as on the phone (Asaf, 2026-12-31). */
@Composable
internal fun BestMark() {
    val accent = NuvioTheme.colors.Secondary
    Text(
        text = stringResource(R.string.asafnuvio_sources_best),
        modifier = Modifier
            .background(accent, RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        // A theme with a pale accent gets dark words.
        color = if (accent.luminance() > 0.6f) Color.Black else Color.White,
        maxLines = 1
    )
}

/** The player's narrow source lists: a star, no text. */
@Composable
internal fun BestStar(focused: Boolean) {
    val accent = NuvioTheme.colors.Secondary
    // As the row's own words: white on the highlight of the Arc looks, dark on the Original look's white row.
    val tint = when {
        !focused -> accent
        com.nuvio.tv.ui.v2.appearance.LocalV2Appearance.current != null -> Color.White
        else -> com.nuvio.tv.ui.v2.components.arcControlFocusContent(accent)
    }
    Icon(
        Icons.Default.Star,
        contentDescription = stringResource(R.string.asafnuvio_sources_best),
        modifier = Modifier.padding(horizontal = 6.dp).size(18.dp),
        tint = tint
    )
}
