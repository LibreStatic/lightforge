package com.librestatic.lightforge.feature.semanticsearch

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import com.librestatic.lightforge.core.ml.AnalysisBatteryState
import com.librestatic.lightforge.core.ml.AndroidFullAnalysisEligibility
import com.librestatic.lightforge.core.ml.LocalAnalysisForegroundState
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

/** Search by content follows the same rule as the other analyses, for the whole library and for new photos. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SemanticBackgroundIndexTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var manager: SemanticModelManager

    @Before fun setUp() {
        if (!WorkManager.isInitialized()) {
            WorkManager.initialize(context, Configuration.Builder().setExecutor { }.build())
        }
        WorkManager.getInstance(context).cancelAllWork().result.get()
        LocalAnalysisForegroundState.setForeground(false)
        context.getSharedPreferences("semantic-model-settings", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", true).putString("active_model", "model").putString("active_index", "index").commit()
        manager = SemanticModelManager(context, GalleryDatabaseFactory.open(context))
    }

    @After fun tearDown() {
        manager.close()
        LocalAnalysisForegroundState.setForeground(false)
    }

    @Test fun onBatteryWithTheAppClosedNothingRuns() = runBlocking {
        SemanticIndexMode.entries.forEach { mode ->
            assertFalse(mode.mayRun(rule(charging = false, open = false)))
            assertTrue(mode.mayRun(rule(charging = true, open = false)))
            assertTrue(mode.mayRun(rule(charging = false, open = true)))
        }
        assertFalse(SemanticIndexMode.FullLibrary.mayRun(rule(charging = false, open = true, percent = 10)))
        assertTrue(SemanticIndexMode.Incremental.mayRun(rule(charging = false, open = true, percent = 10)))
    }

    @Test fun changesWithTheAppClosedLeaveOneRequestForTheCharger() {
        repeat(20) { manager.scheduleActiveIndexUpdate() }

        assertTrue(queued().single().constraints.requiresCharging())
    }

    @Test fun openingTheAppStartsItAndLeavingHandsItToTheCharger() {
        manager.scheduleActiveIndexUpdate()

        LocalAnalysisForegroundState.setForeground(true)
        manager.onAppForegrounded()
        val open = queued().single()
        assertFalse(open.constraints.requiresCharging())
        assertEquals(0L, open.initialDelayMillis)

        LocalAnalysisForegroundState.setForeground(false)
        manager.onAppBackgrounded()
        assertTrue(queued().single().constraints.requiresCharging())
    }

    private fun queued(): List<WorkInfo> = WorkManager.getInstance(context)
        .getWorkInfosForUniqueWork(SemanticIndexWorker.uniqueName("index")).get().filter { !it.state.isFinished }

    private fun rule(charging: Boolean, open: Boolean, percent: Int = 80) =
        AndroidFullAnalysisEligibility(context, { AnalysisBatteryState(percent, charging) }, { open }, { 20 })
}
