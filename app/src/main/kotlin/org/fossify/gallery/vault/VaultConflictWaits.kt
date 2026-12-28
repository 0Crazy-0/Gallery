package org.fossify.gallery.vault

import java.util.concurrent.CompletableFuture

/**
 * The conflict questions a screen still has to answer. A transfer worker blocks on each one while holding the vault,
 * so closing this when the screen goes away skips them all, as a dialog that goes with it may never report back.
 */
internal class VaultConflictWaits {
    private val pending = HashSet<CompletableFuture<VaultConflictResolution>>()
    private var isClosed = false

    /**
     * Blocks the calling worker until the answer that [ask] receives is completed, or until [close] is called.
     * Only the first completion counts.
     */
    fun await(ask: (CompletableFuture<VaultConflictResolution>) -> Unit): VaultConflictResolution {
        val answer = CompletableFuture<VaultConflictResolution>()
        synchronized(this) {
            if (isClosed) {
                return VaultConflictResolution.SKIP
            }
            pending.add(answer)
        }

        return try {
            ask(answer)
            answer.get()
        } finally {
            synchronized(this) { pending.remove(answer) }
        }
    }

    /** Skips every question that is waiting, and any asked from now on. */
    @Synchronized
    fun close() {
        isClosed = true
        pending.forEach { it.complete(VaultConflictResolution.SKIP) }
    }
}
