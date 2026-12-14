package org.fossify.gallery.interfaces

import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import java.io.File

interface DirectoryOperationsListener {
    fun refreshItems()

    fun deleteFolders(folders: ArrayList<File>, spaceMedia: List<Medium>, originatingSpaceId: String?)

    // must be called off the main thread
    fun scanRecycleBinMove(folders: List<File>): Set<String>

    fun recheckPinnedFolders()

    fun updateDirectories(directories: ArrayList<Directory>)

    fun onSpaceFoldersChanged() {}

    fun onFoldersAddedToSpace(spaceId: String, addedPaths: List<String>) {}
}
