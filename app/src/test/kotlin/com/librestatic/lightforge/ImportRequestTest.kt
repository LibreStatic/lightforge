package com.librestatic.lightforge

import com.librestatic.lightforge.feature.importer.ImportLedger
import com.librestatic.lightforge.feature.importer.SourceItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportRequestTest {
    private fun item(name: String, handle: String = "h-$name") = SourceItem(name, 10, 5, "image/jpeg", handle)

    @Test fun roundTripsFolderAndCameraRequests() {
        val folder = ImportRequest(
            ImportSourceSpec.Folder("saf:content://x/tree/a%3Ab", "SD card", "content://x/tree/a%3Ab"),
            destination = "Trips/Italy 2026", deleteAfter = true, keys = setOf("k1\u0000a\u00001\u00002", "k2=weird&\n"),
        )
        assertEquals(folder, ImportRequest.parse(folder.serialize()))
        val camera = ImportRequest(
            ImportSourceSpec.Camera("mtp:054c:0e3a", "Sony A7 IV", "/dev/bus/usb/001/002"),
            destination = null, deleteAfter = false, keys = emptySet(),
        )
        assertEquals(camera, ImportRequest.parse(camera.serialize()))
    }

    @Test fun unreadableInputIsNull() {
        assertNull(ImportRequest.parse(null))
        assertNull(ImportRequest.parse("garbage"))
        assertNull(ImportRequest.parse("lf-import-request-v1\nkind=saf\n"))
        assertNull(ImportRequest.parse("lf-import-request-v1\nkind=mtp\nid=a\nlabel=b\n"))
    }

    @Test fun selectsByLedgerKeyNotHandle() {
        val a = item("a.jpg")
        val b = item("b.jpg")
        val request = ImportRequest(
            ImportSourceSpec.Camera("cam", "Cam", "usb"), null, false, setOf(ImportLedger.keyOf("cam", a)),
        )
        // The camera was re-plugged: same files, new handles.
        val relisted = listOf(item("a.jpg", "99"), item("b.jpg", "100"))
        assertEquals(listOf("99"), request.select(relisted).map { it.handle })
        assertEquals(listOf(a), request.select(listOf(a, b)))
    }

    @Test fun attachOfferIsSilentUnlessEnabled() {
        assertEquals(AttachOffer.Nothing, attachOffer(settingEnabled = false, notificationsAllowed = true))
        assertEquals(AttachOffer.Nothing, attachOffer(settingEnabled = false, notificationsAllowed = false))
        assertEquals(AttachOffer.Notify, attachOffer(settingEnabled = true, notificationsAllowed = true))
        assertEquals(AttachOffer.OpenImport, attachOffer(settingEnabled = true, notificationsAllowed = false))
    }

    @Test fun recognisesPtpAndMtpInterfaces() {
        assertEquals(true, isImportInterface(6, 1, 1, null))
        assertEquals(true, isImportInterface(0xFF, 0xFF, 0, "MTP"))
        assertEquals(false, isImportInterface(0xFF, 0xFF, 0, "ADB"))
        assertEquals(false, isImportInterface(8, 6, 80, null))
    }
}
