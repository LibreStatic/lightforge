package com.librestatic.lightforge.core.ml

import android.content.Context
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.librestatic.lightforge.core.model.MediaKey
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On battery with the app closed nothing is analysed; plugged in or with the app open it is. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundAnalysisTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var state: MlStateStore
    private lateinit var scheduler: MlScheduler

    @Before fun setUp() {
        // Work is only queued: nothing here may run it.
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().setExecutor { }.build())
        }
        WorkManager.getInstance(context).cancelAllWork().result.get()
        state = MlStateStore(context)
        MlTaskType.entries.forEach { state.clear(it); state.setConsent(it, false); state.setPaused(it, false) }
        scheduler = MlScheduler(context)
        scheduler.grantConsent(MlTaskType.Ocr)
        LocalAnalysisForegroundState.setForeground(false)
    }

    @After fun tearDown() = LocalAnalysisForegroundState.setForeground(false)

    @Test fun newPhotosNeedAChargerOrTheAppOpen() = runBlocking {
        suspend fun decision(charging: Boolean, open: Boolean, percent: Int = 80, mode: MlRunMode = MlRunMode.Recent) =
            controller(charging, open, percent).decide(consent = true, paused = false, permission = true, mode = mode)

        MlRunMode.entries.forEach { mode ->
            assertEquals(MlExecutionDecision.PowerBackoff, decision(charging = false, open = false, mode = mode))
            assertEquals(MlExecutionDecision.Run, decision(charging = true, open = false, mode = mode))
            assertEquals(MlExecutionDecision.Run, decision(charging = false, open = true, mode = mode))
        }
        // Below the chosen charge the whole library waits, but the photos just taken do not.
        assertEquals(MlExecutionDecision.PowerBackoff, decision(false, true, percent = 10, mode = MlRunMode.FullLibrary))
        assertEquals(MlExecutionDecision.Run, decision(false, true, percent = 10))
    }

    @Test fun withTheAppClosedAnyNumberOfChangesLeavesOneRequestForTheCharger() {
        repeat(20) { scheduler.onLibraryChanged() }

        val waiting = queued()
        assertTrue(waiting.single().constraints.requiresCharging())
    }

    @Test fun withTheAppOpenChangesShareOneRunThatStartsSoon() {
        LocalAnalysisForegroundState.setForeground(true)
        repeat(20) { scheduler.onLibraryChanged() }

        val soon = queued().single()
        assertFalse(soon.constraints.requiresCharging())
        assertEquals(10_000L, soon.initialDelayMillis)
    }

    @Test fun leavingTheAppHandsTheWorkToTheChargerAndOpeningItTakesItBack() = runBlocking {
        scheduler.onAppForegrounded()
        scheduler.enqueue(MlTaskType.Ocr, MlRunMode.Recent)
        val engine = Engine()
        MlChunkRunner(state, controller(charging = false, open = true)).run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))

        scheduler.onAppBackgrounded()
        assertTrue(queued().single().constraints.requiresCharging())
        val stopped = MlChunkRunner(state, controller(charging = false, open = false))
            .run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))
        assertEquals(MlRunnerResult.Backoff(MlBackoffWait.Charging), stopped)
        assertEquals(1, engine.cursors.size)

        scheduler.onAppForegrounded()
        val again = queued().single()
        assertFalse(again.constraints.requiresCharging())
        assertEquals(0L, again.initialDelayMillis)
        MlChunkRunner(state, controller(charging = false, open = true)).run(engine, MlWorkPolicy.forMode(MlRunMode.Recent))
        assertEquals(listOf(null, MediaKey("external_primary", 50)), engine.cursors)
    }

    private fun queued(): List<WorkInfo> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(MlChunkWorker.uniqueName(MlTaskType.Ocr)).get().filter { !it.state.isFinished }

    private fun controller(charging: Boolean, open: Boolean, percent: Int = 80) = MlExecutionController(
        ThermalStatusProvider { PowerManager.THERMAL_STATUS_NONE },
        AndroidFullAnalysisEligibility(context, { AnalysisBatteryState(percent, charging) }, { open }, { 20 }),
        userWorkloadActive = { false },
    )

    private class Engine : MlTaskEngine {
        val cursors = mutableListOf<MediaKey?>()
        override val task = MlTaskType.Ocr
        override val modelVersion = "v1"
        override fun hasCurrentPermission() = true
        override suspend fun process(afterExclusive: MediaKey?, limit: Int): MlChunkOutcome {
            cursors += afterExclusive
            return MlChunkOutcome.More(MediaKey("external_primary", cursors.size * 50L), 50)
        }
        override suspend fun purgeDerivedData() = Unit
    }
}
