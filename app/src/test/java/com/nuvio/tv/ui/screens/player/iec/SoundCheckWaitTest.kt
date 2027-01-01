package com.nuvio.tv.ui.screens.player.iec

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** A film whose start changes the screen's mode: the check for the own output must not be lost to a link that is down. */
class SoundCheckWaitTest {

    private var clock = 0L
    private val events = mutableListOf<String>()
    private val android = mutableListOf<String>()

    @Before
    fun setUp() = LiveDirectAudioPlayback.resetForTest()

    @After
    fun tearDown() {
        LiveDirectAudioPlayback.resetForTest()
        PlatformIecAudioTrackFactory.outputSettlingNow = { false }
        PlatformIecAudioTrackFactory.probeOpenForTest = { true }
        PlatformIecAudioTrackFactory.invalidateIec61937ProbeMemo()
        waitFor("the last check ends") { !PlatformIecAudioTrackFactory().iecProbeRunning() }
        PlatformIecAudioTrackFactory.probeOpenForTest = null
        PlatformIecAudioTrackFactory.clearForTest()
    }

    @Test
    fun theFirstSoundWaitsForTheLinkAndTheCheck_thenGoesOnTheOwnOutput() {
        val box = Box(settling = true)
        val sink = sink(box)
        sink.configure(dolby(), 0, null)
        assertFalse(sink.isIecActive)
        assertFalse("the check may open the output meanwhile", LiveDirectAudioPlayback.isPassthroughLive())
        sink.play()
        assertFalse(offer(sink, 0))

        advance(2_000)
        box.settling = false
        box.pending = true
        assertFalse(offer(sink, 0))
        assertTrue("nothing reached Android's output", "handleBuffer" !in android)

        advance(150)
        box.pending = false
        box.ready = true
        assertTrue(offer(sink, 0))
        assertTrue(sink.isIecActive)
        assertEquals(1, box.opened)
        assertTrue("handleBuffer" !in android)
        assertTrue(LiveDirectAudioPlayback.isPassthroughLive())
        assertTrue(events.any { it.startsWith("iec_sound_check_wait ms=2150 own=true") })
    }

    @Test
    fun aCheckThatFails_goesOnAndroidsOutputAtOnce() {
        val box = Box(settling = true)
        val sink = sink(box)
        sink.configure(dolby(), 0, null)
        sink.play()
        assertFalse(offer(sink, 0))
        advance(2_000)
        box.settling = false
        assertTrue(offer(sink, 0))
        assertFalse(sink.isIecActive)
        assertTrue("handleBuffer" in android)
        assertTrue(LiveDirectAudioPlayback.isPassthroughLive())
        advance(100)
        assertTrue("the wait is over for good", offer(sink, 1))
    }

    @Test
    fun aCheckThatNeverAnswers_endsAfterSixSeconds() {
        val box = Box(settling = true, pending = true)
        val sink = sink(box)
        sink.configure(dolby(), 0, null)
        sink.play()
        repeat(59) {
            assertFalse(offer(sink, 0))
            advance(100)
        }
        advance(100)
        assertTrue(offer(sink, 0))
        assertFalse(sink.isIecActive)
    }

    @Test
    fun theCheckIsStartedAfterTheLinkIsBack_whenTheRouteReadAsGone() {
        val box = Box(settling = true)
        var route = "type:built_in_speaker"
        val sink = sink(box) { route }
        sink.configure(dolby(), 0, null)
        val before = box.starts
        assertFalse(offer(sink, 0))
        route = "type:hdmi|name:box"
        box.settling = false
        box.onStart = { box.pending = true }
        advance(100)
        assertFalse(offer(sink, 0))
        assertEquals(before + 1, box.starts)
        box.pending = false
        box.ready = true
        advance(100)
        assertTrue(offer(sink, 0))
        assertTrue(sink.isIecActive)
    }

    @Test
    fun withoutAModeSwitch_orWithTheCheckPassed_nothingWaits() {
        val plain = sink(Box())
        plain.configure(dolby(), 0, null)
        assertTrue(offer(plain, 0))
        assertFalse(plain.isIecActive)

        val passed = sink(Box(settling = true, ready = true))
        passed.configure(dolby(), 0, null)
        assertTrue(passed.isIecActive)
    }

    @Test
    fun otherSound_neverWaits() {
        val sink = sink(Box(settling = true, pending = true))
        val aac = dolby().buildUpon().setSampleMimeType(MimeTypes.AUDIO_RAW).setPcmEncoding(2).build()
        sink.configure(aac, 0, null)
        assertTrue(offer(sink, 0))
    }

    @Test
    fun leavingDuringTheWait_andSeeking_areSafe() {
        val box = Box(settling = true)
        val sink = sink(box)
        sink.configure(dolby(), 0, null)
        assertFalse(offer(sink, 0))
        sink.flush()
        advance(100)
        assertFalse(offer(sink, 7))
        sink.reset()
        assertFalse(LiveDirectAudioPlayback.isPassthroughLive())
        box.settling = false
        box.ready = true
        sink.configure(dolby(), 0, null)
        assertTrue(sink.isIecActive)
    }

    @Test
    fun realCheck_doesNotTryWhileTheScreenChangesItsMode() {
        val settling = AtomicBoolean(true)
        val tries = AtomicInteger()
        PlatformIecAudioTrackFactory.outputSettlingNow = { settling.get() }
        PlatformIecAudioTrackFactory.probeOpenForTest = { tries.incrementAndGet(); !settling.get() }
        val factory = PlatformIecAudioTrackFactory()
        factory.startProbe()
        Thread.sleep(350)
        assertEquals(0, tries.get())
        assertTrue(factory.firstCheckPending())
        settling.set(false)
        waitFor("the check passes") { factory.iec61937Ready() && !factory.firstCheckPending() }
    }

