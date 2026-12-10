package com.p11powermanager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CountdownTest {
    @Test fun disconnectedBootDoesNotTriggerShutdown() {
        val timer = Countdown()
        timer.observe(false, true, 100, 600_000)
        assertNull(timer.deadline)
    }

    @Test fun schedulesAndConsumesOnlyOnce() {
        val timer = Countdown(true)
        timer.observe(false, true, 100, 600_000)
        assertEquals(600_100L, timer.deadline)
        assertFalse(timer.consume(600_099, false))
        assertTrue(timer.consume(600_100, false))
        assertFalse(timer.consume(600_101, false))
    }

    @Test fun reconnectCancelsAndNextDropGetsFullDelay() {
        val timer = Countdown(true)
        timer.observe(false, true, 100, 10_000)
        timer.observe(true, true, 200, 10_000)
        assertNull(timer.deadline)
        timer.observe(false, true, 300, 10_000)
        assertEquals(10_300L, timer.deadline)
    }

    @Test fun restoredDeadlineSurvivesRepeatedDisconnectedSnapshot() {
        val timer = Countdown(false, 10_000)
        timer.observe(false, true, 6000, 60_000)
        assertEquals(10_000L, timer.deadline)
        assertTrue(timer.consume(10_001, false))
    }

    @Test fun restoredDeadlineIsCancelledByConnectedSnapshot() {
        val timer = Countdown(false, 10_000)
        timer.observe(true, true, 12_000, 60_000)
        assertFalse(timer.consume(12_000, false))
    }

    @Test fun finalPowerCheckBlocksPoweredOrUnknownState() {
        val timer = Countdown(false, 10_000)
        assertFalse(timer.consume(10_000, null))
        assertFalse(timer.consume(10_001, true))
        assertNull(timer.deadline)
    }

    @Test fun manuallyCancelledTimerStaysCancelledUntilNextDrop() {
        val timer = Countdown(true)
        timer.observe(false, true, 0, 1000)
        timer.cancel()
        timer.observe(false, true, 100, 1000)
        assertNull(timer.deadline)
        timer.observe(true, true, 200, 1000)
        timer.observe(false, true, 300, 1000)
        assertEquals(1300L, timer.deadline)
    }

    @Test fun disablingClearsPendingTimer() {
        val timer = Countdown(false, 1000)
        timer.observe(false, false, 500, 1000)
        assertNull(timer.deadline)
    }

    @Test fun zeroDelayIsDueImmediately() {
        val timer = Countdown(true)
        timer.observe(false, true, 100, 0)
        assertTrue(timer.consume(100, false))
    }
}
