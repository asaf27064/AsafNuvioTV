package com.nuvio.tv.asafnuvio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.tv.material3.MaterialTheme

/**
 * The menu along the top. The base's bar was measured for six buttons at the automatic scale; with ours and a larger scale
 * the last ones (Library, Calendar, Settings) stood outside the bar (Asaf, 2026-12-26: "תבדוק את כל הווריאציות").
 */
object TopMenuFit {
    /** Everything in the bar but the buttons' words, in dp: margins, logo, profile. */
    private const val AROUND = 36 * 2 + 16 * 2 + 116 + 4 * 2 + 12 + 130
    /** A button without its word: margins, icon and the space after it. */
    private const val BUTTON = 12 * 2 + 14 + 7
    private const val BUTTON_MIN = 58
    private const val GAP = 8
    private const val SMALLEST = .6f

    /** Where the bar ends, in pixels from the top of the screen. */
    val bottom = mutableFloatStateOf(0f)

    /** How much smaller the bar is drawn so every button is in it: 1 where they fit, all in dp. */
    fun scale(width: Float, words: List<Float>): Float {
        if (words.isEmpty() || width <= 0f) return 1f
        val needed = AROUND + words.sumOf { maxOf(BUTTON + it, BUTTON_MIN.toFloat()).toDouble() }.toFloat() + GAP * (words.size - 1)
        return if (needed <= width) 1f else (width / needed * .99f).coerceAtLeast(SMALLEST)
    }

    @Composable
    fun rememberScale(labels: List<String>): Float {
        val density = LocalDensity.current
        val width = LocalWindowInfo.current.containerSize.width
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelMedium
        return remember(labels, density, width, style) {
            scale(width / density.density, labels.map { measurer.measure(it, style, maxLines = 1).size.width / density.density })
        }
    }
}

/** Shown whole or not at all: a line that has less height left than it needs takes none. */
fun Modifier.wholeOrGone(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    if (placeable.height > constraints.maxHeight) layout(placeable.width, 0) {}
    else layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Shown only where [below] more pixels are left under it. */
fun Modifier.goneWithoutRoom(below: Int): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    if (constraints.hasBoundedHeight && placeable.height + below > constraints.maxHeight) layout(placeable.width, 0) {}
    else layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
}
