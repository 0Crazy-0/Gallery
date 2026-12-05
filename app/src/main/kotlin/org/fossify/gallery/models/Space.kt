package org.fossify.gallery.models

data class Space(
    val id: String,
    val name: String,
    val folders: ArrayList<String> = ArrayList(),
    val excludedFolders: ArrayList<String>? = null,
    val files: ArrayList<String>? = null
) {
    fun hasContent(): Boolean = folders.isNotEmpty() || !files.isNullOrEmpty()
}
