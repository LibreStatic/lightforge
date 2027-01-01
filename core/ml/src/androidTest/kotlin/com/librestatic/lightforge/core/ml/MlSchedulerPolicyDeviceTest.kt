package com.librestatic.lightforge.core.ml

import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MlSchedulerPolicyDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var state: MlStateStore

    @Before fun setUp() {
        state = MlStateStore(context)
        MlTaskType.entries.forEach {
            state.clear(it); state.setConsent(it, false); state.setPaused(it, false)
        }
        MlRuntimeRegistry.clear()
    }

    @After fun tearDown() = MlRuntimeRegistry.clear()

    @Test fun workManagerLeavesChargingOrForegroundChoiceToRuntimeGate() {
        val recent = MlWorkPolicy.forMode(MlRunMode.Recent)
        val full = MlWorkPolicy.forMode(MlRunMode.FullLibrary)

        assertEquals(50, recent.chunkSize)
        assertEquals(100, full.chunkSize)
        assertFalse(recent.constraints.requiresCharging())
        assertFalse(recent.constraints.requiresDeviceIdle())
        assertFalse(full.constraints.requiresCharging())
        assertFalse(full.constraints.requiresDeviceIdle())
        assertTrue(full.constraints.requiresBatteryNotLow())
        assertTrue(full.constraints.requiresStorageNotLow())
        assertEquals(androidx.work.NetworkType.NOT_REQUIRED, full.constraints.requiredNetworkType)
    }

    @Test fun fullLibraryRequestUsesBatteryAndStorageGuardsButNotChargingConstraint() {
        val recent = MlChunkWorker.request(MlTaskType.FaceDetection, MlRunMode.Recent)
        val full = MlChunkWorker.request(MlTaskType.FaceDetection, MlRunMode.FullLibrary)

        assertFalse(recent.workSpec.constraints.requiresDeviceIdle())
        assertFalse(full.workSpec.constraints.requiresDeviceIdle())
        assertFalse(recent.workSpec.constraints.requiresCharging())
        assertFalse(full.workSpec.constraints.requiresCharging())
    }

    @Test fun fullLibraryPowerGateAllowsChargingOrForegroundAboveThreshold() = runBlocking {
        suspend fun eligible(state: AnalysisBatteryState, foreground: Boolean) =
            AndroidFullAnalysisEligibility(
                context,
                AnalysisBatteryStateProvider { state },
                { foreground },
                { 20 },
            ).isEligible()

        assertTrue(eligible(AnalysisBatteryState(5, charging = true), foreground = false))
        assertTrue(eligible(AnalysisBatteryState(20, charging = false), foreground = true))
        assertFalse(eligible(AnalysisBatteryState(19, charging = false), foreground = true))
        assertFalse(eligible(AnalysisBatteryState(80, charging = false), foreground = false))
    }

    @Test fun ineligibleFullLibraryBacksOffBeforeOpeningMedia() = runBlocking {
        val engine = FakeEngine()
        state.setConsent(engine.task, true)
        val runner = MlChunkRunner(
            state,
            MlExecutionController(
                ThermalStatusProvider { PowerManager.THERMAL_STATUS_NONE },
                FullAnalysisEligibility { false },
            ),
        )

        assertEquals(MlRunnerResult.Backoff(MlBackoffWait.Charging), runner.run(engine, MlWorkPolicy.forMode(MlRunMode.FullLibrary)))
        assertEquals(0, engine.processCalls)
    }

    @Test fun severeThermalStatusBacksOffBeforeOpeningMedia() = runBlocking {
        val engine = FakeEngine()
        state.setConsent(engine.task, true)
        val runner = MlChunkRunner(
            state,
            MlExecutionController(ThermalStatusProvider { PowerManager.THERMAL_STATUS_SEVERE }),
        )

        assertEquals(MlRunnerResult.Backoff(MlBackoffWait.Thermal), runner.run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)))
        assertEquals(0, engine.processCalls)
    }

    @Test fun moderateThermalStatusKeepsWorkingAndRestsBetweenChunks() = runBlocking {
        val engine = FakeEngine(outcomes = ArrayDeque(listOf(MlChunkOutcome.More(MediaKey("external_primary", 49), 50))))
        state.setConsent(engine.task, true)
        var now = 0L
        val runner = MlChunkRunner(
            state,
            MlExecutionController(ThermalStatusProvider { PowerManager.THERMAL_STATUS_MODERATE }),
            nanoTime = { now.also { now += java.time.Duration.ofSeconds(12).toNanos() } },
        )

        val result = runner.run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))

        assertEquals(1, engine.processCalls)
        assertEquals(java.time.Duration.ofSeconds(12), (result as MlRunnerResult.Continue).rest)
    }

    @Test fun heatHoldResumesOnlyBelowTheResumeForecast() = runBlocking {
        val engine = FakeEngine()
        state.setConsent(engine.task, true)
        state.setWaitReason(engine.task, MlBackoffWait.Thermal)
        var headroom = 0.9f
        val thermal = object : ThermalStatusProvider {
            override fun status() = PowerManager.THERMAL_STATUS_MODERATE
            override fun headroom() = headroom
        }
        val runner = MlChunkRunner(state, MlExecutionController(thermal))

        assertEquals(MlRunnerResult.Backoff(MlBackoffWait.Thermal), runner.run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)))
        assertEquals(0, engine.processCalls)

        headroom = 0.8f
        assertTrue(runner.run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)) is MlRunnerResult.Finished)
        assertNull(state.waitReason(engine.task))
    }

    @Test fun permissionLossPurgesDerivedDataAndCheckpoint() = runBlocking {
        val engine = FakeEngine(permission = false)
        state.setConsent(engine.task, true)
        state.write(MlCheckpoint(engine.task, engine.modelVersion, MediaKey("external_primary", 5), 6, MlCheckpoint.Status.Ready))
        val runner = runner()

        assertEquals(MlRunnerResult.Stopped, runner.run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)))
        assertEquals(1, engine.purgeCalls)
        assertNull(state.checkpoint(engine.task))
    }

    @Test fun checkpointAdvancesOnlyAfterIdempotentChunkAndResumes() = runBlocking {
        val engine = FakeEngine(
            outcomes = ArrayDeque(
                listOf(
                    MlChunkOutcome.More(MediaKey("external_primary", 49), 50),
                    MlChunkOutcome.Complete(20),
                ),
            ),
        )
        state.setConsent(engine.task, true)

        val first = runner().run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))
        assertTrue(first is MlRunnerResult.Continue)
        assertEquals(50L, state.checkpoint(engine.task)?.completedItems)
        val second = runner().run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))
        assertTrue(second is MlRunnerResult.Finished)
        assertEquals(70L, state.checkpoint(engine.task)?.completedItems)
        assertEquals(listOf(null, MediaKey("external_primary", 49)), engine.receivedCursors)
    }

    @Test fun modelVersionChangePurgesOldOutputsBeforeRestart() = runBlocking {
        val engine = FakeEngine(modelVersion = "v2", outcomes = ArrayDeque(listOf(MlChunkOutcome.Complete(0))))
        state.setConsent(engine.task, true)
        state.write(MlCheckpoint(engine.task, "v1", MediaKey("external_primary", 9), 10, MlCheckpoint.Status.Ready))

        runner().run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))

        assertEquals(1, engine.purgeCalls)
        assertEquals(listOf(null), engine.receivedCursors)
        assertEquals("v2", state.checkpoint(engine.task)?.modelVersion)
    }

    @Test fun workerRetriesWhenProcessRuntimeHasNotRegisteredItsEngineYet() = runBlocking {
        val worker = TestListenableWorkerBuilder<MlChunkWorker>(context)
            .setInputData(MlChunkWorker.input(MlTaskType.Ocr, MlRunMode.Recent))
            .build()

        assertEquals(ListenableWorker.Result.retry(), worker.doWork())
    }

    @Test fun faceDetectionNeverRunsBeforeConsentAndDeleteResetsEverything() = runBlocking {
        val engine = FakeEngine(task = MlTaskType.FaceDetection)
        MlRuntimeRegistry.register(engine)
        val scheduler = MlScheduler(context)

        assertEquals(MlRunnerResult.Stopped, runner().run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)))
        assertEquals(0, engine.processCalls)

        scheduler.grantConsent(MlTaskType.FaceDetection)
        assertTrue(runner().run(engine, MlWorkPolicy.forMode(MlRunMode.Recent)) is MlRunnerResult.Finished)
        assertTrue(scheduler.controlState(MlTaskType.FaceDetection).consentGranted)

        scheduler.deleteDerivedData(MlTaskType.FaceDetection)
        val deleted = scheduler.controlState(MlTaskType.FaceDetection)
        assertFalse(deleted.consentGranted)
        assertFalse(deleted.paused)
        assertNull(deleted.status)
        assertEquals(1, engine.purgeCalls)
    }

    @Test fun unpauseClearsPausedStateWithoutEnqueueingAnotherStage() {
        val scheduler = MlScheduler(context)
        scheduler.grantConsent(MlTaskType.FaceDetection)
        scheduler.pause(MlTaskType.FaceDetection)
        assertTrue(scheduler.controlState(MlTaskType.FaceDetection).paused)

        scheduler.unpause(MlTaskType.FaceDetection)

        assertFalse(scheduler.controlState(MlTaskType.FaceDetection).paused)
    }

    @Test fun schedulerExposesQueuedModeUntilWorkFinishes() = runBlocking {
        val engine = FakeEngine(task = MlTaskType.FaceDetection)
        val scheduler = MlScheduler(context)
        scheduler.grantConsent(engine.task)

        assertTrue(scheduler.enqueue(engine.task, MlRunMode.FullLibrary))
        val queued = scheduler.controlState(engine.task)
        assertTrue(queued.requested)
        assertEquals(MlRunMode.FullLibrary, queued.runMode)

        assertTrue(runner().run(engine, MlWorkPolicy.forMode(MlRunMode.FullLibrary)) is MlRunnerResult.Finished)
        assertFalse(scheduler.controlState(engine.task).requested)
    }

    @Test fun libraryChangeRequeuesFinishedConsentedTasksButNotPausedOrChainedOnes() = runBlocking {
        val scheduler = MlScheduler(context)
        val duplicates = FakeEngine(task = MlTaskType.ExactDuplicates)
        scheduler.grantConsent(duplicates.task)
        assertTrue(scheduler.enqueue(duplicates.task, MlRunMode.FullLibrary))
        assertTrue(runner().run(duplicates, MlWorkPolicy.forMode(MlRunMode.FullLibrary)) is MlRunnerResult.Finished)
        assertFalse(scheduler.controlState(duplicates.task).requested)
        scheduler.grantConsent(MlTaskType.Ocr)
        scheduler.pause(MlTaskType.Ocr)
        MlTaskType.entries.filter { it != MlTaskType.ExactDuplicates && it != MlTaskType.Ocr }
            .forEach(scheduler::grantConsent)

        scheduler.onLibraryChanged()

        // A finished task runs again for the new photos.
        assertEquals(MlRunMode.Recent, scheduler.controlState(MlTaskType.ExactDuplicates).runMode)
        // A task the person paused stays paused.
        assertTrue(scheduler.controlState(MlTaskType.Ocr).paused)
        assertFalse(scheduler.controlState(MlTaskType.Ocr).requested)
        // Later people stages start from face detection, not on their own.
        assertTrue(scheduler.controlState(MlTaskType.FaceDetection).requested)
        assertFalse(scheduler.controlState(MlTaskType.FaceEmbeddings).requested)
        assertFalse(scheduler.controlState(MlTaskType.PersonClustering).requested)
        MlTaskType.entries.forEach { scheduler.setConsent(it, false) }
    }

    @Test fun libraryChangeLeavesTasksWithoutConsentOff() {
        MlScheduler(context).onLibraryChanged()

        MlTaskType.entries.forEach { assertNull(state.requestedMode(it)) }
    }

    private fun runner() = MlChunkRunner(
        state,
        MlExecutionController(ThermalStatusProvider { PowerManager.THERMAL_STATUS_NONE }),
    )

    private class FakeEngine(
        override val task: MlTaskType = MlTaskType.Ocr,
        override val modelVersion: String = "v1",
        private val permission: Boolean = true,
        private val outcomes: ArrayDeque<MlChunkOutcome> = ArrayDeque(listOf(MlChunkOutcome.Complete(0))),
    ) : MlTaskEngine {
        var processCalls = 0
        var purgeCalls = 0
        val receivedCursors = mutableListOf<MediaKey?>()
        override fun hasCurrentPermission() = permission
        override suspend fun process(afterExclusive: MediaKey?, limit: Int): MlChunkOutcome {
            processCalls++
            receivedCursors += afterExclusive
            return outcomes.removeFirst()
        }
        override suspend fun purgeDerivedData() { purgeCalls++ }
    }
}
