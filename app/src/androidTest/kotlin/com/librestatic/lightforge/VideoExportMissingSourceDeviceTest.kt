package com.librestatic.lightforge

import android.app.NotificationManager
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.editing.video.VideoEditRecipe
import com.librestatic.lightforge.core.model.work.WorkFailure
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoExportMissingSourceDeviceTest {
    /** It used to vanish without a word. The person now hears why, and can bring the video back and try again. */
    @Test fun anExportWhoseVideoWasDeletedWaitsWithItsReason() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = VideoExportStore.get(context)
        val pendingWork = PendingWork.of(context)
        val gone = MediaStore.Video.Media.EXTERNAL_CONTENT_URI.buildUpon().appendPath("987654321").build()
        val job = store.enqueue(gone, VideoEditRecipe())
        val key = PendingWorkKind.Video.key(job.id)
        try {
            val failed = withTimeout(60_000) {
                store.jobs.first { jobs -> jobs.any { it.id == job.id && it.status == VideoExportJobStatus.Failed } }
            }.first { it.id == job.id }
            assertEquals(context.getString(R.string.pending_work_original_missing), failed.error)
            val stopped = withTimeout(10_000) { pendingWork.stopped.first { it.any { work -> work.key == key } } }
            assertEquals(WorkFailure.SourceMissing, stopped.first { it.key == key }.failure)

            pendingWork.retry(key)
            store.retry(job.id)
            withTimeout(60_000) { pendingWork.stopped.first { it.any { work -> work.key == key } } }
        } finally {
            store.forget(job.id)
            pendingWork.forget(key)
            context.getSystemService(NotificationManager::class.java).cancel(job.id.hashCode() and Int.MAX_VALUE)
        }
    }
}
