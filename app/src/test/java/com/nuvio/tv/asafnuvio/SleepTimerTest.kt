package com.nuvio.tv.asafnuvio

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {
    @Test fun `minutes left round up, so the last minute still says one`() {
        assertEquals(15, SleepTimer.minutesShown(15 * 60_000L))
        assertEquals(1, SleepTimer.minutesShown(1L))
        assertEquals(0, SleepTimer.minutesShown(0L))
        assertEquals(0, SleepTimer.minutesShown(-5L))
    }

    @Test fun `end of episode stops only the episode it was chosen on`() {
        val choice = SleepTimer.Choice.EndOfEpisode("tt1:1:4")
        assertTrue(SleepTimer.stopsAfter(choice, "tt1:1:4"))
        assertFalse(SleepTimer.stopsAfter(choice, "tt1:1:5"))
        assertFalse(SleepTimer.stopsAfter(choice, null))
        assertFalse(SleepTimer.stopsAfter(SleepTimer.Choice.After(30), "tt1:1:4"))
        assertFalse(SleepTimer.stopsAfter(null, "tt1:1:4"))
    }

    private fun group(mime: String, supported: Int = C.FORMAT_HANDLED) = Tracks.Group(
        TrackGroup(Format.Builder().setSampleMimeType(mime).build()), false, intArrayOf(supported), booleanArrayOf(true))

    @Test fun `only a stream without any picture is radio`() {
        val sound = group(MimeTypes.AUDIO_AAC)
        assertTrue(isSoundOnly(Tracks(listOf(sound))))
        assertFalse(isSoundOnly(Tracks(listOf(sound, group(MimeTypes.VIDEO_H265, C.FORMAT_UNSUPPORTED_TYPE)))))
        assertFalse(isSoundOnly(Tracks.EMPTY))
    }
}
