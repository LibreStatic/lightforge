package com.librestatic.lightforge.feature.cast

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URL
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CastSessionTest {
    private class FakeSource(
        override val mimeType: String = "video/mp4",
        val failPrepare: Boolean = false,
    ) : CastSource {
        override val length: Long? = 10
        override suspend fun prepare() { if (failPrepare) throw TranscodeFailedException("boom") }
        override fun openStream(offset: Long, length: Long?): InputStream = ByteArrayInputStream(ByteArray(10))
    }

    private class FakeRegistry : CastRegistry {
        var n = 0
        val unregistered = mutableListOf<URL>()
        override fun register(source: CastSource, fileName: String?) = URL("http://127.0.0.1:1/t${n++}")
        override fun unregister(url: URL) { unregistered += url }
    }

    private class FakeControl : RendererControl {
        val calls = mutableListOf<String>()
        var failOn: String? = null
        var failure: Exception = DlnaException.Fault(714, "Illegal MIME-type", 500)
        var transport = "PLAYING"
        var position = 5_000L
        var duration = 60_000L
        var pollError: Exception? = null

        private fun rec(name: String) {
            calls += name
            if (failOn == name) throw failure
        }

        var lastMetadata: String? = null
        override suspend fun setAvTransportUri(uri: String, metadata: String) { lastMetadata = metadata; rec("setUri") }
        override suspend fun play() = rec("play")
        override suspend fun pause() = rec("pause")
        override suspend fun stop() = rec("stop")
        /** How many jumps the TV refuses, still busy with the one before. */
        var busyFor = 0
        override suspend fun seek(positionMs: Long) {
            rec("seek:$positionMs")
            if (busyFor > 0) { busyFor--; throw DlnaException.Fault(701, "Transition not available", 500) }
        }
        override suspend fun getPositionInfo(): PositionInfo {
            pollError?.let { throw it }
            return PositionInfo(null, duration, position)
        }
        override suspend fun getTransportInfo(): TransportInfo = TransportInfo(transport, null)
        override suspend fun setVolume(percent: Int) = rec("vol:$percent")
        var tvVolume = 30
        var volumeGate: kotlinx.coroutines.CompletableDeferred<Unit>? = null
        override suspend fun getVolume(): Int { volumeGate?.await(); return tvVolume }
    }

    private fun item(id: String, kind: CastKind = CastKind.Video, private: Boolean = false, src: CastSource = FakeSource()) =
        CastItem(id, id, kind, src, private)

    private class Env(scope: TestScope) {
        val control = FakeControl()
        val registry = FakeRegistry()
        val queue = CastQueue(scope.backgroundScope)
        val session = CastSession(control, registry, queue, scope.backgroundScope, pollIntervalMs = 1000)
    }

    @Test fun theTvGetsAGenericTitleNeverTheFileName() = runTest {
        val env = Env(this)
        env.queue.setItems(
            listOf(
                CastItem("a", "IMG_secret_name.jpg", CastKind.Image, FakeSource("image/jpeg"), tvTitle = "Foto"),
                CastItem("b", "holiday_with_ex.mp4", CastKind.Video, FakeSource()),
            ),
            0,
        )
        env.session.start()
        runCurrent()
        val first = env.control.lastMetadata!!
        assertTrue(first, first.contains("<dc:title>Foto</dc:title>"))
        assertFalse(first, first.contains("secret"))
        env.queue.next()
        runCurrent()
        val second = env.control.lastMetadata!!
        assertTrue(second, second.contains("<dc:title>Video</dc:title>"))
        assertFalse(second, second.contains("holiday"))
    }

    private fun kotlinx.coroutines.test.TestScope.casting(): Env = Env(this).also {
        it.queue.add(item("a"))
        it.session.start()
        runCurrent()
    }

    @Test fun volumeKeysStartFromTheVolumeTheTvHasNow() = runTest {
        val e = casting()
        e.control.tvVolume = 50
        e.session.adjustVolume(2)
        runCurrent()
        assertTrue(e.control.calls.contains("vol:52"))
        assertEquals(52, (e.session.state.value as CastState.Casting).volume)
    }

    @Test fun pressesDuringASlowAnswerAreSentTogether() = runTest {
        val e = casting()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        e.control.volumeGate = gate
        repeat(5) { e.session.adjustVolume(2); runCurrent() }
        e.control.tvVolume = 32
        gate.complete(Unit)
        runCurrent()
        assertEquals(2, e.control.calls.count { it.startsWith("vol:") })
        assertEquals("vol:40", e.control.calls.last { it.startsWith("vol:") })
    }

    @Test fun aJumpRefusedByABusyTvIsTriedAgain() = runTest {
        val e = casting()
        e.control.busyFor = 2
        e.session.seekTo(35_000)
        runCurrent()
        assertEquals(35_000L, (e.session.state.value as CastState.Casting).positionMs)
        advanceTimeBy(3_000)
        assertEquals(3, e.control.calls.count { it == "seek:35000" })
        assertTrue(e.session.state.value is CastState.Casting)
    }

    @Test fun onlyTheLastJumpIsSentOnceTheTvSettles() = runTest {
        val e = casting()
        e.control.transport = "TRANSITIONING"
        e.session.seekTo(10_000)
        advanceTimeBy(1_000)
        e.session.seekTo(20_000)
        e.session.seekTo(30_000)
        advanceTimeBy(1_500)
        assertFalse(e.control.calls.any { it.startsWith("seek") })
        assertEquals(30_000L, (e.session.state.value as CastState.Casting).positionMs)
        e.control.transport = "PLAYING"
        advanceTimeBy(1_000)
        assertEquals(listOf("seek:30000"), e.control.calls.filter { it.startsWith("seek") })
    }

    @Test fun aJumpTheTvNeverAcceptsKeepsTheCastRunning() = runTest {
        val e = casting()
        e.control.busyFor = 100
        e.session.seekTo(35_000)
        advanceTimeBy(20_000)
        assertEquals(5_000L, (e.session.state.value as CastState.Casting).positionMs)
        assertFalse(e.control.calls.contains("stop"))
    }

    @Test fun aRefusedPauseKeepsTheCastRunning() = runTest {
        val e = casting()
        e.control.failure = DlnaException.Fault(701, "Transition not available", 500)
        e.control.failOn = "pause"
        e.session.pause()
        advanceTimeBy(5_000)
        assertTrue((e.session.state.value as CastState.Casting).playing)
    }

    @Test fun aShortStopWhileJumpingIsNotTheEnd() = runTest {
        val e = casting()
        advanceTimeBy(1_500)
        e.session.seekTo(35_000)
        runCurrent()
        e.control.transport = "STOPPED"
        advanceTimeBy(2_000)
        e.control.transport = "PLAYING"
        advanceTimeBy(3_000)
        assertTrue(e.session.state.value is CastState.Casting)
        e.control.transport = "STOPPED"
        advanceTimeBy(5_000)
        assertTrue(e.session.state.value is CastState.Ended)
    }

    @Test fun theTvIsToldToStopBeforeAnErrorCutsItOff() = runTest {
        val e = casting()
        e.control.pollError = DlnaException.Fault(501, "Action failed", 500)
        advanceTimeBy(5_000)
        assertTrue(e.session.state.value is CastState.Error)
        assertTrue(e.control.calls.contains("stop"))
    }

    @Test fun theLastVideoIsLetGoBeforeTheNextOne() = runTest {
        val e = Env(this)
        e.queue.add(item("a")); e.queue.add(item("b"))
        e.session.start(); runCurrent()
        e.queue.next()
        runCurrent()
        assertEquals("stop", e.control.calls.last())
        assertTrue(e.registry.unregistered.isEmpty())
        e.control.transport = "STOPPED"
        advanceTimeBy(1_100)
        assertEquals(1, e.registry.unregistered.size)
        assertEquals(listOf("setUri", "play"), e.control.calls.takeLast(2))
    }

    @Test fun aVideoTheTvDoesNotStartIsHandedOverAgainThenReported() = runTest {
        val e = Env(this)
        e.control.transport = "STOPPED"
        e.queue.add(item("a"))
        e.session.start()
        advanceTimeBy(5_000)
        assertEquals(2, e.control.calls.count { it == "setUri" })
        assertTrue(e.session.state.value is CastState.Casting)
        advanceTimeBy(15_000)
        assertEquals(3, e.control.calls.count { it == "setUri" })
        assertEquals(CastErrorReason.UnsupportedFormat, (e.session.state.value as CastState.Error).reason)
    }

    @Test fun aVideoTheTvDroppedWhilePausedGoesOnWhereItWas() = runTest {
        val e = Env(this)
        e.queue.add(item("a")); e.queue.add(item("b"))
        e.session.start()
        advanceTimeBy(1_500)
        e.control.transport = "PAUSED_PLAYBACK"
        e.session.pause()
        advanceTimeBy(1_500)
        e.control.transport = "STOPPED"
        e.control.position = 0
        advanceTimeBy(5_000)
        val s = e.session.state.value as CastState.Casting
        assertEquals("a", s.title)
        assertEquals(5_000L, s.positionMs)
        e.session.play()
        runCurrent()
        e.control.transport = "PLAYING"
        advanceTimeBy(1_000)
        assertEquals(listOf("setUri", "play", "seek:5000"), e.control.calls.takeLast(3))
    }

    @Test fun aRefusedVolumeKeepsTheCastRunning() = runTest {
        val e = casting()
        e.control.failOn = "vol:32"
        e.session.adjustVolume(2)
        runCurrent()
        assertTrue(e.session.state.value is CastState.Casting)
    }

    @Test fun startsCastingAndPolls() = runTest {
        val e = Env(this)
        e.queue.add(item("a"))
        assertEquals(CastState.Idle, e.session.state.value)
        e.session.start()
        runCurrent()
        assertEquals(listOf("setUri", "play"), e.control.calls)
        val s = e.session.state.value as CastState.Casting
        assertTrue(s.playing)
        assertEquals(30, s.volume)
        advanceTimeBy(1001)
        val polled = e.session.state.value as CastState.Casting
        assertEquals(5_000, polled.positionMs)
        assertEquals(60_000, polled.durationMs)
    }

    @Test fun pauseSeekVolumeUpdateState() = runTest {
        val e = Env(this)
        e.queue.add(item("a"))
        e.session.start(); runCurrent()
        e.session.pause(); runCurrent()
        assertFalse((e.session.state.value as CastState.Casting).playing)
        e.session.seekTo(42_000); runCurrent()
        assertEquals(42_000, (e.session.state.value as CastState.Casting).positionMs)
        e.session.setVolume(150); runCurrent()
        assertEquals(100, (e.session.state.value as CastState.Casting).volume)
        assertTrue(e.control.calls.containsAll(listOf("pause", "seek:42000", "vol:100")))
    }

    @Test fun unsupportedFormatFault() = runTest {
        val e = Env(this)
        e.control.failOn = "setUri"
        e.queue.add(item("a"))
        e.session.start(); runCurrent()
        val s = e.session.state.value as CastState.Error
        assertEquals(CastErrorReason.UnsupportedFormat, s.reason)
        assertEquals("Illegal MIME-type", s.message)
    }

    @Test fun otherFaultIsRendererFault() {
        assertEquals(CastErrorReason.RendererFault, CastErrorReason.fromFault(501))
        assertEquals(CastErrorReason.RendererFault, CastErrorReason.fromFault(null))
        for (c in listOf(714, 715, 716)) assertEquals(CastErrorReason.UnsupportedFormat, CastErrorReason.fromFault(c))
    }

    @Test fun networkErrorIsUnreachable() = runTest {
        val e = Env(this)
        e.control.failOn = "setUri"
        e.control.failure = DlnaException.Network(IOException("no route"))
        e.queue.add(item("a"))
        e.session.start(); runCurrent()
        assertEquals(CastErrorReason.Unreachable, (e.session.state.value as CastState.Error).reason)
    }

    @Test fun transcodeFailure() = runTest {
        val e = Env(this)
        e.queue.add(item("a", src = FakeSource(failPrepare = true)))
        e.session.start(); runCurrent()
        assertEquals(CastErrorReason.TranscodeFailed, (e.session.state.value as CastState.Error).reason)
        assertFalse(e.control.calls.contains("setUri"))
    }

    @Test fun pollFailuresBecomeUnreachable() = runTest {
        val e = Env(this)
        e.queue.add(item("a"))
        e.session.start(); runCurrent()
        e.control.pollError = DlnaException.Network(IOException("gone"))
        advanceTimeBy(1001); runCurrent()
        assertTrue(e.session.state.value is CastState.Casting)
        advanceTimeBy(2001); runCurrent()
        assertEquals(CastErrorReason.Unreachable, (e.session.state.value as CastState.Error).reason)
    }

    @Test fun finishedVideoAdvancesThenEnds() = runTest {
        val e = Env(this)
        e.queue.add(item("a")); e.queue.add(item("b"))
        e.session.start(); runCurrent()
        advanceTimeBy(1001) // PLAYING seen
        e.control.transport = "STOPPED"
        advanceTimeBy(1700); runCurrent()
        assertEquals("b", (e.session.state.value as CastState.Casting).title)
        assertEquals(2, e.control.calls.count { it == "setUri" })
        advanceTimeBy(1001) // PLAYING seen for b? transport already STOPPED, so no end yet
        e.control.transport = "PLAYING"
        advanceTimeBy(1000)
        e.control.transport = "STOPPED"
        advanceTimeBy(1000); runCurrent()
        assertEquals(CastState.Ended, e.session.state.value)
    }

    @Test fun slideshowAdvancesImages() = runTest {
        val e = Env(this)
        e.queue.add(item("a", CastKind.Image)); e.queue.add(item("b", CastKind.Image))
        e.session.start(); runCurrent()
        e.queue.startSlideshow(5_000)
        advanceTimeBy(5_001); runCurrent()
        assertEquals("b", (e.session.state.value as CastState.Casting).title)
        advanceTimeBy(5_000); runCurrent()
        // the last photo stays on screen once the slideshow has run out
        assertEquals("b", (e.session.state.value as CastState.Casting).title)
        assertFalse(e.queue.slideshowRunning)
    }

    @Test fun endStopsRenderer() = runTest {
        val e = Env(this)
        e.queue.add(item("a"))
        e.session.start(); runCurrent()
        e.session.end(); runCurrent()
        assertEquals(CastState.Ended, e.session.state.value)
        assertTrue(e.control.calls.contains("stop"))
        assertEquals(1, e.registry.unregistered.size)
    }

    @Test fun emptyQueueEnds() = runTest {
        val e = Env(this)
        e.session.start(); runCurrent()
        assertEquals(CastState.Ended, e.session.state.value)
    }
}
