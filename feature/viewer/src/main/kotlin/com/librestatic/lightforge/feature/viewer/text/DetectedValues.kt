package com.librestatic.lightforge.feature.viewer.text

/** What a detected value looks like. Only its shape is judged, never what it means. */
internal enum class DetectedValueKind { Url, Email, Money, DateTime, Phone, Digits }

/** A value found in the photo's text: [text] is copied whole, [display] may be shortened to fit a chip. */
internal data class DetectedValue(val kind: DetectedValueKind, val text: String, val display: String)

private const val MaxDisplayChars = 14
private const val MinDigitsInNumber = 8
private const val MaxDigitsInPhone = 15

private val UrlRegex = Regex("""(?:https?://|(?<![\p{L}\p{N}@._-])www\.)[^\s<>"']+""", RegexOption.IGNORE_CASE)
private val EmailRegex = Regex("""[\p{L}\p{N}._%+-]+@[\p{L}\p{N}-]+(?:\.[\p{L}\p{N}-]+)+""")
// A minus belongs to the amount unless it joins it to a word or number before it, as in a range.
private const val Sign = """(?:(?<![\p{L}\p{N}])[-−])?"""

// Every decimal digit is taken, so an amount is never copied cut short.
private const val Amount = """\d+(?:[.,' ]\d{3})*(?:[.,]\d+)?(?![.,]?\d)"""
private val MoneyRegex = Regex(
    """$Sign[$€£¥]\h?[-−]?$Amount""" +
        """|$Sign$Amount\h?(?:€|EUR\b|USD\b|ARS\b|GBP\b|BRL\b|MXN\b)""",
)
private const val TimePart = """\d{1,2}:\d{2}(?::\d{2})?(?:\h?[AaPp]\.?[Mm]\.?)?"""
private val DateTimeRegex = Regex(
    """(?:\b\d{4}-\d{2}-\d{2}|\b\d{1,2}[/.\-]\d{1,2}[/.\-]\d{2,4}|\b\d{1,2}\h\p{L}{3,10}\.?,?\h\d{4})(?:\h?[·,\-]?\h?$TimePart)?""",
)
private val PhoneRegex = Regex("""(?:\+\d|\(\d)[\d\h().\-]{6,}\d""")
private val DigitsRegex = Regex("""\d{2,}(?:[ \-]\d{2,})*""")

/** No pattern matches or spans this. */
private const val Claimed = '\u0000'

private fun digitCount(text: String) = text.count(Char::isDigit)

/** Drops sentence punctuation after a value; a ")" stays when it closes a "(" inside it, as in some web addresses. */
private fun trimPunctuation(raw: String): String {
    var value = raw
    while (value.isNotEmpty() &&
        (value.last() in ".,;:!?" || (value.last() == ')' && value.count { it == ')' } > value.count { it == '(' }))
    ) {
        value = value.dropLast(1)
    }
    return value
}

/**
 * Money, dates (with their time when it follows), long numbers, emails, phone numbers and web addresses found in [text], in reading
 * order and without repeats. Plain rules on the text alone, so it runs on the device and never guesses a label.
 * Long numbers keep their spaces and dashes exactly as shown.
 */
internal fun detectValues(text: String): List<DetectedValue> {
    // Claimed characters are blanked, so a later kind still finds what stands next to them.
    val unclaimed = StringBuilder(text)
    val found = mutableListOf<Pair<Int, DetectedValue>>()

    fun add(kind: DetectedValueKind, regex: Regex, accept: (String) -> Boolean = { true }) {
        for (match in regex.findAll(unclaimed.toString())) {
            val value = trimPunctuation(match.value).trim()
            if (value.isEmpty() || !accept(value)) continue
            val range = match.range.first until (match.range.first + value.length)
            for (index in range) unclaimed.setCharAt(index, Claimed)
            found += range.first to DetectedValue(kind, value, shortenForChip(value, kind))
        }
    }

    add(DetectedValueKind.Url, UrlRegex)
    add(DetectedValueKind.Email, EmailRegex)
    add(DetectedValueKind.Money, MoneyRegex)
    add(DetectedValueKind.DateTime, DateTimeRegex)
    add(DetectedValueKind.Phone, PhoneRegex) { digitCount(it) in MinDigitsInNumber..MaxDigitsInPhone }
    add(DetectedValueKind.Digits, DigitsRegex) { digitCount(it) >= MinDigitsInNumber }

    return found.sortedBy { it.first }.map { it.second }.distinctBy { it.text }
}

/** A short form for a chip: the start and the end of a long value, joined by an ellipsis. */
internal fun shortenForChip(value: String, kind: DetectedValueKind, maxChars: Int = MaxDisplayChars): String {
    if (value.length <= maxChars) return value
    return when (kind) {
        DetectedValueKind.Money, DetectedValueKind.DateTime -> value
        DetectedValueKind.Digits, DetectedValueKind.Phone -> value.take(4).trimEnd() + "…" + value.takeLast(4).trimStart()
        else -> {
            val tail = (maxChars - 1) / 2
            val head = maxChars - 1 - tail
            value.take(head).trimEnd() + "…" + value.takeLast(tail).trimStart()
        }
    }
}