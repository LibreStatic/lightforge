package com.librestatic.lightforge.feature.remotealbums

import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDecodesTest {
    @Test
    fun neverMoreAtOnceThanAllowed() {
        val decodes = RemoteDecodes(2)
        val now = AtomicInteger()
        val most = AtomicInteger()
        List(8) {
            thread {
                decodes.run(RemoteTurn.Normal) {
                    most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                    Thread.sleep(20)
                    now.decrementAndGet()
                }
            }
        }.forEach { it.join(5_000) }
        assertEquals(2, most.get())
    }

    @Test
    fun whatIsOnScreenGoesBeforeWhatComesByItself() {
        val decodes = RemoteDecodes(1)
        val order = Collections.synchronizedList(mutableListOf<RemoteTurn>())
        val busy = CountDownLatch(1)
        val end = CountDownLatch(1)
        val first = thread { decodes.run(RemoteTurn.Last) { busy.countDown(); end.await() } }
        assertTrue(busy.await(5, TimeUnit.SECONDS))
        val waiting =
            listOf(RemoteTurn.Last, RemoteTurn.Last, RemoteTurn.Normal).map { turn ->
                thread { decodes.run(turn) { order += turn } }.also { while (it.state != Thread.State.WAITING) Thread.sleep(1) }
            }
        end.countDown()
        (waiting + first).forEach { it.join(5_000) }
        assertEquals(listOf(RemoteTurn.Normal, RemoteTurn.Last, RemoteTurn.Last), order.toList())
    }

    @Test
    fun largeOnesDoNotGoTogetherButOneAlwaysCan() {
        val decodes = RemoteDecodes(4, maxBytes = 100)
        val now = AtomicInteger()
        val most = AtomicInteger()
        val small = AtomicInteger()
        val busy = CountDownLatch(1)
        val end = CountDownLatch(1)
        // It takes more than there is for all of them.
        val huge = thread { decodes.run(RemoteTurn.Normal, 500) { busy.countDown(); end.await() } }
        assertTrue(busy.await(5, TimeUnit.SECONDS))
        val large =
            List(4) {
                thread {
                    decodes.run(RemoteTurn.Normal, 60) {
                        most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                        Thread.sleep(20)
                        now.decrementAndGet()
                    }
                }
            }
        Thread.sleep(50)
        assertEquals("they wait for it", 0, most.get())
        end.countDown()
        (large + huge).forEach { it.join(5_000) }
        assertEquals("one at a time", 1, most.get())
        List(2) { thread { decodes.run(RemoteTurn.Normal, 50) { small.incrementAndGet(); while (small.get() < 2) Thread.sleep(1) } } }.forEach { it.join(5_000) }
        assertEquals("two that fit go together", 2, small.get())
    }

    @Test
    fun whatComesByItselfLeavesAPlaceForTheScreen() {
        val decodes = RemoteDecodes(3)
        val now = AtomicInteger()
        val end = CountDownLatch(1)
        val last = List(5) { thread { decodes.run(RemoteTurn.Last) { now.incrementAndGet(); end.await() } } }
        Thread.sleep(100)
        assertEquals(2, now.get())
        val seen = CountDownLatch(1)
        val screen = thread { decodes.run(RemoteTurn.Normal) { seen.countDown() } }
        assertTrue("it does not wait", seen.await(5, TimeUnit.SECONDS))
        end.countDown()
        (last + screen).forEach { it.join(5_000) }
    }

    @Test
    fun theMemoryForAllOfThemDependsOnThePhone() {
        val gb = 1024L * 1024 * 1024
        assertEquals(gb / 8, RemoteDecodes.maxBytes(gb))
        assertEquals(gb / 4, RemoteDecodes.maxBytes(4 * gb))
        assertEquals(400L * 1024 * 1024, RemoteDecodes.maxBytes(16 * gb))
    }

    @Test
    fun aFailureGivesThePlaceBack() {
        val decodes = RemoteDecodes(1)
        runCatching { decodes.run(RemoteTurn.Normal) { error("damaged") } }
        assertEquals(1, decodes.run(RemoteTurn.Normal) { 1 })
    }

    @Test
    fun smallDevicesDoFewerAtOnce() {
        assertEquals(1, RemoteDecodes.atOnce(8, lowMemory = true))
        assertEquals(4, RemoteDecodes.atOnce(12, lowMemory = false))
        assertEquals(2, RemoteDecodes.atOnce(4, lowMemory = false))
        assertEquals(1, RemoteDecodes.atOnce(1, lowMemory = false))
    }
}
