package com.nuvio.tv.asafnuvio.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R

/*
 * AsafNuvio Cinema on Home: the billboard's buttons and the "Top 10" row (Asaf, 2026-12-21: "תוסיף כל מה שצריך").
 */

/** The key of the row Cinema shows as "Top 10" (its first catalog row, when that is a chart), or null. */
val LocalCinemaTop10RowKey = staticCompositionLocalOf<String?> { null }

private val CHART = Regex("(?:^|[._-])(?:trending|top10|charts?|most[._-]?watched|most[._-]?popular)(?:[._-]|$)|^top$|^tmdb\\.top$", RegexOption.IGNORE_CASE)

/** Only what people watch now is a "Top 10" (Asaf, 2026-12-26): a folder of classics or of one studio keeps its own name. */
fun isChartRow(catalogId: String?): Boolean = catalogId != null && CHART.containsMatchIn(catalogId)

/**
 * The billboard's buttons, under the description: Play (or Resume, for a title being watched) and More info, for the
 * title the billboard shows. Up from the first row reaches them; a focused button turns white.
 */
@Composable
fun CinemaHeroButtons(resume: Boolean, onPlay: (() -> Unit)?, onInfo: (() -> Unit)?) {
    if (onPlay == null && onInfo == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onPlay != null) CinemaHeroButton(Icons.Default.PlayArrow,
            stringResource(if (resume) R.string.asafnuvio_cinema_resume else R.string.asafnuvio_cinema_play), onPlay)
        if (onInfo != null) CinemaHeroButton(Icons.Outlined.Info, stringResource(R.string.asafnuvio_cinema_info), onInfo)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun CinemaHeroButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Button(onClick, modifier = Modifier.height(40.dp),
        scale = ButtonDefaults.scale(focusedScale = 1.05f),
        shape = ButtonDefaults.shape(RoundedCornerShape(6.dp)),
        colors = ButtonDefaults.colors(
            containerColor = Color(0x996D6D6E), contentColor = Color.White,
            focusedContainerColor = Color.White, focusedContentColor = Color.Black),
        contentPadding = PaddingValues(start = 16.dp, end = 20.dp)) {
        Icon(icon, null, Modifier.size(24.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * The rank, outlined, in the poster's upper start corner (drawn on the card, no layout of its own). It was larger and in
 * the lower corner, over the rating that rating posters print along the bottom (a viewer, 2026-12-25). The watched mark
 * is in the upper end corner.
 */
@Composable
fun Modifier.cinemaRank(rank: Int): Modifier {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = HeeboFamily, fontWeight = FontWeight.Black, fontSize = 38.sp)
    return drawWithContent {
        drawContent()
        val text = measurer.measure(rank.toString(), style)
        val inset = 6.dp.toPx()
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - text.size.width - inset else inset
        val y = -text.size.height * .1f
        drawText(text, color = Color.Black.copy(alpha = .9f), topLeft = Offset(x, y),
            drawStyle = Stroke(width = 5.dp.toPx(), join = StrokeJoin.Round))
        // Fill said outright: without it the text keeps the outline's pen, a fat white number with no outline at all.
        drawText(text, color = Color.White, topLeft = Offset(x, y), drawStyle = Fill)
    }
}
