package com.keyro.tvsamba.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WatchProgressTest {
    private fun progress(
        positionMs: Long,
        durationMs: Long,
    ) = WatchProgress(
        path = "Peliculas\\video.mkv",
        title = "video.mkv",
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = 0L,
    )

    @Test
    fun fractionIsZeroWhenDurationIsUnknown() {
        assertEquals(0f, progress(positionMs = 10_000L, durationMs = 0L).fraction, 0.0001f)
    }

    @Test
    fun fractionIsHalfAtTheMiddle() {
        assertEquals(0.5f, progress(positionMs = 60_000L, durationMs = 120_000L).fraction, 0.0001f)
    }

    @Test
    fun fractionIsClampedToValidRange() {
        assertEquals(1f, progress(positionMs = 200_000L, durationMs = 100_000L).fraction, 0.0001f)
        assertEquals(0f, progress(positionMs = -5_000L, durationMs = 100_000L).fraction, 0.0001f)
    }
}
