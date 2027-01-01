package com.librestatic.lightforge.core.remotestorage

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs [OwnServersCheck] on every server given in the "servers" argument: real ones, on the computer that runs the emulator. */
@RunWith(AndroidJUnit4::class)
class OwnServersDeviceTest {
    @Test
    fun copiesReadsAndNeverReplacesOnEveryServer() {
        val given = InstrumentationRegistry.getArguments().getString("servers")
        assumeTrue("No servers given", given != null)
        assertEquals(emptyList<String>(), OwnServersCheck.run(given!!) { Log.i("OwnServers", it) })
    }
}
