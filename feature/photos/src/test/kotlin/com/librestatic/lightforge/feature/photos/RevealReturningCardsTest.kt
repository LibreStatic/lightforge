package com.librestatic.lightforge.feature.photos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevealReturningCardsTest {
    @Test fun aCardThatComesBackIsToldApartFromANewOne() {
        assertEquals(CardToReveal(0, true), cardToReveal(listOf("2", "3"), listOf("1", "2"), listOf("1")))
        assertEquals(CardToReveal(2, true), cardToReveal(listOf("1", "2"), listOf("1", "2", "selfies"), listOf("selfies")))
        assertEquals(CardToReveal(2, false), cardToReveal(listOf("1", "2"), listOf("1", "2", "selfies"), emptyList()))
        assertNull(cardToReveal(listOf("1", "2"), listOf("2"), emptyList()))
    }
}
