package com.librestatic.lightforge

import org.junit.Assert.*
import org.junit.Test

class OwnStoragePermissionTest {
    @Test
    fun permissionIsNeededFromAndroid17On() {
        assertFalse(ownStorageRequiresLanPermission(30))
        assertFalse(ownStorageRequiresLanPermission(36))
        assertTrue(ownStorageRequiresLanPermission(37))
        assertTrue(ownStorageRequiresLanPermission(38))
    }
}
