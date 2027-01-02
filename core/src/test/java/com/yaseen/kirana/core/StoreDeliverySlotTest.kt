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
    @Test
    fun productImageUploadAcceptsValidJpegPngAndWebpSignatures() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webp = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII)
        validateProductImageUpload(jpeg, "image/jpeg")
        validateProductImageUpload(png, "image/png")
        validateProductImageUpload(webp, "image/webp")
    }

    @Test
    fun productImageUploadRejectsMimeSignatureMismatchAndOversize() {
        val invalid = byteArrayOf(1, 2, 3, 4)
        try {
            validateProductImageUpload(invalid, "image/jpeg")
            throw AssertionError("Mismatched image signature should be rejected")
        } catch (_: IllegalArgumentException) { }

        try {
            validateProductImageUpload(ByteArray(10 * 1024 * 1024 + 1), "image/png")
            throw AssertionError("Oversized image should be rejected")
        } catch (_: IllegalArgumentException) { }
    }

    @Test
    fun supplierBillUploadAcceptsValidImageSignatures() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val webp = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII)
        validateSupplierBillUpload(jpeg, "image/jpeg")
        validateSupplierBillUpload(png, "image/png")
        validateSupplierBillUpload(webp, "image/webp")
    }

    @Test
    fun supplierBillUploadRejectsUnsupportedMimeMismatchAndOversize() {
        val invalid = byteArrayOf(1, 2, 3, 4)
        listOf("application/pdf", "image/gif").forEach { type ->
            try {
                validateSupplierBillUpload(invalid, type)
                throw AssertionError("Unsupported supplier bill type should be rejected")
            } catch (_: IllegalArgumentException) { }
        }
        try {
            validateSupplierBillUpload(invalid, "image/jpeg")
            throw AssertionError("Mismatched supplier bill signature should be rejected")
        } catch (_: IllegalArgumentException) { }
        try {
            validateSupplierBillUpload(ByteArray(9 * 1024 * 1024 + 1), "image/png")
            throw AssertionError("Oversized supplier bill should be rejected")
        } catch (_: IllegalArgumentException) { }
    }

}
