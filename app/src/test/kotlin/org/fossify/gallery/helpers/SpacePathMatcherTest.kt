package org.fossify.gallery.helpers

import org.fossify.gallery.models.Space
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpacePathMatcherTest {
    @Test
    fun excludedFileIsHiddenWhileSiblingInIncludedFolderStaysVisible() {
        val space = Space(
            id = "space-a",
            name = "A",
            folders = arrayListOf("/storage/Pictures"),
            excludedFiles = arrayListOf("/storage/Pictures/moved.jpg")
        )
        val matcher = SpacePathMatcher(space)

        assertTrue(matcher.isFileExcluded("/storage/Pictures/moved.jpg"))
        assertFalse(matcher.containsMedium("/storage/Pictures/moved.jpg", "/storage/Pictures"))
        assertFalse(matcher.isFileExcluded("/storage/Pictures/keep.jpg"))
        assertTrue(matcher.containsMedium("/storage/Pictures/keep.jpg", "/storage/Pictures"))
    }

    @Test
    fun excludedFileMatchesCaseInsensitivelyAndOverridesExplicitFilesEntry() {
        val space = Space(
            id = "space-a",
            name = "A",
            folders = arrayListOf("/storage/Pictures"),
            files = arrayListOf("/storage/Pictures/moved.jpg"),
            excludedFiles = arrayListOf("/storage/pictures/MOVED.JPG")
        )
        val matcher = SpacePathMatcher(space)

        assertTrue(matcher.isFileExcluded("/storage/Pictures/moved.jpg"))
        assertFalse(matcher.containsMedium("/storage/Pictures/moved.jpg", "/storage/Pictures"))
    }

    @Test
    fun looseFileInExcludedSubfolderRemainsVisibleUnlessExcluded() {
        val space = Space(
            id = "space-a",
            name = "A",
            folders = arrayListOf("/storage/Pictures"),
            excludedFolders = arrayListOf("/storage/Pictures/Private"),
            files = arrayListOf("/storage/Pictures/Private/hero.jpg")
        )
        val matcher = SpacePathMatcher(space)

        assertFalse(matcher.containsFolder("/storage/Pictures/Private"))
        assertTrue(matcher.containsMedium("/storage/Pictures/Private/hero.jpg", "/storage/Pictures/Private"))
        assertFalse(matcher.containsMedium("/storage/Pictures/Private/other.jpg", "/storage/Pictures/Private"))
    }
}
