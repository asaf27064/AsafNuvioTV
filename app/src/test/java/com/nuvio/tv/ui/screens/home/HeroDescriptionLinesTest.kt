package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Test

class HeroDescriptionLinesTest {
    private val bottoms = floatArrayOf(20f, 40f, 60f, 80f)
    private fun fit(wanted: Int, lines: Int, height: Float) = wholeLinesThatFit(wanted, lines, height) { bottoms[it] }

    @Test
    fun `only whole lines are shown`() {
        assertEquals(3, fit(3, 4, 100f))
        assertEquals(2, fit(3, 4, 59f))
        assertEquals(1, fit(3, 4, 25f))
        assertEquals(0, fit(3, 4, 12f))
        assertEquals(2, fit(3, 2, 100f))
        assertEquals(1, fit(3, 4, 20.3f))
    }
}
