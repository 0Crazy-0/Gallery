package org.fossify.gallery.extensions

import android.os.Environment
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.helpers.NOMEDIA
import org.fossify.commons.helpers.isRPlus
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

    val containsNoMedia = if (showHidden) {
        false
    } else {
        folderNoMediaStatuses.getOrElse("$this/$NOMEDIA") { false } || ((!isRPlus() || isExternalStorageManager()) && File(this, NOMEDIA).exists())
    }

    return if (!showHidden && containsNoMedia) {
        false
    } else if (excludedPaths.contains(this)) {
        false
    } else if (isThisOrParentIncluded(includedPaths)) {
        true
    } else if (isThisOrParentExcluded(excludedPaths)) {
        false
    } else if (!showHidden) {
        var containsNoMediaOrDot = containsNoMedia || contains("/.")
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
                    val noMediaExists = folderNoMediaStatuses.getOrElse(pathToCheck, { false }) || File(pathToCheck).exists()
                    callback(pathToCheck, noMediaExists)
                    if (noMediaExists) {
                        containsNoMediaOrDot = true
                        break
                    }
                }
            }
        }
        !containsNoMediaOrDot
    } else {
        true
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

fun Collection<String>.compactSpaceFolders(
    excludedFolders: Collection<String> = emptyList()
): ArrayList<String> {
    val normalized = map { it.normalizeSpacePath() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.getDistinctPath().normalizeSpacePath() }
    val normalizedExcluded = excludedFolders
        .map { it.normalizeSpacePath() }
        .filter { it.isNotEmpty() }

    return normalized.filter { candidate ->
        normalized.none { other ->
            !other.equals(candidate, ignoreCase = true) &&
                candidate.isPathInSpace(listOf(other)) &&
                normalizedExcluded.none { excluded ->
                    candidate.isPathInSpace(listOf(excluded)) &&
                        !other.isPathInSpace(listOf(excluded)) &&
                        !excluded.isPathInSpace(listOf(candidate))
                }
        }
    }.toCollection(ArrayList())
}

fun String.isPathInSpace(space: Space): Boolean {
    if (isEmpty() || space.folders.isEmpty()) {
        return false
    }

    val normalizedPath = normalizeSpacePath()
    val distinctPath = getDistinctPath().normalizeSpacePath()
    val maxMatchLength: (Collection<String>) -> Int = { paths ->
        paths.maxOfOrNull { folder ->
            val normalizedFolder = folder.normalizeSpacePath()
            val distinctFolder = folder.getDistinctPath().normalizeSpacePath()
            when {
                matchesSpaceFolder(distinctPath, distinctFolder) -> distinctFolder.length
                matchesSpaceFolder(normalizedPath, normalizedFolder) -> normalizedFolder.length
                else -> -1
            }
        } ?: -1
    }

    val includedDepth = maxMatchLength(space.folders)
    if (includedDepth < 0) {
        return false
    }
    return includedDepth > maxMatchLength(space.excludedFolders.orEmpty())
}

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

private fun matchesSpaceFolder(candidatePath: String, spaceFolder: String): Boolean {
    if (spaceFolder.isEmpty()) {
        return false
    }
    if (spaceFolder == "/") {
        return candidatePath.startsWith("/")
    }
    return candidatePath.equals(spaceFolder, ignoreCase = true) ||
        "$candidatePath/".startsWith("$spaceFolder/", ignoreCase = true)
}

fun String.isFileInSpace(space: Space): Boolean {
    val spaceFiles = space.files
    if (isEmpty() || spaceFiles.isNullOrEmpty()) {
        return false
    }

    val normalizedPath = normalizeSpacePath()
    val distinctPath = getDistinctPath().normalizeSpacePath()
    return spaceFiles.any { filePath ->
        val normalizedFile = filePath.normalizeSpacePath()
        val distinctFile = filePath.getDistinctPath().normalizeSpacePath()
        normalizedPath.equals(normalizedFile, ignoreCase = true) ||
            distinctPath.equals(distinctFile, ignoreCase = true)
    }
}
