package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.asafnuvio.design.MenuText
import org.junit.Assert.assertEquals
import org.junit.Test

class MenuTextTest {
    @Test
    fun `off keeps the scale, a choice only raises text, never in the player`() {
        assertEquals(75, MenuText.textPercent(75, 0, playerOpen = false))
        assertEquals(90, MenuText.textPercent(75, 90, playerOpen = false))
        assertEquals(100, MenuText.textPercent(75, 100, playerOpen = false))
        assertEquals(110, MenuText.textPercent(110, 90, playerOpen = false))
        assertEquals(75, MenuText.textPercent(75, 100, playerOpen = true))
    }
}
