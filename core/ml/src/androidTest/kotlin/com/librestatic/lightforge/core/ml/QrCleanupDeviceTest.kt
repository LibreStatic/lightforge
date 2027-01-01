package com.librestatic.lightforge.core.ml

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCleanupDeviceTest {
    @Test fun interruptedCleanupSurvivesReopeningAndBlocksEarlyOptIn() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = "qr-cleanup-${UUID.randomUUID()}"
        fun reopen() = LocalAnalysisSwitchStore(context.getSharedPreferences(file, Context.MODE_PRIVATE))
        val qr = LocalAnalysisFeature.QrCodes
        try {
            val first = reopen()
            first.save(LocalAnalysisSwitches.AllOn.withFeature(qr, false).copy(qrCleanupPending = true))
            val interrupted = runCatching {
                first.finishQrCleanup { throw CancellationException("Interrupted before commit") }
            }
            assertTrue(interrupted.exceptionOrNull() is CancellationException)
            val restarted = reopen()
            val off = restarted.load { error("Expected persisted state") }
            assertTrue(off.qrCleanupPending)
            assertFalse(qr in off.remembered)
            restarted.save(off.withFeature(qr, true))
            assertFalse(reopen().load { emptySet() }.isActive(qr))
            var deletions = 0
            val restored = reopen().finishQrCleanup { deletions++ }
            assertTrue(restored.isActive(qr))
            assertFalse(reopen().qrCleanupPending)
            reopen().finishQrCleanup { deletions++ }
            assertEquals(1, deletions)
        } finally {
            context.deleteSharedPreferences(file)
        }
    }
}
