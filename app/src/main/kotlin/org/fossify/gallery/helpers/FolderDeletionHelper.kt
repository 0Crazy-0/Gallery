package org.fossify.gallery.helpers

import android.content.Context
import android.os.Build
import android.os.Environment
import org.fossify.commons.extensions.getStorageDirectories
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isAStorageRootFolder
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.otgPath
import org.fossify.commons.extensions.sdCardPath
import org.fossify.gallery.extensions.config
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.Locale

const val FOLDER_SCAN_ITEM_LIMIT = 500
private const val MAX_SAMPLE_NAMES = 3

data class SpecialFolderMatch(
    val path: String,
    val name: String,
    val isNested: Boolean
)

data class FolderDeletionInspection(
    val subfolderCount: Int,
    val subfolderCountCapped: Boolean,
    val sampleSubfolderNames: List<String>,
    val fileCount: Int,
    val fileCountCapped: Boolean,
    val specialFolders: List<SpecialFolderMatch>,
    // subfolders past the scan limit were skipped, so the files inside them are not part of fileCount
    val fileCountIncomplete: Boolean = false
) {
    val requiresSecondConfirmation: Boolean
        get() = subfolderCount > 0 || specialFolders.isNotEmpty()
}

data class NonMediaFiles(
    val count: Int,
    val countCapped: Boolean,
    val sampleNames: List<String>
)

data class RecycleBinScan(
    val binnedPaths: Set<String>,
    val skippedPaths: Set<String>
)

fun getSpecialDirectoryNames(): List<String> = buildList {
    add(Environment.DIRECTORY_DCIM)
    add(Environment.DIRECTORY_PICTURES)
    add(Environment.DIRECTORY_MOVIES)
    add(Environment.DIRECTORY_DOWNLOADS)
    add(Environment.DIRECTORY_MUSIC)
    add(Environment.DIRECTORY_DOCUMENTS)
    add(Environment.DIRECTORY_ALARMS)
    add(Environment.DIRECTORY_NOTIFICATIONS)
    add(Environment.DIRECTORY_RINGTONES)
    add(Environment.DIRECTORY_PODCASTS)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        add(Environment.DIRECTORY_AUDIOBOOKS)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Environment.DIRECTORY_RECORDINGS)
    }
}

fun resolveComparablePath(path: String): String {
    val normalized = path.trimEnd('/')
    if (normalized.isEmpty()) {
        return "/"
    }
    return try {
        File(normalized).canonicalPath.trimEnd('/').ifEmpty { "/" }
    } catch (_: IOException) {
        File(normalized).absolutePath.trimEnd('/').ifEmpty { "/" }
    }
}

fun getStorageRoots(context: Context): List<String> {
    val roots = LinkedHashMap<String, String>()
    fun addRoot(rawPath: String?) {
        val trimmed = rawPath?.trimEnd('/')?.takeIf { it.isNotEmpty() && it != "/" } ?: return
        val resolved = resolveComparablePath(trimmed)
        if (resolved != "/") {
            roots.putIfAbsent(resolved.lowercase(Locale.ROOT), resolved)
        }
    }

    context.getStorageDirectories().forEach(::addRoot)
    addRoot(context.internalStoragePath)
    addRoot(context.sdCardPath)
    addRoot(context.otgPath)
    addRoot(context.config.OTGPath)
    return roots.values.toList()
}

fun isProtectedSystemPath(
    path: String,
    storageRoots: List<String>,
    context: Context
): Boolean {
    if (context.isAStorageRootFolder(path)) {
        return true
    }

    val candidate = resolveComparablePath(path)
    if (candidate == "/") {
        return true
    }

    return storageRoots.any { rawRoot ->
        val root = resolveComparablePath(rawRoot)
        candidate.equals(root, ignoreCase = true) ||
            root.startsWith("$candidate/", ignoreCase = true) ||
            candidate.equals("$root/Android", ignoreCase = true) ||
            candidate.equals("$root/Android/data", ignoreCase = true) ||
            candidate.equals("$root/Android/obb", ignoreCase = true)
    }
}

fun findSpecialFoldersIn(
    folder: File,
    storageRoots: List<String>
): List<SpecialFolderMatch> {
    val base = resolveComparablePath(folder.absolutePath)
    val specialNames = getSpecialDirectoryNames()
    val matches = LinkedHashMap<String, SpecialFolderMatch>()
    storageRoots.forEach { rawRoot ->
        val root = resolveComparablePath(rawRoot)
        specialNames.forEach { dirName ->
            val specialPath = "$root/$dirName"
            val isExact = specialPath.equals(base, ignoreCase = true)
            val isNested = !isExact &&
                specialPath.startsWith("$base/", ignoreCase = true) &&
                File(specialPath).exists()
            if (isExact || isNested) {
                val key = specialPath.lowercase(Locale.ROOT)
                if (!matches.containsKey(key)) {
                    matches[key] = SpecialFolderMatch(
                        path = specialPath,
                        name = File(specialPath).name,
                        isNested = isNested
                    )
                }
            }
        }
    }
    return matches.values.toList()
}

