package org.fossify.gallery.vault

import java.io.File

/** What the parts of the vault share. */
internal class VaultEnvironment(
    directory: File,
    clock: VaultClock,
    val hardware: VaultHardwareKeys,
    pinIterations: Int,
    directorySync: (File) -> Boolean = File::trySyncDirectory
) {
    val store = VaultKeyStore(directory, directorySync)
    val limiter = VaultAttemptLimiter(directory, clock) { dir ->
        if (!directorySync(dir)) {
            return@VaultAttemptLimiter
        }
    }
    val wrapper = VaultKeyWrapper(hardware, pinIterations)
    val session = VaultSession()
}
