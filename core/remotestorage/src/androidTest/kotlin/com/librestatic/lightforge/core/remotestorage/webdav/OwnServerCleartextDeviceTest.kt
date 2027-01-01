package com.librestatic.lightforge.core.remotestorage.webdav

import android.security.NetworkSecurityPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Android really allows with the rule of the app, which this test package copies word for word (OwnServerCleartextTest
 * checks that) without encryption. Only the invented name that stands for
 * a server the person confirmed may be reached that way: never an address, a real name or a name
 * below the invented one.
 */
class OwnServerCleartextDeviceTest {
    @Test
    fun onlyTheInventedNameMayTravelWithoutEncryption() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertTrue(policy.isCleartextTrafficPermitted("own-server.invalid"))
        listOf(
            "a.own-server.invalid",
            "own-server.invalid.example.com",
            "invalid",
            "10.0.2.2",
            "192.168.1.10",
            "127.0.0.1",
            "localhost",
            "nas.local",
            "example.com",
        ).forEach { host -> assertFalse(host, policy.isCleartextTrafficPermitted(host)) }
        assertFalse(policy.isCleartextTrafficPermitted)
    }
}
