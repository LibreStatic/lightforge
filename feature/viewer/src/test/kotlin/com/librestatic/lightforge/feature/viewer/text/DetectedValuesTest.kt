package com.librestatic.lightforge.feature.viewer.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectedValuesTest {
    private fun kinds(text: String) = detectValues(text).map { it.kind to it.text }

    @Test
    fun findsMoneyDateAndLongNumberInReadingOrder() {
        val found = kinds("Comprobante de pago\n21 dic 2026 · 11:18\n\$ 30.000\nLina Prado\n0000 0000 0000\nGracias")
        assertEquals(
            listOf(
                DetectedValueKind.DateTime to "21 dic 2026 · 11:18",
                DetectedValueKind.Money to "\$ 30.000",
                DetectedValueKind.Digits to "0000 0000 0000",
            ),
            found,
        )
    }

    @Test
    fun keepsTheSignAndEveryDecimalOfAnAmount() {
        assertEquals(listOf(DetectedValueKind.Money to "$ 12.3456"), kinds("$ 12.3456"))
        assertEquals(listOf(DetectedValueKind.Money to "-12.30 EUR"), kinds("Refund -12.30 EUR"))
        assertEquals(listOf(DetectedValueKind.Money to "-$5"), kinds("-$5"))
        assertEquals(listOf(DetectedValueKind.Money to "12 EUR"), kinds("10-12 EUR"))
    }

    @Test
    fun keepsANumberThatStandsBesideADate() {
        assertEquals(
            listOf(DetectedValueKind.Digits to "12345678", DetectedValueKind.DateTime to "21/12/2026"),
            kinds("Order 12345678 21/12/2026"),
        )
    }

    @Test
    fun findsMoneyWithCurrencyAfterTheNumber() {
        assertEquals(listOf(DetectedValueKind.Money to "12.30 EUR"), kinds("Total 12.30 EUR"))
        assertEquals(listOf(DetectedValueKind.Money to "€4,90"), kinds("Cake €4,90"))
    }

    @Test
    fun moneyKeepsAllItsDigits() {
        assertEquals(listOf(DetectedValueKind.Money to "$ 1290.00"), kinds("$ 1290.00"))
        assertEquals(listOf(DetectedValueKind.Money to "$ 30.000"), kinds("$ 30.000"))
        assertEquals(listOf(DetectedValueKind.Money to "1.234,56 EUR"), kinds("Total 1.234,56 EUR"))
    }

    @Test
    fun findsNumericDatesAndTimes() {
        assertEquals(listOf(DetectedValueKind.DateTime to "21/12/2026"), kinds("Paid on 21/12/2026"))
        assertEquals(listOf(DetectedValueKind.DateTime to "2026-12-21"), kinds("2026-12-21"))
    }

    @Test
    fun bareClockTimesAreNotValues() {
        assertTrue(detectValues("2:35\n1:52 PM\n2:34 PM\nOpens 09:30").isEmpty())
    }

    @Test
    fun aDateKeepsItsTime() {
        assertEquals(listOf(DetectedValueKind.DateTime to "21/12/2026 09:30"), kinds("Paid 21/12/2026 09:30 ok"))
    }

    @Test
    fun findsEmailsAndUrlsWithoutTrailingPunctuation() {
        assertEquals(listOf(DetectedValueKind.Email to "ana.lopez@example.com"), kinds("Write to ana.lopez@example.com."))
        assertEquals(listOf(DetectedValueKind.Url to "https://example.com/menu"), kinds("See https://example.com/menu, thanks"))
        assertEquals(listOf(DetectedValueKind.Url to "www.example.com"), kinds("www.example.com"))
    }

    @Test
    fun keepsAClosingParenthesisOnlyWhenItIsPartOfTheAddress() {
        val wiki = "https://en.wikipedia.org/wiki/Mercury_(planet)"
        assertEquals(listOf(DetectedValueKind.Url to wiki), kinds("(see $wiki)."))
        assertEquals(listOf(DetectedValueKind.Url to "https://example.com/menu"), kinds("(https://example.com/menu)"))
    }

    @Test
    fun emailDomainIsNotAlsoAUrl() {
        assertEquals(listOf(DetectedValueKind.Email to "ana@www.example.com"), kinds("ana@www.example.com"))
        assertEquals(listOf(DetectedValueKind.Email to "ana@mail.www.example.com"), kinds("ana@mail.www.example.com"))
        assertEquals(listOf(DetectedValueKind.Url to "www.example.com/?to=ana@example.com"), kinds("www.example.com/?to=ana@example.com"))
    }

    @Test
    fun findsPhoneNumbersByShape() {
        assertEquals(listOf(DetectedValueKind.Phone to "+54 11 5555-1234"), kinds("Call +54 11 5555-1234 now"))
        assertEquals(listOf(DetectedValueKind.Phone to "(011) 5555-1234"), kinds("(011) 5555-1234"))
    }

    @Test
    fun shortNumbersAreNotValues() {
        assertTrue(detectValues("Table 7\nOrder 4471\nQty 12").isEmpty())
    }

    @Test
    fun repeatedValuesAppearOnce() {
        assertEquals(1, detectValues("\$ 30.000 and again \$ 30.000").size)
    }

    @Test
    fun longValuesAreShortenedForTheChipButCopiedWhole() {
        val value = detectValues("1234 5678 9012 3456").single()
        assertEquals("1234 5678 9012 3456", value.text)
        assertTrue(value.display.length <= 14)
        assertTrue(value.display.contains("…"))
        assertEquals("1234…3456", value.display)
    }

    @Test
    fun moneyAndDatesAreNeverShortened() {
        assertEquals("21 dic 2026 · 11:18", shortenForChip("21 dic 2026 · 11:18", DetectedValueKind.DateTime))
    }
}
