package com.librestatic.lightforge.core.mediastore

import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import com.librestatic.lightforge.core.model.MislabelledMedia
import java.io.ByteArrayOutputStream
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** A JPEG named .mp4, on files this test creates and owns. */
@RunWith(AndroidJUnit4::class)
class MislabelledFileDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val reader = MediaStoreReader(resolver)
    private val store = File(context.cacheDir, "mislabelled-test")
    private var created: Uri? = null

    @Before
    fun setUp() {
        store.delete()
        MislabelledMedia.install(store)
    }

    @After
    fun tearDown() {
        created?.let { resolver.delete(it, null, null) }
        store.delete()
    }

    @Test
    fun aPhotoNamedAsAVideoIsAPhotoAndIsActedOnWhereAndroidFiledIt() {
        val jpeg = ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        val filed = insert("mislabelled-${System.nanoTime()}.mp4", "video/mp4", jpeg)
        val key = MediaKey(MediaStore.VOLUME_EXTERNAL_PRIMARY, ContentUris.parseId(filed))

        val record = present(key)
        assertEquals(MediaKind.Image, record.kind)
        assertEquals("image/jpeg", record.mimeType)
        assertEquals(64, record.width)
        assertEquals(48, record.height)
        assertEquals("image/jpeg", resolver.libraryType(MediaStoreUriFactory.uriFor(key)))

        val shared = ShareCoordinator(resolver).original(
            listOf(ShareCandidate(MediaActionTarget(key, record.kind), record.mimeType)),
        ).intent
        assertEquals("image/jpeg", shared.type)
        assertEquals("image/jpeg", shared.clipData!!.description.getMimeType(0))

        // Trash and restore through the address the app builds from the kind it shows.
        val address = ContentUris.withAppendedId(
            if (MislabelledMedia.indexedAsVideo(key.volumeName, key.mediaStoreId, false)) {
                MediaStore.Video.Media.getContentUri(key.volumeName)
            } else {
                MediaStore.Images.Media.getContentUri(key.volumeName)
            },
            key.mediaStoreId,
        )
        assertEquals(filed, address)
        assertEquals(1, resolver.update(address, trashed(true), null, null))
        assertTrue(present(key).let { it.isTrashed && it.kind == MediaKind.Image })
        assertEquals(1, resolver.update(address, trashed(false), Bundle()))
        assertTrue(present(key).let { !it.isTrashed && it.kind == MediaKind.Image })
        assertEquals(jpeg.size.toLong(), present(key).sizeBytes)
        assertEquals(1, resolver.delete(address, null, null))
        assertEquals(MediaStoreRow.Absent, reader.readRow(key))
        created = null
    }

    /** Writing a file back under its own name must not rename it: declared as it is, Android adds an ending. */
    @Test
    fun aCopyDeclaredByItsNameKeepsTheName() {
        val name = "mislabelled-${System.nanoTime()}.mp4"
        val asItIs = MediaWriteSpec(
            MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Image, name, "image/jpeg", "Pictures/MisTest/",
        )

        assertEquals("$name.jpg", nameAndroidGives(asItIs))

        val declared = asItIs.asNamed()
        assertEquals(MediaKind.Video, declared.kind)
        assertEquals("video/mp4", declared.mimeType)
        assertEquals(name, nameAndroidGives(declared.copy(relativePath = "Movies/MisTest/")))
        // A name that says nothing else keeps the type it has.
        assertEquals("image/jpeg", typeForName("photo.png", "image/jpeg"))
    }

    /** The importer files by what the source says; the folder follows the collection the name leads to. */
    @Test
    fun aCopyDeclaredByItsNameGoesToAFolderOfThatKind() {
        val declared = MediaWriteSpec(
            MediaStore.VOLUME_EXTERNAL_PRIMARY, MediaKind.Video, "imported-${System.nanoTime()}.jpg", "video/mp4",
            "Movies/MisTest/",
        ).asNamed()

        assertEquals("Pictures/MisTest/", declared.relativePath)
        assertEquals(declared.displayName, nameAndroidGives(declared))
    }

    /** Giving a mislabelled file its right ending is what a person would do; Android must not add the old one. */
    @Test
    fun renamingToTheRightEndingAddsNoSecondOne() {
        val stamp = System.nanoTime()
        val bytes = byteArrayOf(-1, -40, -1, -39)
        val uri = requireNotNull(
            resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "renamed-$stamp.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                // A folder that takes both kinds; Android lets no photo sit under Movies.
                put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/MisTest/")
            }),
        )
        val id = ContentUris.parseId(uri)
        val renamed = ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), id)
        try {
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_FAVORITE, 0) }, null, null)
            MislabelledMedia.put(
                MislabelledMedia.Entry(MediaStore.VOLUME_EXTERNAL_PRIMARY, id, MediaKind.Image, "image/jpeg", 1, 1, 0, 4, 1),
            )

            ScopedMediaOperations.rename(
                resolver, MediaActionTarget(MediaKey(MediaStore.VOLUME_EXTERNAL_PRIMARY, id), MediaKind.Image),
                "renamed-$stamp.jpg",
            )

            resolver.query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY, id),
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE), null, null, null,
            )!!.use {
                assertTrue(it.moveToFirst())
                assertEquals("renamed-$stamp.jpg", it.getString(0))
                assertEquals("image/jpeg", it.getString(1))
            }
            assertEquals(bytes.toList(), resolver.openInputStream(renamed)!!.use { it.readBytes() }.toList())
        } finally {
            MislabelledMedia.remove(id)
            resolver.delete(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY, id), null, null)
        }
    }

    private fun nameAndroidGives(spec: MediaWriteSpec): String {
        val collection = if (spec.kind == MediaKind.Video) {
            MediaStore.Video.Media.getContentUri(spec.destinationVolume)
        } else {
            MediaStore.Images.Media.getContentUri(spec.destinationVolume)
        }
        val uri = requireNotNull(
            resolver.insert(collection, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, spec.displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, spec.mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, spec.relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }),
        )
        try {
            return resolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)!!.use {
                it.moveToFirst()
                it.getString(0)
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }

    private fun present(key: MediaKey) = (reader.readRow(key) as MediaStoreRow.Present).record

    private fun trashed(value: Boolean) = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (value) 1 else 0) }

    private fun insert(name: String, mime: String, bytes: ByteArray): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values))
        created = uri
        resolver.openOutputStream(uri)!!.use { it.write(bytes) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }
}