    @Test
    fun realCheck_aQuickSecondTry_passesAfterAnOutputThatWasStillClosing() {
        val tries = AtomicInteger()
        PlatformIecAudioTrackFactory.probeOpenForTest = { tries.incrementAndGet() > 1 }
        val factory = PlatformIecAudioTrackFactory()
        factory.startProbe()
        waitFor("the second try passes", 1_500) { factory.iec61937Ready() }
    }

    /** Receiver off in the first film, on in the second. */
    @Test
    fun realCheck_isAWholeNewOneForTheNextFilm_evenWhenTheLastFilmsIsStillWaiting() {
        val receiverOn = AtomicBoolean(false)
        PlatformIecAudioTrackFactory.probeOpenForTest = { receiverOn.get() }
        val factory = PlatformIecAudioTrackFactory()
        factory.startProbe()
        waitFor("both quick tries fail") { !factory.firstCheckPending() }
        // The first film plays on Android's output, which holds the check back.
        LiveDirectAudioPlayback.setPassthroughLive(true)
        Thread.sleep(2_300)
        assertTrue(factory.iecProbeRunning())
        assertFalse(factory.iec61937Ready())

        receiverOn.set(true)
        LiveDirectAudioPlayback.setPassthroughLive(false)
        PlatformIecAudioTrackFactory.invalidateIec61937ProbeMemo()
        assertTrue("the next film waits for it", factory.firstCheckPending() || factory.iec61937Ready())
        waitFor("the next film's check passes", 1_000) { factory.iec61937Ready() && !factory.firstCheckPending() }
    }

    @Test
    fun realCheck_onAnOutputThatNeverTakesIt_holdsNothingBackForLong() {
        PlatformIecAudioTrackFactory.probeOpenForTest = { false }
        val factory = PlatformIecAudioTrackFactory()
        factory.startProbe()
        waitFor("the film may start", 1_200) { !factory.firstCheckPending() }
        assertFalse(factory.iec61937Ready())
        waitFor("the check gives up") { !factory.iecProbeRunning() }

        PlatformIecAudioTrackFactory.invalidateIec61937ProbeMemo()
        factory.startProbe()
        waitFor("the next film waits for one try only", 300) { !factory.firstCheckPending() }
        // The receiver is on now, and nothing was reported about it.
        PlatformIecAudioTrackFactory.probeOpenForTest = { true }
        PlatformIecAudioTrackFactory.invalidateIec61937ProbeMemo()
        factory.startProbe()
        waitFor("and passes once it is there", 1_000) { factory.iec61937Ready() }
    }

    private fun waitFor(what: String, ms: Long = 5_000, done: () -> Boolean) {
        val until = System.currentTimeMillis() + ms
        while (!done()) {
            assertTrue(what, System.currentTimeMillis() < until)
            Thread.sleep(10)
        }
    }

    private fun advance(ms: Long) {
        clock += ms * 1_000_000L
    }

    private fun offer(sink: IecPassthroughAudioSink, i: Int): Boolean =
        sink.handleBuffer(ByteBuffer.wrap(DolbyIecTest.eac3Frame(blocksCode = 3, size = 1792, fill = i)), i * 32_000L, 1)

    private fun dolby(): Format = Format.Builder()
        .setSampleMimeType(MimeTypes.AUDIO_E_AC3_JOC)
        .setChannelCount(6)
        .setSampleRate(48_000)
        .build()

    private fun sink(box: Box, route: (() -> String?)? = null) = IecPassthroughAudioSink(
        sink = androidSink(),
        trackFactory = box,
        nanoTime = { clock },
        onDiagnosticEvent = { events.add(it) },
        keepAliveThreadEnabled = false,
        outputRouteKey = route,
        dolbyIecEnabled = true
    )

    private fun androidSink(): AudioSink = Proxy.newProxyInstance(
        AudioSink::class.java.classLoader, arrayOf(AudioSink::class.java)
    ) { _, method, _ ->
        android.add(method.name)
        when (method.name) {
            "getFormatSupport" -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            "handleBuffer", "supportsFormat" -> true
            else -> when (method.returnType) {
                Boolean::class.javaPrimitiveType -> false
                Long::class.javaPrimitiveType -> 0L
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }
    } as AudioSink

    private class Box(
        var settling: Boolean = false,
        var pending: Boolean = false,
        var ready: Boolean = false
    ) : IecAudioTrackFactory {
        var opened = 0
        var starts = 0
        var onStart: () -> Unit = {}
        override fun open(sampleRate: Int, channelCount: Int, bufferSizeBytes: Int, sessionId: Int): IecAudioTrack {
            opened++
            return Track(sampleRate)
        }

        override fun iec61937Ready() = ready
        override fun outputSettling() = settling
        override fun firstCheckPending() = pending
        override fun startProbe() {
            starts++
            onStart()
        }
    }

    private class Track(override val sampleRate: Int) : IecAudioTrack {
        override val frameSizeBytes = 4
        override val payload = HbrPayload.IEC_BURST
        override val bufferSizeBytes = sampleRate * 4
        override fun write(data: ByteArray, offset: Int, size: Int) = size
        override fun play() = Unit
        override fun pause() = Unit
        override fun flush() = Unit
        override fun release() = Unit
        override fun playbackHeadFrames() = 0L
        override fun setVolume(volume: Float) = Unit
        override fun underrunCount() = 0
    }
}
