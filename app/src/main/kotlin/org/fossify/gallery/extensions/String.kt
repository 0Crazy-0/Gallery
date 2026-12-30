package org.fossify.gallery.extensions

import android.os.Environment
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.helpers.NOMEDIA
import org.fossify.commons.helpers.isRPlus
import org.fossify.gallery.helpers.SpacePathMatcher
import org.fossify.gallery.models.Space
import java.io.File
import java.io.IOException
import java.util.Locale

fun String.isThisOrParentIncluded(includedPaths: MutableSet<String>) =
    includedPaths.any { equals(it, true) } || includedPaths.any { "$this/".startsWith("$it/", true) }

fun String.isThisOrParentExcluded(excludedPaths: MutableSet<String>) =
    excludedPaths.any { equals(it, true) } || excludedPaths.any { "$this/".startsWith("$it/", true) }

// cache which folders contain .nomedia files to avoid checking them over and over again
fun String.shouldFolderBeVisible(
    excludedPaths: MutableSet<String>, includedPaths: MutableSet<String>, showHidden: Boolean,
    folderNoMediaStatuses: HashMap<String, Boolean>, callback: (path: String, hasNoMedia: Boolean) -> Unit
): Boolean {
    if (isEmpty() || isBurstFolder()) {
        return false
    }

    val filename = File(this).name

    if (!showHidden && filename.startsWith('.')) {
        return false
    } else if (includedPaths.contains(this)) {
        return true
    }

    val containsNoMedia = !showHidden &&
        (folderNoMediaStatuses.getOrElse("$this/$NOMEDIA") { false } || ((!isRPlus() || isExternalStorageManager()) && File(this, NOMEDIA).exists()))

    return when {
        containsNoMedia -> false
        excludedPaths.contains(this) -> false
        isThisOrParentIncluded(includedPaths) -> true
        isThisOrParentExcluded(excludedPaths) -> false
        !showHidden -> {
            var containsNoMediaOrDot = contains("/.")
            if (!containsNoMediaOrDot) {
                var curPath = this
                for (i in 0 until count { it == '/' } - 1) {
                    curPath = curPath.substringBeforeLast('/')
                    val pathToCheck = "$curPath/$NOMEDIA"
                    if (folderNoMediaStatuses.contains(pathToCheck)) {
                        if (folderNoMediaStatuses[pathToCheck] == true) {
                            containsNoMediaOrDot = true
                            break
                        }
                    } else {
                        val noMediaExists = folderNoMediaStatuses.getOrElse(pathToCheck) { false } || File(pathToCheck).exists()
                        callback(pathToCheck, noMediaExists)
                        if (noMediaExists) {
                            containsNoMediaOrDot = true
                            break
                        }
                    }
                }
            }
            !containsNoMediaOrDot
        }
        else -> true
    }
}

// recognize /sdcard/DCIM as the same folder as /storage/emulated/0/DCIM
fun String.getDistinctPath(): String {
    return try {
        File(this).canonicalPath.lowercase(Locale.getDefault())
    } catch (e: IOException) {
        lowercase(Locale.getDefault())
    }
}

fun String.isDownloadsFolder() = equals(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).toString(), true)

fun String.isThisOrParentFolderHidden(): Boolean {
    var curFile = File(this)
    while (true) {
        if (curFile.isHidden) {
            return true
        }

        curFile = curFile.parentFile ?: break
        if (curFile.absolutePath == "/") {
            break
        }
    }
    return false
}

fun String.normalizeSpacePath(): String = if (length > 1) trimEnd('/') else this

// resolving a canonical path hits the file system, so each path of a list being compacted is resolved only once
private class CompactablePath(val normalized: String) {
    val distinct by lazy { normalized.getDistinctPath().normalizeSpacePath() }

    fun isInside(folder: CompactablePath) =
        matchesSpaceFolder(normalized, folder.normalized) || matchesSpaceFolder(distinct, folder.distinct)
}

fun Collection<String>.compactSpaceFolders(
    excludedFolders: Collection<String> = emptyList()
): ArrayList<String> {
    val normalized = map { it.normalizeSpacePath() }
        .filter { it.isNotEmpty() }
        .map { CompactablePath(it) }
        .distinctBy { it.distinct }
    val normalizedExcluded = excludedFolders
        .map { it.normalizeSpacePath() }
        .filter { it.isNotEmpty() }
        .map { CompactablePath(it) }

    return normalized.filter { candidate ->
        normalized.none { other ->
            !other.normalized.equals(candidate.normalized, ignoreCase = true) &&
                candidate.isInside(other) &&
                normalizedExcluded.none { excluded ->
                    candidate.isInside(excluded) &&
                        !other.isInside(excluded) &&
                        !excluded.isInside(candidate)
                }
        }
    }.mapTo(ArrayList()) { it.normalized }
}

fun String.isPathInSpace(space: Space) = SpacePathMatcher(space).containsFolder(this)

fun String.isPathInSpace(spaceFolders: Collection<String>): Boolean {
    if (isEmpty() || spaceFolders.isEmpty()) {
        return false
    }

    val normalizedPath = normalizeSpacePath()
    val distinctPath = getDistinctPath().normalizeSpacePath()
    return spaceFolders.any { folder ->
        matchesSpaceFolder(normalizedPath, folder.normalizeSpacePath()) ||
            matchesSpaceFolder(distinctPath, folder.getDistinctPath().normalizeSpacePath())
    }
}

internal fun matchesSpaceFolder(candidatePath: String, spaceFolder: String): Boolean {
    if (spaceFolder.isEmpty()) {
        return false
    }
    if (spaceFolder == "/") {
        return candidatePath.startsWith("/")
    }
    return candidatePath.equals(spaceFolder, ignoreCase = true) ||
        "$candidatePath/".startsWith("$spaceFolder/", ignoreCase = true)
}

fun String.isFileInSpace(space: Space) = SpacePathMatcher(space).containsFile(this)

fun String.isMediumInSpace(space: Space) = SpacePathMatcher(space).containsMedium(this, getParentPath())
