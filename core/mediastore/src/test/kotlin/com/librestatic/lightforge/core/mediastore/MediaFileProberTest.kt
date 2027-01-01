package com.librestatic.lightforge.core.mediastore

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.MediaKind
import java.io.FileNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

/** A file that could not be read says nothing about what is in it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MediaFileProberTest {
    private val provider = FileProvider()

    @Before fun register() {
        provider.attachInfo(
            RuntimeEnvironment.getApplication(), ProviderInfo().apply { authority = "media"; exported = true },
        )
        ShadowContentResolver.registerProviderInternal("media", provider)
    }

    private fun probe(kind: MediaKind = MediaKind.Image, mimeType: String = "image/jpeg") =
        MediaFileProber(RuntimeEnvironment.getApplication().contentResolver)
            .probe(MediaKey("external_primary", 7), kind, mimeType, 1, 0, 0, 0, null)

    @Test fun aFileThatCannotBeOpenedSaysNothingAboutItsDate() {
        val found = probe()
        assertTrue(found.unreadable)
        assertFalse(found.hasNoCaptureDate)
    }

    @Test fun aVideoThatCouldNotBeOpenedIsTriedAgain() {
        assertTrue(probe(MediaKind.Video, "video/x-flv").unreadable)
        assertTrue(probe(MediaKind.Video, "video/x-flv").unreadable)
        assertEquals(2, provider.opened)
    }

    private class FileProvider : ContentProvider() {
        var opened = 0
        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            opened++
            throw FileNotFoundException("gone")
        }
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) = null
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }
}
