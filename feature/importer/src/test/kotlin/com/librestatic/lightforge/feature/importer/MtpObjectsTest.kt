package com.librestatic.lightforge.feature.importer

import org.junit.Assert.assertEquals
import org.junit.Test

class MtpObjectsTest {
    private fun folder(handle: Int, parent: Int) = MtpObject(handle, "F$handle", 0, 0, isAssociation = true, parent = parent)
    private fun photo(handle: Int, parent: Int) = MtpObject(handle, "IMG_$handle.JPG", 1, 0, isAssociation = false, parent = parent)

    private val objects = listOf(folder(1, 0), folder(2, 1), folder(3, 1), photo(4, 2), photo(5, 3), folder(6, 1))
    private val byHandle = objects.associateBy { it.handle }

    @Test
    fun aDeviceThatOnlyListsTheTopIsReadFolderByFolder() {
        val children = { folder: Int -> objects.filter { it.parent == folder }.map { it.handle }.toIntArray() }
        assertEquals(objects.toSet(), mtpObjects(children, byHandle::get).toSet())
    }

    @Test
    fun aDeviceThatListsEverythingIsOnlyAskedAboutItsEmptyFolders() {
        val asked = mutableListOf<Int>()
        val listed = mtpObjects({ folder ->
            asked += folder
            if (folder == 0) byHandle.keys.toIntArray() else IntArray(0)
        }, byHandle::get)
        assertEquals(objects, listed)
        assertEquals(listOf(0, 6), asked)
    }

    @Test
    fun aFolderThatListsItselfDoesNotLoop() {
        assertEquals(listOf(folder(1, 0)), mtpObjects({ intArrayOf(1) }, { folder(1, 0) }))
    }
}
