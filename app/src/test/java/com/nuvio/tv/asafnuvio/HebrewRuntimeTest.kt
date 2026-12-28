package com.nuvio.tv.asafnuvio

import com.nuvio.tv.core.util.formatRuntimeMinutes
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HebrewRuntimeTest {
    @Test
    fun `hours and minutes in the app's own Hebrew`() {
        for (locale in listOf(Locale("he"), Locale("iw", "IL"))) {
            assertEquals("1 ש׳ 47 דק׳", formatRuntimeMinutes(107, locale))
            assertEquals("2 ש׳", formatRuntimeMinutes(120, locale))
            assertEquals("45 דק׳", formatRuntimeMinutes(45, locale))
            assertNull(formatRuntimeMinutes(0, locale))
        }
    }
}
