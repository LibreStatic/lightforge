package com.librestatic.lightforge.feature.scheduledbackup

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UploadLedgerTest {
    @get:Rule val tmp = TemporaryFolder()

    private val e = LedgerEntry("LF-1-2-a b\tc.jpg", 10, 99)

    @Test
    fun plus_and_contains_are_immutable() {
        val a = UploadLedger()
        val b = a.plus("1:2", e)
        assertFalse("1:2" in a)
        assertTrue("1:2" in b)
        assertEquals(e, b["1:2"])
    }

    @Test
    fun round_trips_tricky_names() {
        val l = UploadLedger().plus("1:2", e).plus("3:4", LedgerEntry("x\nüñ😀.png", 5, 6))
        val back = UploadLedger.parse(l.serialize())
        assertEquals(l, back)
        assertFalse(back.wasCorrupt)
    }

    @Test
    fun corrupt_input_yields_empty_flagged_ledger() {
        for (bad in listOf("garbage", "lf-ledger-v1\nonly\ttwo", "lf-ledger-v1\na\tb\tx\ty", "lf-ledger-v9\n")) {
            val l = UploadLedger.parse(bad)
            assertEquals(0, l.size)
            assertTrue(bad, l.wasCorrupt)
        }
        assertFalse(UploadLedger.parse(null).wasCorrupt)
        assertFalse(UploadLedger.parse("").wasCorrupt)
    }

    @Test
    fun file_store_round_trips_per_profile_and_leaves_no_temp() {
        val dir = File(tmp.root, "sub")
        val store = FileUploadLedgerStore(dir)
        assertEquals(0, store.load("p1").size)
        store.save("p1", UploadLedger().plus("1:2", e))
        store.save("p2/../x", UploadLedger())
        assertEquals(1, store.load("p1").size)
        assertEquals(0, store.load("p2/../x").size)
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".tmp") })
        store.save("p1", UploadLedger().plus("5:6", e))
        assertTrue("5:6" in store.load("p1"))
        assertFalse("1:2" in store.load("p1"))
    }

    @Test
    fun file_store_corrupt_file_loads_empty() {
        val store = FileUploadLedgerStore(tmp.root)
        store.save("p", UploadLedger().plus("1:2", e))
        tmp.root.listFiles()!!.single().writeText("junk")
        val l = store.load("p")
        assertEquals(0, l.size)
        assertTrue(l.wasCorrupt)
    }
}
