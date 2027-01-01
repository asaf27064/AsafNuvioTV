package com.nuvio.tv.asafnuvio.livetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvTest {
    private val text = "בשידור: 21:52 הבאר · 22:17 חדשות הלילה · 23:40 סרט: 12 קופים\nחדשות"

    @Test fun `times and names are read from the channel's text`() {
        val slots = LiveSchedule.slots(text)
        assertEquals(listOf("21:52" to "הבאר", "22:17" to "חדשות הלילה", "23:40" to "סרט: 12 קופים"), slots.map { it.clock to it.title })
        assertTrue(LiveSchedule.slots("ערוץ ילדים").isEmpty())
        assertTrue(LiveSchedule.slots(null).isEmpty())
    }

    @Test fun `what is on now and how far it is`() {
        val air = LiveSchedule.onAir(LiveSchedule.slots(text), 22 * 60 + 2)
        assertEquals("הבאר", air.now?.title)
        assertEquals("חדשות הלילה", air.next.first().title)
        assertEquals(.4f, air.part!!, .001f)
    }

    @Test fun `after midnight and after the first has ended`() {
        val late = LiveSchedule.slots("23:40 סרט · 01:10 חדשות · 02:00 שידור חוזר")
        assertEquals("סרט", LiveSchedule.onAir(late, 30).now?.title)
        assertEquals("חדשות", LiveSchedule.onAir(late, 80).now?.title)
        assertEquals("סרט", LiveSchedule.onAir(late, 23 * 60 + 50).now?.title)
    }

    @Test fun `nothing on yet, and the last one has no end`() {
        val slots = LiveSchedule.slots("08:00 בוקר · 09:00 בישול")
        LiveSchedule.onAir(slots, 7 * 60 + 30).let { assertNull(it.now); assertEquals(2, it.next.size) }
        LiveSchedule.onAir(slots, 9 * 60 + 30).let { assertEquals("בישול", it.now?.title); assertNull(it.part) }
    }

    @Test fun `moving goes round the ends`() {
        assertEquals(0, LiveZap.place(4, 1, 5))
        assertEquals(4, LiveZap.place(0, -1, 5))
    }
}
