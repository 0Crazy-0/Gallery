package org.fossify.gallery.models

data class SpaceBrowsingState(
    val openedDirectory: String = "",
    val openedSubfolders: ArrayList<String> = arrayListOf("")
)
