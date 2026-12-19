package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchFirstCardTest {

    @Test
    fun `an untouched launch keeps focus on the first Continue Watching card`() {
        assertTrue(keepsFirstCardAtLaunch(untouched = true, isContinueWatchingRow = true, isActiveRow = true, storedIndex = 0))
    }

    @Test
    fun `after a key press the focused card is followed as before`() {
        assertFalse(keepsFirstCardAtLaunch(untouched = false, isContinueWatchingRow = true, isActiveRow = true, storedIndex = 0))
    }

    @Test
    fun `a card other than the first is always followed`() {
        assertFalse(keepsFirstCardAtLaunch(untouched = true, isContinueWatchingRow = true, isActiveRow = true, storedIndex = 2))
        assertFalse(keepsFirstCardAtLaunch(untouched = true, isContinueWatchingRow = true, isActiveRow = true, storedIndex = null))
    }

    @Test
    fun `other rows and rows without focus are left alone`() {
        assertFalse(keepsFirstCardAtLaunch(untouched = true, isContinueWatchingRow = false, isActiveRow = true, storedIndex = 0))
        assertFalse(keepsFirstCardAtLaunch(untouched = true, isContinueWatchingRow = true, isActiveRow = false, storedIndex = 0))
    }
}
