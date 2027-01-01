package com.librestatic.lightforge

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemDestinationTest {
    private fun parse(destination: String?, date: String? = null, person: String? = null, action: String? = ACTION_OPEN_DESTINATION) =
        systemDestinationFromIntent(action, destination, date, person)

    @Test fun plainDestinationsParse() {
        assertEquals(SystemDestination.Search, parse("search"))
        assertEquals(SystemDestination.Trash, parse("trash"))
        assertEquals(SystemDestination.PrivateAlbum, parse("private_album"))
        assertEquals(SystemDestination.Import, parse("import"))
        assertEquals(SystemDestination.People, parse("people"))
    }

    @Test fun onThisDayNeedsAValidIsoDate() {
        assertEquals(SystemDestination.OnThisDay(LocalDate.of(2026, 11, 9)), parse("on_this_day", date = "2026-11-09"))
        assertNull(parse("on_this_day"))
        assertNull(parse("on_this_day", date = "2026-13-40"))
        assertNull(parse("on_this_day", date = "09/11/2026"))
        assertNull(parse("on_this_day", date = "+20261-01-01"))
    }

    @Test fun personNeedsABoundedId() {
        assertEquals(SystemDestination.Person("c-1"), parse("person", person = "c-1"))
        assertEquals(SystemDestination.Person("x".repeat(128)), parse("person", person = "x".repeat(128)))
        assertNull(parse("person"))
        assertNull(parse("person", person = " "))
        assertNull(parse("person", person = "x".repeat(129)))
    }

    @Test fun unknownMissingOrOversizedDestinationsAreIgnored() {
        assertNull(parse(null))
        assertNull(parse("settings"))
        assertNull(parse("SEARCH"))
        assertNull(parse("s".repeat(5000)))
    }

    @Test fun otherActionsAreIgnored() {
        assertNull(parse("search", action = "android.intent.action.VIEW"))
        assertNull(parse("search", action = null))
        assertNull(parse("search", action = ACTION_OPEN_FOLDER))
    }

    @Test fun privateShortcutIsPublishedOnlyWhenEnabled() {
        val on = privateShortcutPlan(true)
        assertTrue(on.publish && on.enablePinned)
        assertFalse(on.removeDynamic || on.disablePinned)
        val off = privateShortcutPlan(false)
        assertTrue(off.removeDynamic && off.disablePinned)
        assertFalse(off.publish || off.enablePinned)
    }
}
