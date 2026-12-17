package io.github.chinaozy.liveqr.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushDeduplicatorTest {

    @Test
    fun rapidDuplicateFramesWhileInFlightProduceSingleUpload() {
        val dedup = PushDeduplicator()

        // Frame 1 starts upload
        val first = dedup.beginPush("https://qr.example/1")
        assertEquals("https://qr.example/1", first)

        // Frames 2, 3, 4 arrive while Frame 1 is still in flight
        assertNull(dedup.beginPush("https://qr.example/1"))
        assertNull(dedup.beginPush("https://qr.example/1"))
        assertNull(dedup.beginPush("https://qr.example/1"))

        // Frame 1 succeeds
        dedup.markSucceeded("https://qr.example/1")
        assertNull(dedup.finishAndPollNext(hasActiveRateLimitRetry = false))

        // Frame 5 with same content after completion is also ignored
        assertNull(dedup.beginPush("https://qr.example/1"))
    }

    @Test
    fun differentQrWhileInFlightIsQueuedOnceAndUploadedNext() {
        val dedup = PushDeduplicator()

        assertEquals("QR-A", dedup.beginPush("QR-A"))
        assertNull(dedup.beginPush("QR-B"))
        assertNull(dedup.beginPush("QR-B"))

        dedup.markSucceeded("QR-A")
        val next = dedup.finishAndPollNext(hasActiveRateLimitRetry = false)
        assertEquals("QR-B", next)

        assertEquals("QR-B", dedup.beginPush("QR-B"))
    }
}