fun inspectFoldersForDeletion(
    context: Context,
    folders: List<File>,
    storageRoots: List<String> = getStorageRoots(context)
): FolderDeletionInspection {
    val uniqueRoots = deduplicateRootFolders(folders)
    val specialMatches = LinkedHashMap<String, SpecialFolderMatch>()
    uniqueRoots.forEach { folder ->
        findSpecialFoldersIn(folder, storageRoots).forEach { match ->
            specialMatches.putIfAbsent(match.path.lowercase(Locale.ROOT), match)
        }
    }

    var subfolderCount = 0
    var subfolderCountCapped = false
    var fileCount = 0
    var fileCountCapped = false
    var fileCountIncomplete = false
    val sampleSubfolderNames = ArrayList<String>(MAX_SAMPLE_NAMES)
    val queue = ArrayDeque<File>()

    uniqueRoots.forEach { root ->
        val children = root.listFiles() ?: return@forEach
        children.forEach { child ->
            if (isSafeSubdirectory(child)) {
                if (subfolderCount < FOLDER_SCAN_ITEM_LIMIT) {
                    subfolderCount++
                    if (sampleSubfolderNames.size < MAX_SAMPLE_NAMES && child.name !in sampleSubfolderNames) {
                        sampleSubfolderNames.add(child.name)
                    }
                    queue.addLast(child)
                } else {
                    subfolderCountCapped = true
                    fileCountIncomplete = true
                }
            } else if (!child.isDirectory) {
                if (fileCount < FOLDER_SCAN_ITEM_LIMIT) {
                    fileCount++
                } else {
                    fileCountCapped = true
                }
            }
        }
    }

    while (queue.isNotEmpty() && !(subfolderCountCapped && fileCountCapped)) {
        val dir = queue.removeFirst()
        val children = dir.listFiles() ?: continue
        for (child in children) {
            if (isSafeSubdirectory(child)) {
                if (subfolderCount < FOLDER_SCAN_ITEM_LIMIT) {
                    subfolderCount++
                    if (sampleSubfolderNames.size < MAX_SAMPLE_NAMES && child.name !in sampleSubfolderNames) {
                        sampleSubfolderNames.add(child.name)
                    }
                    queue.addLast(child)
                } else {
                    subfolderCountCapped = true
                    fileCountIncomplete = true
                }
            } else if (!child.isDirectory) {
                if (fileCount < FOLDER_SCAN_ITEM_LIMIT) {
                    fileCount++
                } else {
                    fileCountCapped = true
                }
            }

            if (subfolderCountCapped && fileCountCapped) {
                break
            }
        }
    }

    return FolderDeletionInspection(
        subfolderCount = subfolderCount,
        subfolderCountCapped = subfolderCountCapped,
        sampleSubfolderNames = sampleSubfolderNames,
        fileCount = fileCount,
        fileCountCapped = fileCountCapped,
        specialFolders = specialMatches.values.toList(),
        fileCountIncomplete = fileCountIncomplete
    )
}

// true when a direct child of the folders is deleted for good instead of being moved to the bin, so it is meant for
// folders without subfolders. A folder that can't be listed counts as true, as its content is unknown
fun RecycleBinScan.leavesFilesOut(folders: List<File>): Boolean {
    return folders.any { folder ->
        // skipped folders and files are left intact, so nothing is lost with them
        folder.absolutePath !in skippedPaths && folder.listFiles()?.any {
            it.absolutePath !in binnedPaths && it.absolutePath !in skippedPaths
        } != false
    }
}

// non-media files that would be deleted for good. keptPaths are left intact by the deletion, and locked
// subfolders are left out so the names of their files are not revealed
fun findNonMediaFiles(context: Context, folders: List<File>, keptPaths: Set<String>): NonMediaFiles {
    var count = 0
    var countCapped = false
    val sampleNames = ArrayList<String>(MAX_SAMPLE_NAMES)
    val queue = ArrayDeque(deduplicateRootFolders(folders).filterNot { it.absolutePath in keptPaths })

    while (queue.isNotEmpty() && !countCapped) {
        val children = queue.removeFirst().listFiles() ?: continue
        for (child in children) {
            if (child.absolutePath in keptPaths) {
                continue
            }

            if (isSafeSubdirectory(child)) {
                if (!context.config.isFolderProtected(child.absolutePath)) {
                    queue.addLast(child)
                }
            } else if (!child.isDirectory && !child.absolutePath.isMediaFile()) {
                if (count == FOLDER_SCAN_ITEM_LIMIT) {
                    countCapped = true
                    break
                }

                count++
                if (sampleNames.size < MAX_SAMPLE_NAMES && child.name !in sampleNames) {
                    sampleNames.add(child.name)
                }
            }
        }
    }

    return NonMediaFiles(count, countCapped, sampleNames)
}

private fun isSafeSubdirectory(file: File): Boolean {
    return file.isDirectory && !Files.isSymbolicLink(file.toPath())
}

private fun deduplicateRootFolders(folders: List<File>): List<File> {
    val resolved = folders
        .filter { it.isDirectory }
        .map { it to resolveComparablePath(it.absolutePath) }
        .distinctBy { it.second.lowercase(Locale.ROOT) }
        .sortedBy { it.second.length }

    val roots = ArrayList<File>(resolved.size)
    val rootPaths = ArrayList<String>(resolved.size)
    resolved.forEach { (file, path) ->
        val isDescendant = rootPaths.any { parent ->
            path.startsWith("$parent/", ignoreCase = true)
        }
        if (!isDescendant) {
            roots.add(file)
            rootPaths.add(path)
        }
    }
    return roots
}
