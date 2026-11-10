package com.librestatic.lightforge.feature.cast.jupnp

import com.librestatic.lightforge.feature.cast.WifiState
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import org.jupnp.model.message.header.UpnpHeader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CastUpnpConfigurationTest {
    private val phone = InetAddress.getByName("192.168.1.20") as Inet4Address
    private val wifi = WifiState.Connected(phone, "wlan0", null, 24)

    @Test fun controlActionsRunOnAtMostFourThreadsWithABoundedQueue() {
        val config = CastUpnpConfiguration(wifi)
        try {
            val pool = config.syncProtocolExecutorService as ThreadPoolExecutor
            // A pool only grows past its core size when the queue is full, so core must equal the maximum.
            assertEquals(CastUpnpConfiguration.MAX_SYNC_THREADS, pool.corePoolSize)
            assertEquals(CastUpnpConfiguration.MAX_SYNC_THREADS, pool.maximumPoolSize)
            assertEquals(CastUpnpConfiguration.SYNC_QUEUE, pool.queue.remainingCapacity())
            val release = CountDownLatch(1)
            repeat(CastUpnpConfiguration.MAX_SYNC_THREADS + CastUpnpConfiguration.SYNC_QUEUE) {
                pool.execute { release.await(10, TimeUnit.SECONDS) }
            }
            assertTrue(pool.poolSize <= CastUpnpConfiguration.MAX_SYNC_THREADS)
            try {
                pool.execute { }
                fail("an unbounded queue would have taken this")
            } catch (_: RejectedExecutionException) {
            }
            release.countDown()
        } finally {
            config.shutdown()
        }
    }

    @Test fun longRunningTasksAreCappedInsteadOfMultiplying() {
        val config = CastUpnpConfiguration(wifi)
        try {
            val pool = config.streamServerExecutorService as ThreadPoolExecutor
            assertEquals(CastUpnpConfiguration.MAX_LONG_RUNNING_THREADS, pool.maximumPoolSize)
            val release = CountDownLatch(1)
            repeat(CastUpnpConfiguration.MAX_LONG_RUNNING_THREADS) { pool.execute { release.await(10, TimeUnit.SECONDS) } }
            try {
                pool.execute { }
                fail("a cached pool would have started another thread")
            } catch (_: RejectedExecutionException) {
            }
            release.countDown()
        } finally {
            config.shutdown()
        }
    }

    @Test fun everyHeaderClassTheSsdpPathBuildsReflectivelyHasANoArgConstructor() {
        // UpnpHeader.newInstance swallows a failure here and drops the header; with R8 that was LOCATION/USN/NT/ST.
        for (type in UpnpHeader.Type.values()) {
            val clazz = type.headerTypes.firstOrNull() ?: continue
            assertNotNull(clazz.name, clazz.getDeclaredConstructor())
        }
    }

    @Test fun consumerRulesKeepTheReflectivelyBuiltHeaders() {
        val rules = File("consumer-rules.pro").readText()
        assertTrue(rules, rules.lines().any { it.replace(Regex("\\s+"), " ").trim() == "-keep class org.jupnp.model.message.header.** { <init>(); }" })
        assertTrue(rules, rules.lines().any { it.trim() == "-keepattributes Signature" })
    }
}
