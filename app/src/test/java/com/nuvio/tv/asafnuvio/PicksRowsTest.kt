package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.scout.ScoutCatalogProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class PicksRowsTest {
    private val old = ScoutCatalogProvider.PICKED_HOME_KEY
    private val movies = PicksRows.homeKey(movies = true)
    private val series = PicksRows.homeKey(movies = false)

    @Test fun `the two rows stand where the one row was saved`() {
        assertEquals(listOf("a", movies, series, "b"), PicksRows.split(listOf("a", old, "b")))
    }

    @Test fun `rows already saved apart stay where they are`() {
        assertEquals(listOf(series, "a", movies), PicksRows.split(listOf(series, "a", movies)))
        assertEquals(emptyList<String>(), PicksRows.split(emptyList()))
    }
}
