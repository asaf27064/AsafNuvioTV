package com.nuvio.tv.asafnuvio.telegram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TgDiskTest {
    private val mb = 1024L * 1024L
    private val r = 600 * mb

    @Test fun `what stays free grows with the storage, so Android does not empty the cache`() {
        assertEquals(600 * mb, TgDisk.reserve(5000 * mb))
        assertEquals(1200 * mb, TgDisk.reserve(16000 * mb))
        assertEquals(1500 * mb, TgDisk.reserve(100000 * mb))
    }

    @Test fun `a box with room keeps the last hour's films and up to 3 GB`() {
        TgDisk.tidy(free = 9000 * mb, held = 3000 * mb, need = 1200 * mb, reserve = r).let {
            assertEquals(3072 * mb, it.maxBytes); assertEquals(3600, it.immunitySeconds)
        }
    }

    @Test fun `episode after episode on a full TV, the last one makes room for the next`() {
        // The Sony of the report: 328 MB free, an episode of 1.2 GB behind, another one to come.
        val t = TgDisk.tidy(free = 328 * mb, held = 1200 * mb, need = 1173 * mb, reserve = r)
        assertEquals(0L, t.maxBytes)
        assertTrue(t.immunitySeconds < 120)
        // With nothing to play it keeps only its share.
        assertEquals((1528 * mb) / 3, TgDisk.tidy(328 * mb, 1200 * mb, 0, r).maxBytes)
    }

    @Test fun `a film that fits is taken whole, one that does not in parts`() {
        assertEquals(0L, TgDisk.window(free = 5000 * mb, need = 4000 * mb, reserve = r))
        assertEquals(256 * mb, TgDisk.window(free = 1400 * mb, need = 4000 * mb, reserve = r))
        assertEquals(48 * mb, TgDisk.window(free = 328 * mb, need = 1200 * mb, reserve = r))
    }

    @Test fun `what was played is dropped only when the next part has no room`() {
        assertFalse(TgDisk.dropPlayed(free = 50 * mb, window = 0, reserve = r))
        assertFalse(TgDisk.dropPlayed(free = 1000 * mb, window = 256 * mb, reserve = r))
        assertTrue(TgDisk.dropPlayed(free = 500 * mb, window = 256 * mb, reserve = r))
    }
}
