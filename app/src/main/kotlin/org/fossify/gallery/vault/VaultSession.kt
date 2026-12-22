package org.fossify.gallery.vault

/** Holds the master key while the vault is open. It is never written anywhere. */
internal class VaultSession {
    private var masterKey: ByteArray? = null

    val isUnlocked: Boolean
        @Synchronized get() = masterKey != null

    @Synchronized
    fun open(key: ByteArray) {
        lock()
        masterKey = key.copyOf()
    }

    @Synchronized
    fun lock() {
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
