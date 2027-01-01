package com.librestatic.lightforge.feature.collage

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GIFs and collages that are cut short go on from their finished steps and end up in the library once. */
class ResumedCreationDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val photos = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW, Color.CYAN).map { color ->
        File.createTempFile("resumed-creation-", ".png", context.cacheDir).also { file ->
            val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    private val before = outputs()

    @After
    fun cleanUp() {
        (outputs() - before).forEach { resolver.delete(Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "$it"), null, null) }
        photos.forEach(File::delete)
    }

    private fun outputs(): Set<Long> = resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, arrayOf(MediaStore.MediaColumns._ID),
        Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?")
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(context.packageName))
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        },
        null,
    )!!.use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getLong(0)) } }

    private fun bytes(uri: Uri) = resolver.openInputStream(uri)!!.use { it.readBytes() }

    private fun workLeft() = File(context.noBackupFilesDir, "creation-work").list().orEmpty().toList()

    @Test
    fun aGifCutShortAtEveryStepRepeatsNoneOfThem() = runBlocking {
        val request = CreationGifRequest(photos.map { CreationGifSource(Uri.fromFile(it)) }, 2)
        val order = photos.indices.toList()
        val whole = UUID.randomUUID().toString()
        var steps = 0L
        val expected = CreationGifExporter(context).export(whole, request, order, onProgress = {
            steps = maxOf(steps, CreationWork.progress(context, whole))
        })

        val session = UUID.randomUUID().toString()
        var reached = 0L
        while (true) {
            // Each run may finish one more step before the app is "closed".
            val limit = reached + 1
            var ended = false
            joinAll(launch {
                CreationGifExporter(context).export(session, request, order, onProgress = {
                    // The steps are cleared once the GIF is in the library, just before the last report.
                    val now = CreationWork.progress(context, session).takeIf { it > 0 || reached == 0L } ?: reached
                    assertTrue(now >= reached)
                    reached = now
                    if (now >= limit && now < steps) throw CancellationException("The app was closed")
                })
                ended = true
            })
            if (ended) break
            assertTrue("It never ends", limit <= steps + 1)
        }
        assertEquals("Steps that were made twice", steps, reached)
        val made = (outputs() - before).map { Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "$it") } - expected
        assertEquals(1, made.size)
        assertArrayEquals(bytes(expected), bytes(made.single()))
        listOf(whole, session).forEach { CreationWork.forget(context, it) }
    }

    @Test
    fun aGifOrCollageWhosePublicationWasCutShortIsAddedOnce() = runBlocking {
        val gif = CreationGifOrder(UUID.randomUUID().toString(), CreationGifRequest(photos.map { CreationGifSource(Uri.fromFile(it)) }, 2), photos.indices.toList())
        joinAll(launch {
            CreationGifExporter(context).export(gif.sessionId, gif.request, gif.order, onProgress = {
                if (it >= 90) throw CancellationException("The app was closed")
            })
        })
        val gifUri = CreationGifExporter(context).makeAgain(gif)
        assertEquals(1, (outputs() - before).size)
        assertTrue(bytes(gifUri).isNotEmpty())
        assertTrue(workLeft().isEmpty())

        val collage = CreationCollageOrder(
            UUID.randomUUID().toString(), photos.take(4).map { CreationCollageSource(Uri.fromFile(it)) },
            CreationCollageLayout(CreationCollageTemplate.entries.first { it.sourceCount == 4 }, listOf(0, 1, 2, 3)),
        )
        val exporter = CreationCollageExporter(context)
        exporter.prepare(collage.sources, collage.sessionId).keep()
        val kept = CreationWork.progress(context, collage.sessionId)
        assertEquals(4L, kept)
        val picture = exporter.makeAgain(collage)
        assertTrue(bytes(picture).isNotEmpty())
        assertEquals(2, (outputs() - before).size)
        assertTrue(workLeft().isEmpty())
    }
}
