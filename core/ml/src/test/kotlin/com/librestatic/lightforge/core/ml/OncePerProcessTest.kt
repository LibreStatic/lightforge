package com.librestatic.lightforge.core.ml

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class OncePerProcessTest {
    @Test
    fun createsOnceAcrossManyCalls() {
        val holder = OncePerProcess<Any>()
        val created = AtomicInteger()
        val first = holder.get { created.incrementAndGet(); Any() }
        repeat(50) { assertSame(first, holder.get { created.incrementAndGet(); Any() }) }
        assertEquals(1, created.get())
    }

    @Test
    fun createsOnceAcrossThreads() {
        val holder = OncePerProcess<Any>()
        val created = AtomicInteger()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(8)
        try {
            val results = (1..8).map { pool.submit<Any> { start.await(); holder.get { created.incrementAndGet(); Thread.sleep(20); Any() } } }
            start.countDown()
            val values = results.map { it.get() }
            assertEquals(1, created.get())
            assertEquals(1, values.toSet().size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun failedCreationIsRetried() {
        val holder = OncePerProcess<String>()
        assertThrows(IllegalStateException::class.java) { holder.get { error("boom") } }
        assertEquals("ok", holder.get { "ok" })
    }
}