package org.fossify.gallery.helpers

import org.fossify.gallery.extensions.getDistinctPath
import org.fossify.gallery.extensions.matchesSpaceFolder
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.Space
import java.util.concurrent.ConcurrentHashMap

/**
 * Membership checks of one [space] for a whole media list. Resolving a canonical path hits the file system, so the paths
 * of the Space are resolved once and every folder is answered once. Meant for a single load, do not keep it around.
 */
class SpacePathMatcher(private val space: Space) {
    private class SpacePath(path: String) {
        val normalized = path.normalizeSpacePath()
        val distinct by lazy { path.getDistinctPath().normalizeSpacePath() }
    }

    private val includedFolders by lazy { space.folders.map { SpacePath(it) } }
    private val excludedFolders by lazy { space.excludedFolders.orEmpty().map { SpacePath(it) } }
    private val files by lazy { space.files.orEmpty().map { SpacePath(it) } }
    private val excludedFiles by lazy { space.excludedFiles.orEmpty().map { SpacePath(it) } }
    private val folderResults = ConcurrentHashMap<String, Boolean>()

    fun containsMedium(path: String, parentPath: String) =
        !isFileExcluded(path) && (containsFolder(parentPath) || containsFile(path))

    fun containsFolder(path: String): Boolean {
        if (path.isEmpty() || space.folders.isEmpty()) {
            return false
        }

        return folderResults.getOrPut(path) {
            val candidate = SpacePath(path)
            matchDepth(candidate, includedFolders) > matchDepth(candidate, excludedFolders)
        }
    }

    fun containsFile(path: String): Boolean {
        if (path.isEmpty() || files.isEmpty()) {
            return false
        }

        return matchesAnyFile(SpacePath(path), files)
    }

    fun isFileExcluded(path: String): Boolean {
        if (path.isEmpty() || excludedFiles.isEmpty()) {
            return false
        }

        return matchesAnyFile(SpacePath(path), excludedFiles)
    }

    private fun matchesAnyFile(candidate: SpacePath, list: List<SpacePath>): Boolean {
        return list.any {
            candidate.normalized.equals(it.normalized, ignoreCase = true) ||
                candidate.distinct.equals(it.distinct, ignoreCase = true)
        }
    }

    private fun matchDepth(candidate: SpacePath, folders: List<SpacePath>): Int {
        return folders.maxOfOrNull { folder ->
            when {
                matchesSpaceFolder(candidate.distinct, folder.distinct) -> folder.distinct.length
                matchesSpaceFolder(candidate.normalized, folder.normalized) -> folder.normalized.length
                else -> -1
            }
        } ?: -1
    }
}
