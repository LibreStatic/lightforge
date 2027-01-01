package com.librestatic.lightforge.feature.settings

/**
 * The markup of What's new texts: `**bold**` for an action, `{key}` or `{key:Label}` for a control of [NewsControl].
 * Nothing nests and there is no escaping: `*`, `{` and `}` are not used as ordinary characters.
 */
internal sealed interface NewsSpan {
    data class Words(val text: String, val bold: Boolean) : NewsSpan
    data class Control(val key: String, val label: String?) : NewsSpan
}

private val Token = Regex("""\*\*([^*{}]+)\*\*|\{([a-z_]+)(?::([^{}*]+))?\}""")

/** @throws IllegalArgumentException when a mark is left unpaired or malformed. */
internal fun parseNewsMarkup(markup: String): List<NewsSpan> {
    val spans = mutableListOf<NewsSpan>()
    fun words(text: String) {
        require('{' !in text && '}' !in text && "**" !in text) { "Broken markup: $markup" }
        if (text.isNotEmpty()) spans += NewsSpan.Words(text, bold = false)
    }
    var end = 0
    Token.findAll(markup).forEach { match ->
        words(markup.substring(end, match.range.first))
        val (bold, key, label) = match.destructured
        spans += if (bold.isNotEmpty()) NewsSpan.Words(bold, bold = true) else NewsSpan.Control(key, label.ifEmpty { null })
        end = match.range.last + 1
    }
    words(markup.substring(end))
    return spans
}
