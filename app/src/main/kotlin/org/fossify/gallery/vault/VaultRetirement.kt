package org.fossify.gallery.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files

// the longest name, in bytes, that the file systems of the primary storage take
private const val MAX_NAME_BYTES = 255
private const val MARK_ID_LENGTH = 8

/** What became of an original that was to be deleted, as the vault holds a copy of it. */
internal sealed interface Retirement {
    /** It held exactly what was copied, and has been deleted. */
    data object Retired : Retirement

    /** It was no longer there. */
    data object Gone : Retirement

    /** It holds something else, so it was kept, at [path]. */
    data class Changed(val path: String) : Retirement

    /** It could not be deleted, so it was kept, at [path]. */
    data class NotDeleted(val path: String) : Retirement

    /**
     * It is not settled: what was kept could not be given a name again, or the outcome is not sure to survive a power
     * loss. The copy in the vault has to stay for [reclaim] to be tried.
     */
    data object Stranded : Retirement
}

// hidden and without a media extension, so that no app shows it or writes to it
private fun File.retiringFile(id: String) = File(parentFile, ".vault-$id.retire")

/** Whether [name] is that of an original that a move has hidden. */
internal fun isRetiringName(name: String) = name.startsWith(".vault-") && name.endsWith(".retire")

/**
 * The name that [this] gets if it has to show up again after having been hidden. It is never the name it had, or any
 * other that something else could pick: Android has no rename that is sure not to replace, so whatever got created
 * there at the same time would be lost. Being made from [id], it can be found again after an interruption.
 */
internal fun File.restoredFile(id: String): File {
    val mark = " (vault-${id.take(MARK_ID_LENGTH)})"
    if (mark in name) {
        return this
    }

    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val extension = name.substring(dot)
    var base = name.substring(0, dot)
    while (base.isNotEmpty() && "$base$mark$extension".toByteArray().size > MAX_NAME_BYTES) {
        base = base.substring(0, base.offsetByCodePoints(base.length, -1))
    }

    return File(parentFile, "$base$mark$extension")
}

/**
 * Deletes [this] only if what gets deleted holds [sha256]. Whatever is put at a path after it has been checked would be
 * deleted in its place, so the file is renamed first and then checked under a name that nothing else looks for.
 */
internal fun File.retire(id: String, sha256: String, size: Long, platform: VaultPlatform): Retirement {
    // what is plainly something else is not even moved
    if (length() != size) {
        return if (exists()) Retirement.Changed(path) else Retirement.Gone
    }

    val retiring = retiringFile(id)
    if (retiring.exists() || !renameTo(retiring)) {
        return if (exists()) Retirement.NotDeleted(path) else Retirement.Gone
    }

    // something that had it open before the rename can still write into it, which shows in its date
    val modified = retiring.lastModified()
    val isSame = retiring.holds(sha256) && retiring.length() == size && retiring.lastModified() == modified
    if (isSame) {
        retiring.delete()
    }

    if (!retiring.exists()) {
        return when {
            !isSame -> Retirement.Gone
            // a power loss could bring the file back after all that would get it deleted again had been dropped
            trySyncParent() -> Retirement.Retired
            else -> Retirement.Stranded
        }
    }

    val kept = retiring.restoreAs(restoredFile(id), platform) ?: return Retirement.Stranded
    return if (isSame) Retirement.NotDeleted(kept.path) else Retirement.Changed(kept.path)
}

/**
 * Returns where the original that was at [this] is to be looked for. That is [this], unless [retire] was interrupted
 * or could not delete it, in which case it gets, or already has, the name of [restoredFile]. Returns null if it is
 * still hidden, not sure to stay where it is, or storage cannot be accessed, in which case nothing can be concluded
 * from what is at [this].
 */
internal fun File.reclaim(id: String, platform: VaultPlatform): File? {
    // without access, a hidden original looks just like one that was deleted
    if (!platform.canModifyStorage()) {
        return null
    }

    val retiring = retiringFile(id)
    val restored = restoredFile(id)
    if (retiring.isFile) {
        return retiring.restoreAs(restored, platform)
    }

    return when {
        !restored.isFile -> this
        // it may have been put there right before an interruption, or before a sync that failed
        restored.trySyncParent() -> restored
        else -> null
    }
}

/** Moves [this] to [target]. Returns null if it could not, or if the new name is not sure to survive a power loss. */
private fun File.restoreAs(target: File, platform: VaultPlatform): File? {
    try {
        // no more than a precaution here, as the check for an existing file is not atomic with the rename
        Files.move(toPath(), target.toPath())
    } catch (ignored: IOException) {
        return null
    }

    platform.onRestored(target.path)
    return target.takeIf { it.trySyncParent() }
}
