package com.librestatic.lightforge.core.mediastore

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why a rename pattern was rejected. */
enum class RenamePatternError { UnclosedBrace, UnmatchedClosingBrace, UnknownToken, BadDateFormat, BadSequence }

/** Result of parsing a rename pattern; parsing never throws. */
sealed interface RenamePatternResult {
    data class Valid(val pattern: RenamePattern) : RenamePatternResult

    /** [position] is the zero-based index in the source text where the problem starts. */
    data class Invalid(val reason: RenamePatternError, val position: Int) : RenamePatternResult
}

/**
 * A parsed batch-rename pattern. Tokens: `{date}`, `{date:FORMAT}`, `{time}`, `{time:FORMAT}`,
 * `{n}`, `{n:DIGITS}`, `{n:DIGITS:START}`, `{name}`, `{album}`; `{{` and `}}` are literal braces.
 */
class RenamePattern private constructor(private val parts: List<Part>) {
    internal sealed interface Part {
        data class Text(val value: String) : Part
        data class Date(val format: String) : Part
        data class Seq(val digits: Int, val start: Long) : Part
        data object Name : Part
        data object Album : Part
    }

    internal val sequenceStart: Long
        get() = parts.filterIsInstance<Part.Seq>().firstOrNull()?.start ?: 1L

    /**
     * Formats the base name (no extension, not sanitized). [index] is the zero-based position of the
     * item in the numbering order.
     */
    fun format(
        index: Int,
        originalBaseName: String,
        albumName: String?,
        dateMillis: Long,
        locale: Locale,
        zone: ZoneId,
    ): String {
        val moment = ZonedDateTime.ofInstant(Instant.ofEpochMilli(dateMillis), zone)
        val out = StringBuilder()
        for (part in parts) {
            when (part) {
                is Part.Text -> out.append(part.value)
                is Part.Date -> out.append(
                    runCatching { DateTimeFormatter.ofPattern(part.format, locale).format(moment) }.getOrDefault(""),
                )
                is Part.Seq -> out.append((part.start + index).toString().padStart(part.digits, '0'))
                Part.Name -> out.append(originalBaseName)
                Part.Album -> out.append(albumName.orEmpty())
            }
        }
        return out.toString()
    }

    companion object {
        private const val MAX_DIGITS = 18

        fun parse(source: String): RenamePatternResult {
            val parts = ArrayList<Part>()
            val text = StringBuilder()
            fun flush() {
                if (text.isNotEmpty()) {
                    parts += Part.Text(text.toString())
                    text.setLength(0)
                }
            }
            var i = 0
            while (i < source.length) {
                val c = source[i]
                when {
                    c == '{' && source.startsWith("{{", i) -> { text.append('{'); i += 2 }
                    c == '}' && source.startsWith("}}", i) -> { text.append('}'); i += 2 }
                    c == '}' -> return RenamePatternResult.Invalid(RenamePatternError.UnmatchedClosingBrace, i)
                    c == '{' -> {
                        val end = source.indexOf('}', i + 1)
                        if (end < 0) return RenamePatternResult.Invalid(RenamePatternError.UnclosedBrace, i)
                        val (part, error) = parseToken(source.substring(i + 1, end))
                        if (part == null) return RenamePatternResult.Invalid(error ?: RenamePatternError.UnknownToken, i)
                        flush()
                        parts += part
                        i = end + 1
                    }
                    else -> { text.append(c); i++ }
                }
            }
            flush()
            return RenamePatternResult.Valid(RenamePattern(parts))
        }

        private fun parseToken(body: String): Pair<Part?, RenamePatternError?> {
            val colon = body.indexOf(':')
            val head = if (colon < 0) body else body.substring(0, colon)
            val arg = if (colon < 0) null else body.substring(colon + 1)
            return when (head) {
                "name" -> (if (arg == null) Part.Name else null) to null
                "album" -> (if (arg == null) Part.Album else null) to null
                "date" -> dateOrTime(arg, "yyyyMMdd") to RenamePatternError.BadDateFormat
                "time" -> dateOrTime(arg, "HHmmss") to RenamePatternError.BadDateFormat
                "n" -> sequence(arg) to RenamePatternError.BadSequence
                else -> null to null
            }
        }

        private fun dateOrTime(arg: String?, default: String): Part? {
            val format = arg ?: default
            val valid = format.isNotEmpty() && runCatching {
                DateTimeFormatter.ofPattern(format, Locale.ROOT).format(ZonedDateTime.now(ZoneId.of("UTC")))
            }.isSuccess
            return if (valid) Part.Date(format) else null
        }

        private fun sequence(arg: String?): Part? {
            if (arg == null) return Part.Seq(1, 1)
            val pieces = arg.split(':')
            val digits = pieces[0].takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toIntOrNull()
            val start = if (pieces.size == 2) {
                pieces[1].takeIf { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }?.toLongOrNull()
            } else if (pieces.size == 1) {
                1L
            } else {
                null
            }
            if (digits == null || digits !in 1..MAX_DIGITS || start == null || start > Long.MAX_VALUE / 4) {
                return null
            }
            return Part.Seq(digits, start)
        }
    }
}

