package com.nuvio.tv.ui.screens.player.iec

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.ByteBuffer

/**
 * AsafNuvio fix [sound-count]: the receiver is turned on in the middle of a film. The Shield drops HDMI for a moment,
 * keeps the sound output open and counts the played sound from zero again, without an error.
 */
class SoundCountRestartTest {
    private val clock = longArrayOf(0L)
    private val events = mutableListOf<String>()
    private var unit = 0

    @Before
    fun setUp() = LiveDirectAudioPlayback.resetForTest()

    @After
    fun tearDown() = LiveDirectAudioPlayback.resetForTest()

    @Test
    fun receiverTurnedOnInTheMiddle_filmGoesOnWithinASecondOnTheProtectedOutput() {
        val factory = Tracks()
        val sink = start(factory)
        run(sink, factory, 75_000)
        val before = sink.getCurrentPositionUs(false)
        assertTrue("played $before", before > 73_000_000L)

        sink.pause()
        factory.tracks.last().countFromZero()
        run(sink, factory, 5_000, playing = false)
        sink.play()
        run(sink, factory, 3_000)

        assertEquals("one new output", 2, factory.tracks.size)
        assertTrue(events.any { it.startsWith("iec_reopened reason=head_started_over") })
        assertTrue(events.none { it.startsWith("iec_fallback_to_raw") })
        assertTrue(sink.isIecActive)
        val after = sink.getCurrentPositionUs(false)
        assertTrue("went on from $before to $after", after - before in 1_000_000L..3_500_000L)
    }

    @Test
    fun aFilmThatPausesAndSkips_keepsItsOutput() {
        val factory = Tracks()
        val sink = start(factory)
        run(sink, factory, 20_000)
        repeat(6) {
            sink.pause()
            run(sink, factory, 2_000, playing = false)
            sink.flush()
            unit += 1_000
            sink.play()
            run(sink, factory, 3_000)
        }
        sink.pause()
        run(sink, factory, 60_000, playing = false)
        sink.play()
        run(sink, factory, 5_000)
        assertEquals(1, factory.tracks.size)
        assertTrue(events.none { it.startsWith("iec_reopened") })
    }

    @Test
    fun oneWrongReading_changesNothing() {
        val factory = Tracks()
        val sink = start(factory)
        run(sink, factory, 10_000)
        factory.tracks.last().wrongReadings = 20
        run(sink, factory, 5_000)
        assertEquals(1, factory.tracks.size)
        assertTrue(events.none { it.startsWith("iec_reopened") })
    }

    @Test
    fun aNewOutputAfterEachSkip_keepsTheFilmOnTheProtectedOutput() {
        val factory = Tracks()
        val sink = start(factory, freshAfterSkip = true)
        run(sink, factory, 10_000)
        repeat(8) { n ->
            val pausedFirst = n % 2 == 0
            if (pausedFirst) sink.pause()
            sink.flush()
            unit += 1_000
            val from = unit * 32_000L
            if (pausedFirst) sink.play()
            run(sink, factory, 4_000)
            assertEquals(n + 2, factory.tracks.size)
            assertTrue(sink.isIecActive)
            val position = sink.getCurrentPositionUs(false)
            assertTrue("skip $n: $position from $from", position - from in 1_500_000L..4_000_000L)
        }
        assertTrue(events.none { it.startsWith("iec_fallback_to_raw") })
    }

    private fun start(factory: Tracks, freshAfterSkip: Boolean = false): IecPassthroughAudioSink {
        val inner = mockk<AudioSink>(relaxed = true)
        every { inner.supportsFormat(any()) } returns true
        every { inner.getFormatSupport(any()) } returns AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
        every { inner.getCurrentPositionUs(any()) } returns C.TIME_UNSET
        val sink = IecPassthroughAudioSink(
            sink = inner,
            trackFactory = factory,
            nanoTime = { clock[0] },
            onDiagnosticEvent = { events.add(it) },
            keepAliveThreadEnabled = false,
            dolbyIecEnabled = true,
            dolbyFreshAfterSkip = freshAfterSkip,
            prerollMs = 1_000,
            audioOutputReady = { true }
        )
        val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC).setChannelCount(6).setSampleRate(48_000).build()
        sink.configure(format, 0, null)
        sink.play()
        return sink
    }

    /** What the player does: offers sound every 10 ms while the film runs, and the keep-alive has its turn. */
    private fun run(sink: IecPassthroughAudioSink, factory: Tracks, ms: Int, playing: Boolean = true) {
        repeat(ms / 10) {
            if (playing) {
                while (sink.handleBuffer(ByteBuffer.wrap(DolbyIecTest.eac3Frame(blocksCode = 3, size = 1792, fill = unit)), unit * 32_000L, 1)) unit++
            }
            clock[0] += 10_000_000L
            factory.tracks.last().advance(10)
            sink.keepAliveTick()
            sink.getCurrentPositionUs(false)
        }
    }

    private class Tracks : IecAudioTrackFactory {
        val tracks = mutableListOf<CountingTrack>()
        override fun open(sampleRate: Int, channelCount: Int, bufferSizeBytes: Int, sessionId: Int): IecAudioTrack =
            CountingTrack(sampleRate, bufferSizeBytes).also { tracks.add(it) }
        override fun iec61937Ready(): Boolean = true
    }

    private class CountingTrack(override val sampleRate: Int, override val bufferSizeBytes: Int) : IecAudioTrack {
        override val frameSizeBytes: Int = 4
        override val payload: HbrPayload = HbrPayload.IEC_BURST
        private var written = 0L
        private var played = 0L
        private var countedFrom = 0L
        private val tracker = IecPlaybackHeadTracker()
        var wrongReadings = 0

        fun countFromZero() {
            countedFrom = played
        }

        fun advance(ms: Int) {
            played = minOf(written / frameSizeBytes, played + ms * sampleRate / 1000L)
        }

        override fun write(data: ByteArray, offset: Int, size: Int): Int {
            val room = bufferSizeBytes - (written - played * frameSizeBytes)
            return minOf(size.toLong(), room).toInt().also { written += it }
        }

        override fun playbackHeadFrames(): Long {
            if (wrongReadings > 0) {
                wrongReadings--
                return tracker.frames(1)
            }
            return tracker.frames((played - countedFrom).toInt())
        }

        override fun play() = Unit
        override fun pause() = Unit
        override fun flush() = Unit
        override fun release() = Unit
        override fun setVolume(volume: Float) = Unit
        override fun underrunCount(): Int = 0
    }
}
