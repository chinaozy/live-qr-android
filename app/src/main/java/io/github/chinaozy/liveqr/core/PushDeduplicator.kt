package io.github.chinaozy.liveqr.core

/**
 * Thread-safe push deduplication state machine preventing duplicate uploads when
 * camera frames emit the same QR code while an upload request is already in flight.
 */
class PushDeduplicator {
    private var lastSentText: String = ""
    private var inFlightText: String? = null
    private var pendingText: String? = null
    private var rateLimitPending: String? = null

    @Synchronized
    fun beginPush(rawText: String, force: Boolean = false): String? {
        val text = rawText.trim()
        if (text.isEmpty()) return null
        if (!force && (text == lastSentText || text == inFlightText)) {
            return null
        }
        if (inFlightText != null) {
            if (text != inFlightText && text != lastSentText) {
                pendingText = text
            }
            return null
        }
        inFlightText = text
        return text
    }

    @Synchronized
    fun markSucceeded(text: String) {
        lastSentText = text
        if (pendingText == text) {
            pendingText = null
        }
        if (rateLimitPending == text) {
            rateLimitPending = null
        }
    }

    @Synchronized
    fun markRateLimited(text: String) {
        rateLimitPending = text
    }

    @Synchronized
    fun consumeRateLimitRetry(): String? {
        val next = rateLimitPending
        rateLimitPending = null
        return next?.takeIf { it != lastSentText }
    }

    @Synchronized
    fun finishAndPollNext(hasActiveRateLimitRetry: Boolean): String? {
        inFlightText = null
        if (hasActiveRateLimitRetry) return null
        val next = pendingText ?: return null
        pendingText = null
        return next.takeIf { it != lastSentText }
    }

    @Synchronized
    fun reset() {
        lastSentText = ""
        inFlightText = null
        pendingText = null
        rateLimitPending = null
    }
}
