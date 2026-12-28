package org.fossify.gallery.vault

/** Holds the master key while the vault is open. It is never written anywhere. */
internal class VaultSession {
    private var masterKey: ByteArray? = null
    private var lockCount = 0L

    /** To be read before starting to authenticate, and handed to [open] so that a lock in between prevails. */
    val generation: Long
        @Synchronized get() = lockCount

    val isUnlocked: Boolean
        @Synchronized get() = masterKey != null

    /** Opens with a copy of [key], unless the vault was locked since [expectedGeneration] was read. */
    @Synchronized
    fun open(key: ByteArray, expectedGeneration: Long): Boolean {
        if (expectedGeneration != lockCount) {
            return false
        }

        wipe()
        masterKey = key.copyOf()
        return true
    }

    @Synchronized
    fun lock() {
        lockCount++
        wipe()
    }

    private fun wipe() {
        masterKey?.fill(0)
        masterKey = null
    }

    /** Runs [block] with a copy of the master key that is wiped afterwards. Returns null if the vault is locked. */
    fun <T> withMasterKey(block: (ByteArray) -> T): T? {
        val copy = synchronized(this) { masterKey?.copyOf() } ?: return null
        return try {
            block(copy)
        } finally {
            copy.fill(0)
        }
    }
}