/** One file to rename. Items sharing a [folderKey] live in the same folder. */
data class BatchRenameItem<K>(
    val key: K,
    val currentName: String,
    val dateMillis: Long,
    val albumName: String?,
    val folderKey: String,
)

enum class RenameStatus { Unchanged, Renamed, RenamedWithSuffix, Invalid }

data class PlannedRename<K>(val key: K, val oldName: String, val newName: String, val status: RenameStatus)

object BatchRenamePlanner {
    const val MAX_NAME_BYTES = 255

    fun <K> plan(
        items: List<BatchRenameItem<K>>,
        pattern: RenamePattern,
        existingNamesByFolder: Map<String, Set<String>>,
        locale: Locale,
        zone: ZoneId,
    ): List<PlannedRename<K>> {
        val order = items.indices.sortedWith(
            compareBy<Int> { items[it].dateMillis }.thenBy { items[it].currentName },
        )
        // Candidate (sanitized, capped) name per item, null when invalid.
        val candidates = arrayOfNulls<Pair<String, String>>(items.size) // base to extension
        order.forEachIndexed { rank, idx ->
            val item = items[idx]
            val (base, ext) = splitExtension(item.currentName)
            val formatted = pattern.format(rank, base, item.albumName, item.dateMillis, locale, zone)
            val clean = sanitize(formatted)
            if (clean.isNotEmpty()) candidates[idx] = clean to ext
        }

        val results = arrayOfNulls<PlannedRename<K>>(items.size)
        val byFolder = items.indices.groupBy { items[it].folderKey }
        for ((folder, indices) in byFolder) {
            val taken = HashSet<String>()
            existingNamesByFolder[folder]?.forEach { taken += it.lowercase() }
            // Names freed by items that are really renamed; everything else stays reserved.
            val staying = HashSet<Int>()
            for (idx in indices) {
                val cand = candidates[idx]
                val old = items[idx].currentName
                if (cand == null || fit(cand.first, "", cand.second) == old) staying += idx
            }
            for (idx in indices) {
                if (idx !in staying) taken.remove(items[idx].currentName.lowercase())
            }
            for (idx in staying) taken += items[idx].currentName.lowercase()

            for (idx in order) {
                if (items[idx].folderKey != folder) continue
                val item = items[idx]
                val cand = candidates[idx]
                if (cand == null) {
                    results[idx] = PlannedRename(item.key, item.currentName, item.currentName, RenameStatus.Invalid)
                    continue
                }
                if (idx in staying) {
                    results[idx] = PlannedRename(item.key, item.currentName, item.currentName, RenameStatus.Unchanged)
                    continue
                }
                var counter = 1
                var name = fit(cand.first, "", cand.second)
                while (name.lowercase() in taken) {
                    counter++
                    name = fit(cand.first, " ($counter)", cand.second)
                }
                taken += name.lowercase()
                val status = when {
                    name == item.currentName -> RenameStatus.Unchanged
                    counter > 1 -> RenameStatus.RenamedWithSuffix
                    else -> RenameStatus.Renamed
                }
                results[idx] = PlannedRename(item.key, item.currentName, name, status)
            }
        }
        return results.map { it!! }
    }

    private fun splitExtension(name: String): Pair<String, String> {
        val dot = name.lastIndexOf('.')
        return if (dot <= 0) name to "" else name.substring(0, dot) to name.substring(dot)
    }

    private fun sanitize(raw: String): String {
        val replaced = buildString(raw.length) {
            for (c in raw) append(if (c in "/\\:*?\"<>|" || c.isISOControl()) '_' else c)
        }
        return replaced.trim { it.isWhitespace() }.trimEnd('.').trimStart('.').trim { it.isWhitespace() }
    }

    /** base + suffix + extension, with the base truncated so the whole name fits in 255 UTF-8 bytes. */
    private fun fit(base: String, suffix: String, ext: String): String {
        val budget = MAX_NAME_BYTES - utf8Length(suffix) - utf8Length(ext)
        var used = 0
        var end = 0
        while (end < base.length) {
            val cp = base.codePointAt(end)
            val width = Character.charCount(cp)
            val bytes = utf8Length(base.substring(end, end + width))
            if (used + bytes > budget) break
            used += bytes
            end += width
        }
        return base.substring(0, end).trimEnd().trimEnd('.') + suffix + ext
    }

    private fun utf8Length(s: String) = s.toByteArray(Charsets.UTF_8).size
}
