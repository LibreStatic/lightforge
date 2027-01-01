package com.librestatic.lightforge.core.mediastore

import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The same promises as the plain unit test, against the real media library. */
@RunWith(AndroidJUnit4::class)
class ResumableMediaPublisherDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val folder = File(context.cacheDir, "publisher-test")
    private val name = "publisher-test-${System.nanoTime()}"
    private val spec = MediaWriteSpec(
        MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Image, "$name.jpg", "image/jpeg", "Pictures/LightforgePublisherTest",
    )
    private val source = File(folder, "photo.jpg").apply {
        parentFile!!.mkdirs()
        // The library reads it, so it begins like a picture; the rest is only weight.
        writeBytes(byteArrayOf(-1, -40, -1, -32) + Random(5).nextBytes(6_000_000))
    }

    @After
    fun cleanUp() {
        rows().forEach { resolver.delete(it.first, null, null) }
        folder.deleteRecursively()
    }

    /** Every file of this test in the library, and whether it is still hidden. */
    private fun rows(): List<Pair<Uri, Boolean>> = resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.IS_PENDING),
        Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?")
            putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf("$name%"))
        },
        null,
    )!!.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(0)) to (cursor.getInt(1) == 1))
            }
        }
    }

    private fun publisher() = ResumableMediaPublisher(resolver, PartialWork.open(File(folder, "work"), "x"))

    private suspend fun cutShortAt(bytes: Long): Long {
        var first = -1L
        runBlocking {
            joinAll(launch {
                publisher().publish(source, spec, onProgress = {
                    if (first < 0) first = it
                    if (it >= bytes) throw CancellationException("The app was closed")
                })
            })
        }
        return first
    }

    @Test
    fun aCopyCutShortStaysHiddenGoesOnAndIsAddedOnce() = runBlocking {
        assertEquals(0L, cutShortAt(2_000_000))
        assertEquals(listOf(true), rows().map { it.second })
        assertTrue(cutShortAt(4_000_000) >= 2_000_000)
        assertEquals(listOf(true), rows().map { it.second })

        val copy = publisher().publish(source, spec)
        assertEquals(listOf(ContentUris.parseId(copy.uri) to false), rows().map { ContentUris.parseId(it.first) to it.second })
        assertArrayEquals(source.readBytes(), resolver.openInputStream(copy.uri)!!.use { it.readBytes() })

        // Killed right after it became visible, before anybody could note it.
        assertEquals(copy.uri, publisher().publish(source, spec).uri)
        PartialWork.open(File(folder, "work"), "x").record("publication", null)
        assertEquals(copy.uri, publisher().publish(source, spec).uri)
        assertEquals(1, rows().size)
    }

    @Test
    fun onlyHiddenFilesOfJobsThatAreGoneAreDeleted() = runBlocking {
        cutShortAt(1_000_000)
        deleteHiddenRows(context, MediaKind.Image, spec.relativePath, name) { it == "$name.jpg" }
        deleteHiddenRows(context, MediaKind.Image, spec.relativePath, name, addedBeforeMillis = 1_000)
        deleteHiddenRows(context, MediaKind.Image, spec.relativePath, "another")
        assertEquals(1, rows().size)
        deleteHiddenRows(context, MediaKind.Image, spec.relativePath, name)
        assertEquals(0, rows().size)

        publisher().publish(source, spec)
        deleteHiddenRows(context, MediaKind.Image, spec.relativePath, name)
        assertEquals("A visible file is the person's", 1, rows().size)
    }
}
