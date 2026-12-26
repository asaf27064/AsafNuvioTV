package com.nuvio.tv.asafnuvio

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MenuFitTest {
    // The classic side menu: 52 high buttons, 10 apart, the profile ends 82 from the top.
    private fun classic(height: Dp, rows: Int) = menuFit(height, rows, 52.dp, 10.dp, headBottom = 82.dp, shift = 28.dp)

    @Test fun `five buttons stand where the base puts them`() {
        val fit = classic(516.dp, 5)
        assertEquals(52.dp, fit.rowHeight)
        assertEquals(10.dp, fit.gap)
        assertEquals((516.dp - 300.dp) / 2 + 28.dp, fit.top)
    }

    @Test fun `any number of buttons stays under the profile and on the screen`() {
        for (height in listOf(516.dp, 508.dp, 446.dp)) for (rows in 5..9) {
            val fit = classic(height, rows)
            val bottom = fit.top + fit.rowHeight * rows + fit.gap * (rows - 1)
            assertTrue("$rows in $height starts at ${fit.top}", fit.top >= 82.dp)
            assertTrue("$rows in $height ends at $bottom", bottom.value <= height.value + 0.1f)
            assertTrue("$rows in $height is ${fit.rowHeight} high", fit.rowHeight >= 30.dp)
        }
    }
}
