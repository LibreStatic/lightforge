package com.librestatic.lightforge.core.remotestorage.smb

import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMBApiException
import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import org.junit.Assert.assertEquals
import org.junit.Test

class SmbFullTest {
    @Test
    fun aFullDiskIsNotAServerThatIsAway() {
        val full = SMBApiException(0xC000007FL, SMB2MessageCommandCode.SMB2_WRITE, null)
        assertEquals(RemoteFailure.NO_SPACE, mapped(full, RemoteCancellation()).failure)
    }
}
