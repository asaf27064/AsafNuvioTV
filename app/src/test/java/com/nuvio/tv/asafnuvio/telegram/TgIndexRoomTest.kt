package com.nuvio.tv.asafnuvio.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Telegram index stops before it fills a small box (a 2 GB Xiaomi TV, 2026-12-24). */
class TgIndexRoomTest {
    private val mb = 1024L * 1024

    @Test
    fun smallBoxStopsEarly() {
        val total = 1917 * mb
        assertTrue(TgIndex.hasRoom(60 * mb, total, 600 * mb, 144 * mb))
        assertFalse(TgIndex.hasRoom(120 * mb, total, 600 * mb, 144 * mb))
    }

    @Test
    fun shortBoxStopsWhateverWasAdded() = assertFalse(TgIndex.hasRoom(0, 1917 * mb, 250 * mb, 144 * mb))

    @Test
    fun largeBoxGoesFurtherButNotForever() {
        val total = 8000 * mb
        assertTrue(TgIndex.hasRoom(200 * mb, total, 3000 * mb, 200 * mb))
        assertFalse(TgIndex.hasRoom(256 * mb, total, 3000 * mb, 200 * mb))
    }

    @Test
    fun heapThatShrankIsRoom() = assertTrue(TgIndex.hasRoom(-30 * mb, 1917 * mb, 700 * mb, 144 * mb))
}
