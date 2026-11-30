package org.fossify.gallery.models

data class SpaceBrowsingState(
    val openedDirectory: String = "",
    val openedSubfolders: ArrayList<String> = arrayListOf(""),
    val mainScrollPosition: ScrollPositionState? = null,
    val directoryScrollPosition: ScrollPositionState? = null
)
