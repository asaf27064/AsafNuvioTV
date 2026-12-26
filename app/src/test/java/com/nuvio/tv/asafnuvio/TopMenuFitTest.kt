package com.nuvio.tv.asafnuvio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TopMenuFitTest {
    /** The words' widths of our eight buttons, in dp. */
    private val words = listOf(17f, 30f, 32f, 42f, 34f, 37f, 45f, 40f)

    @Test fun `at the automatic scale the bar stays as the base draws it`() {
        assertEquals(1f, TopMenuFit.scale(1280f, words))
        assertEquals(1f, TopMenuFit.scale(960f, emptyList()))
    }

    @Test fun `with a larger scale the bar is as much smaller as the screen is narrower`() {
        val full = TopMenuFit.scale(960f, words)
        val larger = TopMenuFit.scale(835f, words)
        assertTrue("$full", full < 1f)
        assertEquals(full * 835f / 960f, larger, .001f)
        assertTrue(TopMenuFit.scale(300f, words) >= .6f)
    }
}
