package org.fossify.gallery.vault

import java.io.File
import java.io.IOException

private const val ATTEMPTS_FILE_NAME = "attempts"
private const val FREE_ATTEMPTS = 5

private const val HALF_MINUTE = 30_000L
private const val ONE_MINUTE = 60_000L
private const val FIVE_MINUTES = 300_000L
private const val FIFTEEN_MINUTES = 900_000L
private const val HALF_HOUR = 1_800_000L

private val WAITS_MILLIS = longArrayOf(HALF_MINUTE, ONE_MINUTE, FIVE_MINUTES, FIFTEEN_MINUTES, HALF_HOUR)

/** Time since boot, which unlike the wall clock cannot be moved forward from the system settings. */
internal interface VaultClock {
    fun elapsedMillis(): Long
    fun bootCount(): Int
}

private data class Attempts(val count: Int, val lastAt: Long, val bootCount: Int)

/** Counts PIN attempts across restarts and imposes a growing wait after [FREE_ATTEMPTS] failures. */
internal class VaultAttemptLimiter(
    directory: File,
    private val clock: VaultClock,
    private val directorySync: (File) -> Unit = { it.trySyncDirectory() }
) {
    private val file = File(directory, ATTEMPTS_FILE_NAME)

    fun remainingWaitMillis(): Long {
        val attempts = read()
        if (attempts.count < FREE_ATTEMPTS) {
            return 0
        }

        val wait = WAITS_MILLIS[(attempts.count - FREE_ATTEMPTS).coerceAtMost(WAITS_MILLIS.lastIndex)]
        // elapsed time starts over on reboot, so the whole wait has to be served again
        if (attempts.bootCount != clock.bootCount()) {
            write(attempts.copy(lastAt = clock.elapsedMillis(), bootCount = clock.bootCount()))
            return wait
        }

        return (wait - (clock.elapsedMillis() - attempts.lastAt)).coerceIn(0, wait)
    }

    /** Must be called before checking a PIN, so that killing the app halfway does not give away a free try. */
    fun registerAttempt() {
        write(Attempts(read().count + 1, clock.elapsedMillis(), clock.bootCount()))
    }

    fun reset() {
        if (file.exists() && !file.delete()) {
            write(Attempts(0, clock.elapsedMillis(), clock.bootCount()))
        }
    }

    private fun read(): Attempts {
        if (!file.exists()) {
            return Attempts(0, 0, clock.bootCount())
        }

        return try {
            file.readData { Attempts(it.readInt(), it.readLong(), it.readInt()) }
        } catch (ignored: IOException) {
            // an unreadable counter must not turn into unlimited attempts
            Attempts(FREE_ATTEMPTS, clock.elapsedMillis(), clock.bootCount()).also(::write)
        }
    }

    private fun write(attempts: Attempts) {
        file.writeAtomically(syncDirectory = false) { output ->
            output.writeInt(attempts.count)
            output.writeLong(attempts.lastAt)
            output.writeInt(attempts.bootCount)
        }
        val parent = file.parentFile
        if (parent != null) {
            directorySync(parent)
        }
    }
}
