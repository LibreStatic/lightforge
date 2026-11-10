package com.librestatic.lightforge

import android.content.pm.PackageManager
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportResumeTest {
    @Test fun cameraWithoutSerialMatchesOnVendorAndProduct() {
        assertTrue(cameraIdMatches("mtp:054c:0e3a", 0x054c, 0x0e3a, null))
        assertTrue(cameraIdMatches("mtp:054c:0e3a", 0x054c, 0x0e3a, "S123"))
        assertFalse(cameraIdMatches("mtp:054c:0e3a", 0x054c, 0x0e3b, null))
        assertFalse(cameraIdMatches("mtp:054c:0e3a", 0x04a9, 0x0e3a, null))
    }

    @Test fun rePluggedCameraMatchesBeforeItsSerialIsReadable() {
        assertTrue(cameraIdMatches("mtp:054c:0e3a:S123", 0x054c, 0x0e3a, null))
        assertTrue(cameraIdMatches("mtp:054c:0e3a:S123", 0x054c, 0x0e3a, " "))
        assertTrue(cameraIdMatches("mtp:054c:0e3a:S123", 0x054c, 0x0e3a, "S123"))
    }

    @Test fun anotherCameraOfTheSameModelDoesNotMatch() {
        assertFalse(cameraIdMatches("mtp:054c:0e3a:S123", 0x054c, 0x0e3a, "S999"))
        assertFalse(cameraIdMatches("mtp:054c:0e3a1:S123", 0x054c, 0x0e3a, null))
    }

    @Test fun attachActivityFollowsTheSetting() {
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, attachComponentState(true))
        assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, attachComponentState(false))
    }

    @Test fun clearDirectoryRemovesLeftoversAndKeepsTheDirectory() {
        val dir = Files.createTempDirectory("import-stage").toFile()
        try {
            File(dir, "import-a.tmp").writeText("x")
            File(dir, "nested").mkdirs()
            File(dir, "nested/mtp-1.tmp").writeText("y")
            clearDirectory(dir)
            assertTrue(dir.isDirectory)
            assertEquals(0, dir.list()!!.size)
            clearDirectory(File(dir, "missing"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
