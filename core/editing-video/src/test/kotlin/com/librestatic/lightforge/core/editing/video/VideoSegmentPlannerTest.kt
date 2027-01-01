package com.librestatic.lightforge.core.editing.video

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSegmentPlannerTest {
    private val second = 1_000_000L

    /** Pictures at [rate] per second with a key one every [gop]; [reordered] stores P before the two B it closes over. */
    private fun frames(count: Int, gop: Int, reordered: Boolean = false, rate: Int = 30): SourceFrames {
        val order = if (!reordered) (0 until count).toList() else buildList {
            for (start in 0 until count step gop) {
                add(start)
                var at = start + 1
                while (at < minOf(start + gop, count)) {
                    val last = minOf(at + 2, start + gop - 1, count - 1)
                    add(last)
                    for (between in at until last) add(between)
                    at = last + 1
                }
            }
        }
        return SourceFrames(LongArray(count) { order[it] * second / rate }, BooleanArray(count) { order[it] % gop == 0 })
    }

    /** The same video where the pictures shown just before a key one are stored after it. */
    private fun openGop(count: Int, gop: Int): SourceFrames {
        val closed = frames(count, gop)
        val times = closed.timesUs.toMutableList()
        val keys = closed.isKey.toMutableList()
        for (key in gop until count step gop) {
            times.add(key - 2, times.removeAt(key))
            keys.add(key - 2, keys.removeAt(key))
        }
        return SourceFrames(times.toLongArray(), keys.toBooleanArray())
    }

    /** What a reader hands over: it stops at the first stored picture past the end, and skips those before the start. */
    private fun read(source: SourceFrames, startUs: Long, endUs: Long): List<Long> =
        source.timesUs.takeWhile { it < endUs }.filter { it >= startUs }.sorted()

    /** Media3's frame-rate cap over one stream of pictures. */
    private fun cap(times: List<Long>, startUs: Long, speed: Float, cap: Int?): List<Long> {
        if (cap == null) return times
        val interval = (1_000_000 / cap.toFloat()).toLong()
        val out = mutableListOf<Long>()
        var previous = 0L
        var lastQueued = 0L
        fun output(time: Long) = Math.round((time - startUs) / speed.toDouble())
        times.forEachIndexed { index, time ->
            when {
                index == 0 -> { out += time; lastQueued = output(time) }
                index == 1 -> Unit
                abs(output(previous) - lastQueued - interval) < abs(output(time) - lastQueued - interval) -> {
                    out += previous
                    lastQueued = output(previous)
                }
            }
            previous = time
        }
        return out
    }

    private fun check(
        source: SourceFrames,
        startUs: Long,
        endUs: Long,
        speed: Float = 1f,
        target: Long = 10 * second,
        cap: Int? = null,
    ): List<VideoSegment> {
        val plan = VideoSegmentPlanner.plan(source, startUs, endUs, speed, 0.0, target, cap)
        fun output(time: Long) = Math.round((time - startUs) / speed.toDouble())
        val joined = plan.flatMap { segment ->
            val made = cap(read(source, segment.clipStartUs, segment.clipEndUs), segment.clipStartUs, speed, cap)
            val first = made.first()
            assertTrue(abs(output(first) - segment.outputStartUs) <= 1)
            made.filter { segment.outputStartUs + output(it) - output(first) < segment.keepUntilUs }
                .also { assertEquals(segment.frames, it.size) }
        }
        // The same pictures as in one go, each exactly once and in order, whatever the storage order.
        assertEquals(cap(source.timesUs.filter { it in startUs until endUs }.sorted(), startUs, speed, cap), joined)
        assertEquals(plan, VideoSegmentPlanner.plan(source, startUs, endUs, speed, 0.0, target, cap))
        return plan
    }

    @Test fun cutsOnKeyPicturesNearTheTarget() {
        val plan = check(frames(1_800, gop = 30), 0, 60 * second)
        assertEquals(listOf(0L, 10L, 20L, 30L, 40L, 50L), plan.map { it.outputStartUs / second })
        // Starting exactly there spares decoding the whole group before it.
        assertEquals(listOf(0L, 10L, 20L, 30L, 40L, 50L).map { it * second }, plan.map { it.clipStartUs })
    }

    @Test fun reorderedPicturesAreNotLostAtTheCuts() {
        check(frames(1_800, gop = 30, reordered = true), 0, 60 * second)
        check(frames(1_801, gop = 47, reordered = true), 2_345_678, 58 * second + 12_345)
        check(frames(1_801, gop = 47, reordered = true), 2_345_678, 58 * second + 12_345, speed = 1.7f)
        check(openGop(1_800, gop = 30), 0, 60 * second)
        check(openGop(1_800, gop = 30), 0, 60 * second, speed = 0.8f)
    }

    @Test fun aFrameRateCapKeepsTheSamePicturesAsInOneGo() {
        check(frames(3_600, gop = 60, rate = 60), 0, 60 * second, cap = 30)
        check(frames(3_600, gop = 60, rate = 60, reordered = true), 0, 60 * second, cap = 24)
        check(frames(3_000, gop = 50, rate = 50), 777_777, 59 * second, speed = 1.3f, cap = 30)
        assertTrue(check(frames(3_600, gop = 60, rate = 60), 0, 60 * second, cap = 30).size > 3)
    }

    @Test fun aTrimThatStartsBetweenPicturesKeepsItsOffset() {
        val plan = check(frames(900, gop = 30), 1_010_000, 29 * second)
        assertEquals(second * 31 / 30 - 1_010_000, plan.first().outputStartUs)
    }

    @Test fun aLastPictureRightBeforeTheEndIsKept() {
        val source = frames(900, gop = 30)
        check(source, 0, source.timesUs[850] + 1)
    }

    @Test fun effectsGoOnWhereTheSegmentBeforeLeftThem() {
        val plan = check(frames(3_600, gop = 30), 0, 120 * second, speed = 2f)
        assertTrue(plan.size > 3)
        plan.drop(1).forEach { assertTrue(it.outputStartUs - it.effectOffsetUs in 0..second / 60) }
        assertEquals(0L, plan.first().effectOffsetUs)
    }

    @Test fun speedMovesTheOutputAndNotTheAmountOfWork() {
        assertEquals(3, check(frames(3_600, gop = 30), 0, 120 * second, speed = 4f).size)
    }

    @Test fun aSingleKeyPictureStillGivesSeveralSegmentsButFew() {
        val plan = check(frames(18_000, gop = 18_000), 0, 600 * second)
        assertTrue("${plan.size}", plan.size in 3..5)
    }

    @Test fun aShortVideoIsOneSegment() {
        assertEquals(1, check(frames(400, gop = 30), 0, 400 * second / 30).size)
    }

    @Test fun nothingInRangeIsNoSegment() {
        assertTrue(VideoSegmentPlanner.plan(frames(30, 30), 5 * second, 6 * second, 1f, 0.0, second).isEmpty())
    }
}
