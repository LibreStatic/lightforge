package com.librestatic.lightforge.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalBackupServersNoteTest {
    @Test
    fun theNoteFollowsTheChoiceOfIncludingTheOrganization() {
        assertEquals(R.string.local_backup_holds_servers, serversNote(canIncludeOrganization = true, includesOrganization = true))
        assertEquals(R.string.local_backup_without_servers, serversNote(canIncludeOrganization = true, includesOrganization = false))
        assertNull(serversNote(canIncludeOrganization = false, includesOrganization = false))
    }
}
