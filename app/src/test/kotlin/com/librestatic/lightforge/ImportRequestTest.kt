package com.librestatic.lightforge

import com.librestatic.lightforge.feature.importer.ImportLedger
import com.librestatic.lightforge.feature.importer.ImportResult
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

    @Test fun aLostDeviceStillReportsWhatWasCopiedBefore() {
        val a = item("a.jpg")
        val request = ImportRequest(
            ImportSourceSpec.Folder("usb", "USB", "content://x"), null, false,
            setOf(ImportLedger.keyOf("usb", a), ImportLedger.keyOf("usb", item("b.jpg"))),
        )
        assertEquals(ImportResult.SourceLost(0, 2), request.lost(ImportLedger()))
        assertEquals(ImportResult.SourceLost(1, 1), request.lost(ImportLedger().markImported("usb", a)))
    }

    /** A FAT drive with 100 photos: the exact times until it is unplugged, even seconds afterwards. */
    private fun fatDrive(remounted: Boolean) = (0 until 100).map { n ->
        val date = 1_700_000_000_000 + n * 1_000L
        SourceItem(
            "IMG_$n.jpg", 10, if (remounted) date - date % 2_000 else date, "image/jpeg", "h$n", "/DCIM/100",
        )
    }

    private fun requestFor(items: List<SourceItem>) = ImportRequest(
        ImportSourceSpec.Folder("usb", "USB", "content://x"), null, false,
        items.mapTo(LinkedHashSet()) { ImportLedger.keyOf("usb", it) },
    )

    private fun copied(items: List<SourceItem>, from: ImportLedger = ImportLedger()) =
        items.fold(from) { ledger, item -> ledger.markImported("usb", item) }

    @Test fun resumingAfterARemountedFatDriveFindsTheOther59Of100() {
        val before = fatDrive(remounted = false)
        val request = requestFor(before)
        val ledger = copied(before.take(41))
        assertEquals(ImportResult.SourceLost(41, 59), request.lost(ledger))

        val after = fatDrive(remounted = true)
        val selected = request.select(after)
        assertEquals(after, selected)
        assertEquals(emptyList<String>(), request.missing(after, ledger))
        // The 41 already copied are not copied again.
        val imported = ledger.imported("usb", after)
        assertEquals(after.drop(41), selected.filter { it !in imported })
        // Unplugged once more: copies noted with either date count.
        assertEquals(ImportResult.SourceLost(71, 29), request.lost(copied(after.subList(41, 71), ledger)))
    }

    @Test fun aRequestedFileThatIsGoneIsNamedAsFailed() {
        val files = fatDrive(remounted = false).take(4)
        val request = requestFor(files)
        // 0 was copied and then deleted from the drive, 1 vanished, 2 was replaced by another file.
        val ledger = copied(files.take(1))
        val listed = listOf(files[2].copy(sizeBytes = 99), files[3])
        assertEquals(listOf(files[3]), request.select(listed))
        val missing = request.missing(listed, ledger)
        assertEquals(listOf("IMG_1.jpg", "IMG_2.jpg"), missing)

        assertEquals(
            ImportResult.Completed(1, listOf("bad.jpg", "IMG_1.jpg", "IMG_2.jpg"), 0),
            request.settle(ImportResult.Completed(1, listOf("bad.jpg"), 0), missing, ledger),
        )
        assertEquals(ImportResult.SourceLost(1, 3), request.settle(ImportResult.SourceLost(0, 1), missing, ledger))
    }

    @Test fun requestsSavedWithoutFoldersStillWork() {
        val listed = fatDrive(remounted = true).take(3)
        val old = requestFor(fatDrive(remounted = false).take(3).map { it.copy(folder = null) })
        assertEquals(listed, old.select(listed))
        assertEquals(ImportResult.SourceLost(2, 1), old.lost(copied(listed.take(2))))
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
