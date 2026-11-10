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

    @Test
    fun v2_round_trips_stripped_flag_and_counts() {
        val l = UploadLedger().plus("1:2", e.copy(locationStripped = true)).plus("3:4", e)
        val back = UploadLedger.parse(l.serialize())
        assertEquals(l, back)
        assertTrue(back["1:2"]!!.locationStripped)
        assertFalse(back["3:4"]!!.locationStripped)
        assertEquals(1, back.strippedCount)
        assertTrue(l.serialize().startsWith("lf-ledger-v2\n"))
    }

    @Test
    fun v1_parses_as_not_stripped() {
        val l = UploadLedger.parse("lf-ledger-v1\n1%3A2\tLF-1-2-a.jpg\t10\t99\n")
        assertFalse(l.wasCorrupt)
        assertEquals(LedgerEntry("LF-1-2-a.jpg", 10, 99, false), l["1:2"])
    }

    @Test
    fun bad_v2_rows_are_corrupt() {
        for (bad in listOf(
            "lf-ledger-v2\na\tb\t1\t2",
            "lf-ledger-v2\na\tb\t1\t2\t7",
            "lf-ledger-v2\na\tb\t1\t2\t1\t1",
            "lf-ledger-v1\na\tb\t1\t2\t1",
        )) {
            assertTrue(bad, UploadLedger.parse(bad).wasCorrupt)
        }
    }
}
