package com.nuvio.tv.asafnuvio.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * AsafNuvio Cinema on Home: the "Top 10" row (Asaf, 2026-12-21: "תוסיף כל מה שצריך").
 */

/** The key of the row Cinema shows as "Top 10" (its first catalog row, when that is a chart), or null. */
val LocalCinemaTop10RowKey = staticCompositionLocalOf<String?> { null }

private val CHART = Regex("(?:^|[._-])(?:trending|top10|charts?|most[._-]?watched|most[._-]?popular)(?:[._-]|$)|^top$|^tmdb\\.top$", RegexOption.IGNORE_CASE)

/** Only what people watch now is a "Top 10" (Asaf, 2026-12-26): a folder of classics or of one studio keeps its own name. */
fun isChartRow(catalogId: String?): Boolean = catalogId != null && CHART.containsMatchIn(catalogId)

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
