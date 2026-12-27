package org.fossify.gallery.vault

import java.io.File
import java.nio.file.Files

internal class VaultPlannedFile(val file: File, val type: Int, val albumPath: String?)

/**
 * Exactly what is going to be moved, to be confirmed by the user. Files that show up afterwards are not part of it.
 * [folders] become albums, and every folder comes before the ones inside it. [readFolders] are the paths of those gone
 * through that could be listed, along with all under them, whether they hold media or not. Links are not followed.
 */
internal class VaultImportPlan(
    val folders: List<File>,
    val files: List<VaultPlannedFile>,
    val skippedFiles: Int,
    val readFolders: Set<String> = emptySet()
) {
    val subfolderCount get() = (folders.size - 1).coerceAtLeast(0)
}

internal class VaultImportPlanner(private val platform: VaultPlatform) {

    /** Takes [folder] with everything under it, hidden or not. Null if it is not on the primary storage. */
    fun planAlbum(folder: File): VaultImportPlan? {
        if (!isSupported(folder) || !folder.isDirectory) {
            return null
        }

        val scan = Scan()
        scan.visit(folder.absoluteFile)
        return VaultImportPlan(scan.folders, scan.files, scan.skippedFiles, scan.readFolders)
    }

    /** Takes loose photos and videos. Null if any of them is not on the primary storage. */
    fun planFiles(files: List<File>): VaultImportPlan? {
        if (!files.all(::isSupported)) {
            return null
        }

        val distinct = files.map { it.absoluteFile }.distinct()
        val media = distinct.mapNotNull { file ->
            platform.mediaType(file)?.takeIf { file.isFile }?.let { VaultPlannedFile(file, it, albumPath = null) }
        }
        return VaultImportPlan(emptyList(), media, distinct.size - media.size)
    }

    /**
     * Looks at [folders] again, as files can arrive while a move goes on. Returns those of them that certainly have no
     * photo or video left under them, neither in sight nor hidden by a move. Links are not followed.
     */
    fun cleared(folders: Set<String>): Set<String> {
        if (!platform.canModifyStorage()) {
            return emptySet()
        }

        val known = HashMap<String, Boolean>()
        return folders.filterTo(HashSet()) { isClear(File(it), known) }
    }

    private fun isClear(folder: File, known: MutableMap<String, Boolean>): Boolean {
        return known.getOrPut(folder.path) {
            !folder.exists() || folder.listFiles()?.all { child ->
                when {
                    Files.isSymbolicLink(child.toPath()) -> true
                    child.isDirectory -> isClear(child, known)
                    else -> !isRetiringName(child.name) && platform.mediaType(child) == null
                }
            } == true
        }
    }

    private fun isSupported(file: File): Boolean {
        return file.absolutePath.startsWith(platform.storageRoot.absolutePath + File.separator)
    }

    private inner class Scan {
        val folders = ArrayList<File>()
        val files = ArrayList<VaultPlannedFile>()
        var skippedFiles = 0
        val readFolders = HashSet<String>()
        private var unreadCount = 0

        /** Returns whether there is any photo or video in [folder] or further down. */
        fun visit(folder: File): Boolean {
            val position = folders.size
            val unreadBefore = unreadCount
            var holdsMedia = false
            val children = folder.listFiles()
            if (children == null) {
                unreadCount++
            }
            children.orEmpty().sortedBy { it.name }.forEach { child ->
                val isLink = Files.isSymbolicLink(child.toPath())
                if (!isLink && child.isDirectory) {
                    holdsMedia = visit(child) || holdsMedia
                    return@forEach
                }

                val type = platform.mediaType(child)
                if (!isLink && type != null) {
                    files.add(VaultPlannedFile(child, type, folder.absolutePath))
                    holdsMedia = true
                } else {
                    skippedFiles++
                }
            }

            if (holdsMedia) {
                folders.add(position, folder)
            }
            if (unreadCount == unreadBefore) {
                readFolders.add(folder.path)
            }

            return holdsMedia
        }
    }
}
