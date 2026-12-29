package org.fossify.gallery.vault

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class VaultAttemptLimiterTest {
    private val tempDirs = ArrayList<File>()

    @After
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
    }

    @Test
    fun enforcesExactBackoffScheduleAfterFiveAttempts() {
        val dir = trackedDir()
        val clock = FakeVaultClock(elapsedMillis = 1_000L, bootCount = 1)
        val limiter = VaultAttemptLimiter(dir, clock) { }

        assertEquals(0L, limiter.remainingWaitMillis())
        repeat(4) {
            limiter.registerAttempt()
            assertEquals(0L, limiter.remainingWaitMillis())
        }

        val expectedWaits = listOf(30_000L, 60_000L, 300_000L, 900_000L, 1_800_000L, 1_800_000L)
        for (expected in expectedWaits) {
            limiter.registerAttempt()
            assertEquals(expected, limiter.remainingWaitMillis())
        }
    }

    @Test
    fun waitDecreasesWithElapsedTimeAndClampsToBounds() {
        val dir = trackedDir()
        val clock = FakeVaultClock(elapsedMillis = 10_000L, bootCount = 1)
        val limiter = VaultAttemptLimiter(dir, clock) { }

        repeat(5) { limiter.registerAttempt() }
        assertEquals(30_000L, limiter.remainingWaitMillis())

        clock.elapsedMillis = 22_500L
        assertEquals(17_500L, limiter.remainingWaitMillis())

        // Clock moving backwards must never shorten the wait beyond the full penalty.
        clock.elapsedMillis = 5_000L
        assertEquals(30_000L, limiter.remainingWaitMillis())

        clock.elapsedMillis = 40_000L
        assertEquals(0L, limiter.remainingWaitMillis())

        clock.elapsedMillis = 99_999L
        assertEquals(0L, limiter.remainingWaitMillis())
    }

    @Test
    fun rebootRestartsFullWaitAndPersistsNewBootCount() {
        val dir = trackedDir()
        val clock = FakeVaultClock(elapsedMillis = 50_000L, bootCount = 3)
        val limiter = VaultAttemptLimiter(dir, clock) { }

        repeat(5) { limiter.registerAttempt() }
        clock.elapsedMillis = 75_000L
        assertEquals(5_000L, limiter.remainingWaitMillis())

        // After reboot, elapsedMillis resets and the entire wait restarts.
        clock.bootCount = 4
        clock.elapsedMillis = 1_000L
        assertEquals(30_000L, limiter.remainingWaitMillis())

        // Wait now counts down from the post-reboot timestamp.
        clock.elapsedMillis = 11_000L
        assertEquals(20_000L, limiter.remainingWaitMillis())
    }

    @Test
    fun corruptedAttemptsFileDefaultsToThrottledWait() {
        val dir = trackedDir()
        val clock = FakeVaultClock(elapsedMillis = 2_000L, bootCount = 1)
        File(dir, "attempts").writeBytes(byteArrayOf(0x01, 0x02))
        val limiter = VaultAttemptLimiter(dir, clock) { }

        assertEquals(30_000L, limiter.remainingWaitMillis())
        // Re-reading from a fresh instance proves the fallback wait was persisted to disk.
        clock.elapsedMillis = 12_000L
        val reloaded = VaultAttemptLimiter(dir, clock) { }
        assertEquals(20_000L, reloaded.remainingWaitMillis())
        reloaded.registerAttempt()
        assertEquals(60_000L, reloaded.remainingWaitMillis())
    }

    @Test
    fun resetRemovesAttemptsFileAndClearsWait() {
        val dir = trackedDir()
        val clock = FakeVaultClock(elapsedMillis = 2_000L, bootCount = 1)
        val limiter = VaultAttemptLimiter(dir, clock) { }

        repeat(6) { limiter.registerAttempt() }
        assertEquals(60_000L, limiter.remainingWaitMillis())

        limiter.reset()
        assertFalse(File(dir, "attempts").exists())
        assertEquals(0L, limiter.remainingWaitMillis())

        // Resetting again when the file does not exist is a no-op.
        limiter.reset()
        assertEquals(0L, limiter.remainingWaitMillis())
    }

    private fun trackedDir(): File = createTempVaultDir().also(tempDirs::add)
}
