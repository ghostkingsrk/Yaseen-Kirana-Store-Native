package com.yaseen.kirana.core

import org.junit.Assert.assertEquals
import org.junit.Test

class StoreDeliverySlotTest {
    @Test
    fun displayLabelIncludesDateTimeAndRemainingCapacity() {
        val slot = StoreDeliverySlot(
            id = "slot-1",
            slotDate = "2026-12-26",
            startTime = "10:00",
            endTime = "12:00",
            capacity = 12,
            remaining = 5
        )

        assertEquals("2026-12-26 • 10:00–12:00 • 5 left", slot.displayLabel())
    }

    @Test
    fun displayLabelShowsZeroRemainingCapacity() {
        val slot = StoreDeliverySlot(
            id = "slot-2",
            slotDate = "2026-12-27",
            startTime = "18:00",
            endTime = "20:00",
            capacity = 8,
            remaining = 0
        )

        assertEquals("2026-12-27 • 18:00–20:00 • 0 left", slot.displayLabel())
    }
 
    @Test
    fun apiRetryDelayUsesBoundedExponentialBackoff() {
        assertEquals(250L, apiRetryDelayMillis(0))
        assertEquals(500L, apiRetryDelayMillis(1))
        assertEquals(1000L, apiRetryDelayMillis(2))
        assertEquals(2000L, apiRetryDelayMillis(3))
        assertEquals(2000L, apiRetryDelayMillis(9))
        assertEquals(250L, apiRetryDelayMillis(-1))
    }
}
