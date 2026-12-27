package org.fossify.gallery.vault

import java.io.File
import java.io.IOException
import java.nio.file.Files

/** What became of an original that was to be deleted, as the vault holds a copy of it. */
internal sealed interface Retirement {
    /** It held exactly what was copied, and has been deleted. */
    data object Retired : Retirement

    /** It was no longer there. */
    data object Gone : Retirement

    /** It holds something else, so it was kept, at [path]. */
    data class Changed(val path: String) : Retirement

    /** It could not be deleted, so it was kept. */
    data object NotDeleted : Retirement

    /** It was kept, but could not get its name back. The copy in the vault has to stay for [reclaim] to be tried. */
    data object Stranded : Retirement
}

// hidden and without a media extension, so that no app shows it or writes to it
private fun File.retiringFile(id: String) = File(parentFile, ".vault-$id.retire")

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
        return if (exists()) Retirement.NotDeleted else Retirement.Gone
    }

    // something that had it open before the rename can still write into it, which shows in its date
    val modified = retiring.lastModified()
    val isSame = retiring.holds(sha256) && retiring.length() == size && retiring.lastModified() == modified
    if (isSame) {
        retiring.delete()
    }

    if (!retiring.exists()) {
        return if (isSame) Retirement.Retired else Retirement.Gone
    }

    val kept = retiring.moveBackTo(this) ?: return Retirement.Stranded
    platform.onRestored(kept.path)
    return if (isSame) Retirement.NotDeleted else Retirement.Changed(kept.path)
}

/**
 * Gives its name back to an original that [retire] was interrupted with. Returns false if that is still to be done,
 * in which case nothing can be concluded from [this] not being there.
 */
internal fun File.reclaim(id: String, platform: VaultPlatform): Boolean {
    val retiring = retiringFile(id)
    if (!retiring.isFile) {
        return true
    }

    val kept = if (platform.canModifyStorage()) retiring.moveBackTo(this) else null
    kept?.let { platform.onRestored(it.path) }
    return kept != null
}

/** Moves [this] to [original], or next to it if something else is there by now. Returns null if it could not. */
private fun File.moveBackTo(original: File): File? {
    val target = if (original.exists()) original.freeName() else original
    return try {
        // fails instead of replacing a file that has shown up in the meantime
        Files.move(toPath(), target.toPath())
        target
    } catch (ignored: IOException) {
        null
    }
}
