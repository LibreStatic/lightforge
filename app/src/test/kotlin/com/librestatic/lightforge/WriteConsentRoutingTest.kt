package com.librestatic.lightforge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WriteConsentRoutingTest {
    private val owners = listOf("date", "geo", "rename", "xmp")

    private fun pick(blocked: Boolean = false, vararg active: String): String? =
        pickWriteConsentOwner(blocked, owners) { it in active }

    @Test fun noActiveOwnerRoutesNowhere() = assertNull(pick())

    @Test fun eachSingleOwnerIsPicked() {
        owners.forEach { assertEquals(it, pick(false, it)) }
    }

    @Test fun severalActiveOwnersAreAmbiguousAndRouteNowhere() {
        assertNull(pick(false, "date", "xmp"))
        assertNull(pick(false, *owners.toTypedArray()))
    }

    @Test fun aPendingMutationOrPathMoveWinsOverAnActiveOwner() = assertNull(pick(true, "xmp"))
}
