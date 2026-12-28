package org.fossify.gallery.vault

import java.io.File

internal enum class VaultOutcome {
    MOVED,
    SKIPPED,
    NO_PERMISSION,
    UNSUPPORTED_LOCATION,
    NOT_ENOUGH_SPACE,
    SOURCE_MISSING,
    SOURCE_CHANGED,
    COPY_FAILED,
    DELETE_FAILED,

    /** Restored, but it could not be confirmed that the file will stay there, so it is in the vault too. */
    RESTORED_NOT_SYNCED
}

internal data class VaultTransferResult(val path: String, val outcome: VaultOutcome)

private val NOT_FAILURES = setOf(VaultOutcome.MOVED, VaultOutcome.SKIPPED, VaultOutcome.RESTORED_NOT_SYNCED)

/**
 * What happened to each file. Files left out by cancelling are not listed. [renamed] are the paths of those that could
 * not be moved and are no longer under the name they had.
 */
internal class VaultTransferReport(val results: List<VaultTransferResult>, val renamed: List<String> = emptyList()) {
    val moved get() = results.count { it.outcome == VaultOutcome.MOVED }
    val notSynced get() = results.count { it.outcome == VaultOutcome.RESTORED_NOT_SYNCED }
    val failures get() = results.filter { it.outcome !in NOT_FAILURES }
}

internal interface VaultTransferListener {
    fun isCancelled(): Boolean = false

    fun onProgress(done: Int, total: Int) = Unit
}

internal enum class VaultConflictResolution { SKIP, OVERWRITE, KEEP_BOTH }

/** Asked before restoring onto a name that is taken. Nothing is ever overwritten without its say so. */
internal fun interface VaultConflictResolver {
    fun resolve(existing: File): VaultConflictResolution
}

internal fun <T> transferEach(
    entries: List<T>,
    listener: VaultTransferListener,
    transfer: (T) -> VaultTransferResult
): VaultTransferReport {
    val results = ArrayList<VaultTransferResult>(entries.size)
    for (entry in entries) {
        if (listener.isCancelled()) {
            break
        }

        results.add(transfer(entry))
        listener.onProgress(results.size, entries.size)
    }

    return VaultTransferReport(results)
}
