package com.nuvio.tv.core.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AfrSoundLinkTest {

    @Test
    fun theLink_isNotAskedForInTheFirstTwoSeconds_thenFollowsTheReport_andNeverPastTheCap() {
        val neverAsked: () -> Int? = { throw AssertionError("asked outside its time") }
        assertTrue(AfrSettle.linkSettling(0L, neverAsked))
        assertTrue(AfrSettle.linkSettling(1_999L, neverAsked))
        assertTrue(AfrSettle.linkSettling(2_500L) { 0 })
        assertFalse(AfrSettle.linkSettling(2_500L) { 1 })
        assertFalse("a box that gives no report", AfrSettle.linkSettling(2_500L) { null })
        assertFalse(AfrSettle.linkSettling(5_000L, neverAsked))
    }
}
