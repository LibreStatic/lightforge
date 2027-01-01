package com.librestatic.lightforge.core.mediastore

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.exifinterface.media.ExifInterface
import java.io.FileInputStream
import java.io.IOException
import java.time.ZoneId

/** What the save of an edited copy needs to know about the files involved. Both open a file: call them off the main thread. */
object EditedCopyFacts {
    /**
     * The exact capture moment written in the file behind [uri], or null when it has no date (screenshots, chat images,
     * TIFF) or the date has no time zone. Without the zone MediaProvider guesses it from the time the file was written,
     * so a copy edited hours after the shot would be listed hours later than its source.
     */
    fun exactCaptureMillis(resolver: ContentResolver, uri: Uri): Long? =
        exactCaptureMillis { resolver.openFileDescriptor(uri, "r") }

    internal fun exactCaptureMillis(open: () -> ParcelFileDescriptor?): Long? = try {
        open()?.use { descriptor ->
            val exif = FileInputStream(descriptor.fileDescriptor).use(::ExifInterface)
            val offset = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
            if (!ExifCaptureDate.isOffset(offset)) null
            else ExifCaptureDate.millisOf(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL), offset, ZoneId.systemDefault())
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }

    /**
     * True when the system hides the location inside [uri] from this app: ACCESS_MEDIA_LOCATION is missing and the
     * file is not its own. It says nothing about whether the photo has a location, which cannot be known then.
     */
    fun isLocationWithheld(resolver: ContentResolver, uri: Uri): Boolean =
        isLocationWithheld { originalOpener(resolver, uri)("r") }

    internal fun isLocationWithheld(openOriginal: () -> ParcelFileDescriptor?): Boolean = try {
        openOriginal()?.close()
        false
    } catch (_: UnsupportedOperationException) {
        true
    } catch (_: SecurityException) {
        true
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}
