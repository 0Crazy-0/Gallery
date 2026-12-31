package org.fossify.gallery.interfaces

import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import java.io.File

interface DirectoryOperationsListener {
    fun refreshItems()

    // showHidden must be the value the confirmation was built with, it decides what is binned and what is lost
    fun deleteFolders(
        folders: ArrayList<File>,
        spaceMedia: List<Medium>,
        originatingSpaceId: String?,
        showHidden: Boolean
    )

    // must be called off the main thread
    fun scanRecycleBinMove(folders: List<File>, showHidden: Boolean): Set<String>

    fun recheckPinnedFolders()

    fun updateDirectories(directories: ArrayList<Directory>)

    // only called while hidden items are not shown, so the folder has to disappear from the screen
    fun onFolderHidden(path: String) {}

    fun onSpaceFoldersChanged() {}

    fun onFoldersAddedToSpace(spaceId: String, addedPaths: List<String>) {}
}
