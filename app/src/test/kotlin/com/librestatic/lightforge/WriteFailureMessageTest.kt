package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.nio.file.FileAlreadyExistsException

class WriteFailureMessageTest {
    @Test fun aNameAlreadyInUseIsSaidAsSuch() {
        assertEquals(R.string.rename_name_taken, writeFailureMessage(FileAlreadyExistsException("a.jpg")))
        assertEquals(R.string.media_change_failed, writeFailureMessage(IOException()))
    }
}
