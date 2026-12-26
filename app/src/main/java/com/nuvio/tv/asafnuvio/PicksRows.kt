package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.scout.ScoutCatalogProvider

/**
 * Home's picks in two rows, films and series (Asaf, 2026-12-26: "בבית אתה תפריד לסרטים וסדרות במקום אחד מאוחד"). They were
 * one row until then: where a profile put it, or that it hid it, holds for both.
 */
object PicksRows {
    fun homeKey(movies: Boolean): String =
        if (movies) ScoutCatalogProvider.PICKED_MOVIES_HOME_KEY else ScoutCatalogProvider.PICKED_SERIES_HOME_KEY

    /** Saved home rows (their order, or the hidden ones) with the old single row as the two. */
    fun split(keys: List<String>): List<String> {
        if (ScoutCatalogProvider.PICKED_HOME_KEY !in keys) return keys
        return keys.flatMap { if (it == ScoutCatalogProvider.PICKED_HOME_KEY) listOf(homeKey(true), homeKey(false)) else listOf(it) }.distinct()
    }
}
