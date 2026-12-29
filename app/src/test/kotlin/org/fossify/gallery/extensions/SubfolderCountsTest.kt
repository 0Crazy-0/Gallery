package org.fossify.gallery.extensions

import org.fossify.gallery.models.Directory
import org.junit.Assert.assertEquals
import org.junit.Test

class SubfolderCountsTest {
    private fun dir(path: String, mediaCnt: Int = 0, containsMediaFilesDirectly: Boolean = true) = Directory(
        id = null,
        path = path,
        tmb = "",
        name = path.substringAfterLast('/'),
        mediaCnt = mediaCnt,
        modified = 0L,
        taken = 0L,
        size = 0L,
        location = 0,
        types = 0,
        sortValue = "",
        subfoldersCount = 0,
        subfoldersMediaCount = mediaCnt,
        containsMediaFilesDirectly = containsMediaFilesDirectly
    )

    @Test
    fun emptyParentWithTwoSubfoldersCountsTwo() {
        val parent = dir("/storage/Album", mediaCnt = 0, containsMediaFilesDirectly = true)
        val sub1 = dir("/storage/Album/Sub1", mediaCnt = 5)
        val sub2 = dir("/storage/Album/Sub2", mediaCnt = 3)

        updateSubfolderCounts(
            children = arrayListOf(parent, sub1, sub2),
            parentDirs = arrayListOf(parent)
        )

        assertEquals(2, parent.subfoldersCount)
        assertEquals(8, parent.subfoldersMediaCount)
    }

    @Test
    fun parentWithLooseMediaAndTwoSubfoldersCountsTwo() {
        val parent = dir("/storage/Album", mediaCnt = 10, containsMediaFilesDirectly = true)
        val sub1 = dir("/storage/Album/Sub1", mediaCnt = 5)
        val sub2 = dir("/storage/Album/Sub2", mediaCnt = 3)

        updateSubfolderCounts(
            children = arrayListOf(parent, sub1, sub2),
            parentDirs = arrayListOf(parent)
        )

        assertEquals(2, parent.subfoldersCount)
        assertEquals(18, parent.subfoldersMediaCount)
    }

    @Test
    fun leafAndSingleSubfolderCounts() {
        val leaf = dir("/storage/Solo", mediaCnt = 4)
        updateSubfolderCounts(arrayListOf(leaf), arrayListOf(leaf))
        assertEquals(0, leaf.subfoldersCount)
        assertEquals(4, leaf.subfoldersMediaCount)

        val parent = dir("/storage/Parent", mediaCnt = 0)
        val onlyChild = dir("/storage/Parent/Child", mediaCnt = 6)
        updateSubfolderCounts(arrayListOf(parent, onlyChild), arrayListOf(parent))
        assertEquals(1, parent.subfoldersCount)
        assertEquals(6, parent.subfoldersMediaCount)
    }

    @Test
    fun grandchildAndSimilarPrefixSiblingDoNotInflateCount() {
        val parent = dir("/storage/Album", mediaCnt = 2)
        val sub1 = dir("/storage/Album/Sub1", mediaCnt = 4)
        val sub2 = dir("/storage/Album/Sub2", mediaCnt = 0, containsMediaFilesDirectly = false)
        val deep = dir("/storage/Album/Sub1/Deep", mediaCnt = 7)
        val sibling = dir("/storage/Album2", mediaCnt = 9)

        updateSubfolderCounts(
            children = arrayListOf(parent, sub1, sub2, deep, sibling),
            parentDirs = arrayListOf(parent, sibling)
        )

        assertEquals(2, parent.subfoldersCount)
        assertEquals(13, parent.subfoldersMediaCount)
        assertEquals(0, sibling.subfoldersCount)
        assertEquals(9, sibling.subfoldersMediaCount)
    }

    @Test
    fun mixedCasePathsMatchParentAndDirectChildren() {
        val parent = dir("/storage/Album", mediaCnt = 2)
        val selfDifferentCase = dir("/storage/album", mediaCnt = 2)
        val sub1 = dir("/storage/album/Sub1", mediaCnt = 5)
        val sub2 = dir("/storage/ALBUM/Sub2", mediaCnt = 3)
        val deep = dir("/storage/ALBUM/sub1/Deep", mediaCnt = 7)
        val sibling = dir("/storage/album2", mediaCnt = 9)

        updateSubfolderCounts(
            children = arrayListOf(parent, selfDifferentCase, sub1, sub2, deep, sibling),
            parentDirs = arrayListOf(parent, sibling)
        )

        assertEquals(2, parent.subfoldersCount)
        assertEquals(17, parent.subfoldersMediaCount)
        assertEquals(0, sibling.subfoldersCount)
        assertEquals(9, sibling.subfoldersMediaCount)
    }

    @Test
    fun mixedCaseSelfMatchDoesNotLeakIntoAncestor() {
        val parent = dir("/storage/Album", mediaCnt = 1)
        val nestedParent = dir("/storage/Album/Sub1", mediaCnt = 4)
        val nestedDifferentCase = dir("/storage/album/sub1", mediaCnt = 4)

        updateSubfolderCounts(
            children = arrayListOf(parent, nestedParent, nestedDifferentCase),
            parentDirs = arrayListOf(parent, nestedParent)
        )

        // Both nestedParent and its differently-cased duplicate resolve to nestedParent itself
        // rather than leaking into parent via prefix matching.
        assertEquals(0, parent.subfoldersCount)
        assertEquals(1, parent.subfoldersMediaCount)
        assertEquals(0, nestedParent.subfoldersCount)
        assertEquals(4, nestedParent.subfoldersMediaCount)
    }

    @Test
    fun virtualIntermediateDoesNotDoubleCountDescendantMedia() {
        val parent = dir("/s/P", mediaCnt = 0)
        val virtualChild = dir("/s/P/V", mediaCnt = 8, containsMediaFilesDirectly = false)
        val grandChild1 = dir("/s/P/V/A", mediaCnt = 5)
        val grandChild2 = dir("/s/P/V/B", mediaCnt = 3)

        updateSubfolderCounts(
            children = arrayListOf(parent, virtualChild, grandChild1, grandChild2),
            parentDirs = arrayListOf(parent)
        )

        assertEquals(1, parent.subfoldersCount)
        assertEquals(8, parent.subfoldersMediaCount)
    }

    @Test
    fun realIntermediateUnderVirtualChildStillCountsItsDescendant() {
        val parent = dir("/s/P", mediaCnt = 0)
        val virtualChild = dir("/s/P/V", mediaCnt = 8, containsMediaFilesDirectly = false)
        val realChild = dir("/s/P/V/A", mediaCnt = 5, containsMediaFilesDirectly = true)
        val otherChild = dir("/s/P/V/B", mediaCnt = 3, containsMediaFilesDirectly = true)
        val deepUnderReal = dir("/s/P/V/A/Deep", mediaCnt = 4, containsMediaFilesDirectly = true)

        updateSubfolderCounts(
            children = arrayListOf(parent, virtualChild, realChild, otherChild, deepUnderReal),
            parentDirs = arrayListOf(parent)
        )

        assertEquals(1, parent.subfoldersCount)
        assertEquals(12, parent.subfoldersMediaCount)
    }
}
