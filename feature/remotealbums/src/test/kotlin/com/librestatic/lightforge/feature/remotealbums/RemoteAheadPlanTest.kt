package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.remotestorage.browse.RemotePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAheadPlanTest {
    private fun photo(number: Int) = RemoteMediaRef("s", RemotePath.parse("/a/$number.jpg"), 1, 0, MediaKind.Image)

    private fun photos(count: Int) = List(count, ::photo)

    private fun screen(first: Int) = RemoteInView(visible = List(20) { photo(first + it) })

    private fun RemoteAheadPlan.numbers(count: Int, view: RemoteInView?) = List(count) { next(view)!!.name.removeSuffix(".jpg").toInt() }

    @Test
    fun withoutAScreenBothEndsGoFirst() {
        val plan = RemoteAheadPlan(photos(5_000), Int.MAX_VALUE)
        assertEquals((0 until 1_000).toList() + (4_000 until 5_000) + (1_000 until 1_010), plan.numbers(2_010, null))
    }

    @Test
    fun itGoesAroundTheScreenAndMoreWhereThePersonGoes() {
        val plan = RemoteAheadPlan(photos(35_000), Int.MAX_VALUE)
        plan.numbers(50, screen(0))
        val there = screen(20_000)
        assertEquals("what is seen", (20_000 until 20_020).toList(), plan.numbers(20, there))
        val next = plan.numbers(400, there)
        assertEquals((20_020 until 20_320).toList(), next.filter { it >= 20_000 }.sorted())
        assertEquals((19_900 until 20_000).toList(), next.filter { it < 20_000 }.sorted())

        // Back up: what was done is not repeated.
        val up = screen(19_000)
        plan.numbers(20, up)
        val back = plan.numbers(400, up)
        assertEquals(300, back.count { it < 19_000 })
        assertEquals(100, back.count { it >= 19_020 })
    }

    @Test
    fun eachOneOnceAndAllOfThem() {
        val plan = RemoteAheadPlan(photos(5_000), Int.MAX_VALUE)
        val all = plan.numbers(1_500, screen(2_500)) + plan.numbers(500, null) + plan.numbers(3_000, screen(4_900))
        assertEquals((0 until 5_000).toSet(), all.toSet())
        assertNull(plan.next(null))
        assertEquals(5_000, plan.more())
        assertEquals(0, plan.more())
    }

    @Test
    fun whatArrivesInAnotherOrderIsNotDoneTwice() {
        val plan = RemoteAheadPlan(photos(200), Int.MAX_VALUE, arriving = true)
        val first = plan.numbers(150, null)
        assertEquals(200, plan.more())
        val whole = photos(3_000).asReversed()
        plan.replace(whole, arriving = false)
        val rest = List(2_850) { plan.next(null)!!.name.removeSuffix(".jpg").toInt() }
        assertNull(plan.next(null))
        assertEquals(3_000, (first + rest).toSet().size)
        assertEquals(2_800, plan.more())
        assertTrue(!plan.arriving)
    }

    @Test
    fun noMoreThanAllowed() {
        val plan = RemoteAheadPlan(photos(500), room = 30)
        assertEquals(30, plan.more())
        plan.numbers(30, screen(100))
        assertNull(plan.next(screen(300)))
    }
}
