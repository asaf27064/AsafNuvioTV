package com.nuvio.tv.asafnuvio

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp

/**
 * Where the side menu's buttons stand. The base's menus were measured for five or six buttons; ours has eight (Movies,
 * Series and For you), and Home covered the profile above it (a user's report, 2026-12-26).
 */
data class MenuFit(val rowHeight: Dp, val gap: Dp, val top: Dp)

private val MIN_ROW = 30.dp
private val MIN_GAP = 4.dp
private val HEAD_GAP = 6.dp

/**
 * [rows] buttons under a head that ends at [headBottom], in a menu [height] high. With room for all of them they stay as
 * the base draws them: centred, [shift] lower. Without, they start under the head, closer together and then shorter.
 */
fun menuFit(height: Dp, rows: Int, rowHeight: Dp, gap: Dp, headBottom: Dp, shift: Dp = 0.dp): MenuFit {
    if (rows <= 0) return MenuFit(rowHeight, gap, headBottom)
    val group = rowHeight * rows + gap * (rows - 1)
    val centred = (height - group) / 2 + shift
    if (centred >= headBottom && centred + group <= height) return MenuFit(rowHeight, gap, centred)
    val top = headBottom + HEAD_GAP
    val room = height - top
    if (group <= room) return MenuFit(rowHeight, gap, top)
    val smallGap = minOf(gap, MIN_GAP)
    val fittingGap = if (rows > 1) ((room - rowHeight * rows) / (rows - 1)).coerceIn(smallGap, gap) else gap
    val row = ((room - fittingGap * (rows - 1)) / rows).coerceIn(minOf(MIN_ROW, rowHeight), rowHeight)
    return MenuFit(row, fittingGap, top)
}
