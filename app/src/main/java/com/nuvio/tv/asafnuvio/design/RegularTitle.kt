package com.nuvio.tv.asafnuvio.design

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The app's own player (the button layout, drawn left to right in every language): whether the show's name sits on
 * the right above the bar. Only where the designs may be shown (everyone since 2026-12-21, admin_settings tv_designs); elsewhere the left.
 */
@Composable
fun rememberRegularTitleRight(): Boolean {
    val available by Designs.available.collectAsState()
    val right by Designs.regularTitleRight.collectAsState()
    return available && (right ?: rememberHebrewUi())
}

/** Whether the app speaks Hebrew now (its own language, whatever direction a screen draws in). */
@Composable
fun rememberHebrewUi(): Boolean =
    androidx.compose.ui.platform.LocalConfiguration.current.locales[0]?.language.let { it == "iw" || it == "he" }

/** The name block's place: the right edge when [right], else as it was. */
fun regularTitlePlace(modifier: Modifier, right: Boolean): Modifier =
    if (right) modifier.fillMaxWidth().wrapContentWidth(Alignment.End) else modifier

fun regularTitleAlignment(right: Boolean): Alignment.Horizontal = if (right) Alignment.End else Alignment.Start

/** A line that fills its row (the episode line) keeps its own width on the right, so it ends at the right edge too. */
fun regularTitleLine(right: Boolean): Modifier = if (right) Modifier.width(IntrinsicSize.Max) else Modifier
