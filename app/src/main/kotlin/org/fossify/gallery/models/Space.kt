package org.fossify.gallery.models

data class Space(
    val id: String,
    val name: String,
    val folders: ArrayList<String> = ArrayList(),
    val excludedFolders: ArrayList<String>? = null,
    val files: ArrayList<String>? = null,
    val excludedFiles: ArrayList<String>? = null,
    val groupDirectSubfolders: Boolean = false,
    val showAll: Boolean = false
) {
    fun hasContent(): Boolean = folders.isNotEmpty() || !files.isNullOrEmpty()
}
