package com.harrix.gallery.helpers

import android.os.Handler
import android.os.SystemClock

/**
 * Coalesces scrub seeks while keeping them exact so the video preview updates during
 * scrubbing without flooding the decoder with cancelled seeks. A final exact seek is
 * always issued by the caller when the gesture ends.
 */
class ScrubSeekQueue(
    private val handler: Handler,
    private val seek: (Long) -> Unit,
) {
    private var lastSeekAt = 0L
    private var pendingMs = -1L
    private var posted = false

    private val runnable = Runnable {
        posted = false
        val position = pendingMs
        pendingMs = -1L
        if (position >= 0L) {
            lastSeekAt = SystemClock.uptimeMillis()
            seek(position)
        }
    }

    fun start() {
        cancel()
        lastSeekAt = 0L
    }

    fun request(positionMs: Long) {
        val now = SystemClock.uptimeMillis()
        val elapsed = now - lastSeekAt
        if (lastSeekAt == 0L || elapsed >= INTERVAL_MS) {
            cancel()
            lastSeekAt = now
            seek(positionMs)
        } else {
            pendingMs = positionMs
            if (!posted) {
                posted = true
                handler.postDelayed(runnable, INTERVAL_MS - elapsed)
            }
        }
    }

    fun cancel() {
        handler.removeCallbacks(runnable)
        posted = false
        pendingMs = -1L
    }

    companion object {
        private const val INTERVAL_MS = 70L
    }
}
