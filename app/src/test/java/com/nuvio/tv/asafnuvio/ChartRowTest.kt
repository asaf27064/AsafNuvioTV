package com.nuvio.tv.asafnuvio

import com.nuvio.tv.asafnuvio.design.isChartRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartRowTest {
    @Test fun `trending lists and the main add-on's top are charts`() {
        for (id in listOf("tmdb.trending", "trakt.trending", "top", "tmdb.top", "netflix-top10", "mdblist.most_watched")) assertTrue(id, isChartRow(id))
    }

    @Test fun `folders of a genre, a studio or a rating are not`() {
        for (id in listOf("tmdb.discover.movie.best.all", "tmdb.top_rated", "tmdb.discover.series.asia.all.popular", "tmdb.discover.movie.best.horror", "mdblist.3517", "stop.motion", null)) assertFalse("$id", isChartRow(id))
    }
}
