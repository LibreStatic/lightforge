package com.librestatic.lightforge

import android.content.Context
import com.librestatic.lightforge.feature.importer.ImportKey
import com.librestatic.lightforge.feature.importer.ImportLedger
import com.librestatic.lightforge.feature.importer.ImportResult
import com.librestatic.lightforge.feature.importer.SourceItem
import com.librestatic.lightforge.feature.importer.matchImportKeys
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

/** Where an import reads from: a folder the user picked (SAF) or a camera attached over USB (MTP). */
internal sealed interface ImportSourceSpec {
    val id: String
    val label: String

    data class Folder(override val id: String, override val label: String, val treeUri: String) : ImportSourceSpec

    data class Camera(override val id: String, override val label: String, val usbName: String) : ImportSourceSpec
}

/**
 * Everything [GalleryImportWorker] needs. Selected items are kept as ledger keys ([ImportKey]), not handles: an
 * MTP handle can change when the camera is reconnected. A date can change too, by the 2 seconds
 * [matchImportKeys] accepts.
 */
internal data class ImportRequest(
    val source: ImportSourceSpec,
    val destination: String?,
    val deleteAfter: Boolean,
    val keys: Set<String>,
) {
    fun serialize(): String = buildString {
        append(Header).append('\n')
        when (source) {
            is ImportSourceSpec.Folder -> { line("kind", "saf"); line("uri", source.treeUri) }
            is ImportSourceSpec.Camera -> { line("kind", "mtp"); line("usb", source.usbName) }
        }
        line("id", source.id)
        line("label", source.label)
        destination?.let { line("destination", it) }
        line("delete", deleteAfter.toString())
        for (k in keys.sorted()) line("key", k)
    }

    private fun StringBuilder.line(name: String, value: String) {
        append(name).append('=').append(URLEncoder.encode(value, "UTF-8")).append('\n')
    }

    private fun wanted(): List<ImportKey> = keys.mapNotNull(ImportKey::parse)

    private fun match(listed: List<SourceItem>): Map<SourceItem, ImportKey> {
        val media = listed.filter { it.kind != null }
        val matches = matchImportKeys(media.map { ImportKey.of(source.id, it) }, wanted())
        return media.indices.mapNotNull { i -> matches[i]?.let { media[i] to it } }.toMap(LinkedHashMap())
    }

    /** The listed items this request selected, in listing order. */
    fun select(listed: List<SourceItem>): List<SourceItem> = match(listed).keys.toList()

    /** The names of requested files that the device does not list and that no run has copied. */
    fun missing(listed: List<SourceItem>, ledger: ImportLedger): List<String> {
        val accounted = match(listed).values.toSet() + ledger.importedKeys(wanted())
        return keys.mapNotNull { text ->
            val key = ImportKey.parse(text)
            if (key == null) text else key.name.takeIf { key !in accounted }
        }
    }

    /** The outcome when the device cannot be reached at all: what earlier runs copied is still copied. */
    fun lost(ledger: ImportLedger): ImportResult.SourceLost {
        val copied = ledger.importedKeys(wanted()).size
        return ImportResult.SourceLost(copied, keys.size - copied)
    }

    /**
     * [result] of a run over the files found, corrected to cover the whole request: [missing] files count as
     * failed, or as left when the device went away.
     */
    fun settle(result: ImportResult, missing: List<String>, ledger: ImportLedger): ImportResult = when (result) {
        is ImportResult.Completed -> result.copy(failed = result.failed + missing)
        is ImportResult.SourceLost -> lost(ledger)
        is ImportResult.NotEnoughSpace -> result.copy(remaining = lost(ledger).remaining)
    }

    companion object {
        private const val Header = "lf-import-request-v1"

        /** Never throws: anything unreadable or incomplete is null. */
        fun parse(text: String?): ImportRequest? = try {
            val lines = text.orEmpty().lines().filter { it.isNotEmpty() }
            if (lines.firstOrNull() != Header) null else {
                val values = HashMap<String, String>()
                val keys = LinkedHashSet<String>()
                for (l in lines.drop(1)) {
                    val name = l.substringBefore('=')
                    val value = URLDecoder.decode(l.substringAfter('=', ""), "UTF-8")
                    if (name == "key") keys += value else values[name] = value
                }
                val id = values["id"]
                val label = values["label"]
                val source = when (values["kind"]) {
                    "saf" -> values["uri"]?.let { u -> if (id != null && label != null) ImportSourceSpec.Folder(id, label, u) else null }
                    "mtp" -> values["usb"]?.let { u -> if (id != null && label != null) ImportSourceSpec.Camera(id, label, u) else null }
                    else -> null
                }
                source?.let { ImportRequest(it, values["destination"], values["delete"] == "true", keys) }
            }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/** The one pending import request, in the app files directory next to the import ledger. */
internal object ImportFiles {
    private fun dir(context: Context) = File(context.filesDir, "import").apply { mkdirs() }

    fun ledgerFile(context: Context) = File(dir(context), "ledger.txt")

    private fun requestFile(context: Context) = File(dir(context), "request.txt")

    fun writeRequest(context: Context, request: ImportRequest) {
        val tmp = File(dir(context), "request.txt.tmp")
        tmp.writeText(request.serialize())
        if (!tmp.renameTo(requestFile(context))) {
            java.nio.file.Files.move(
                tmp.toPath(), requestFile(context).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
            )
        }
    }

    fun readRequest(context: Context): ImportRequest? =
        requestFile(context).takeIf { it.isFile }?.let { runCatching { ImportRequest.parse(it.readText()) }.getOrNull() }

    /** Where the sink stages a file before it is published. */
    fun stageDir(context: Context) = File(context.cacheDir, "import-stage")

    /** Where a camera object is received before it is read as a stream. */
    fun mtpDir(context: Context) = File(context.cacheDir, "import-mtp")

    /**
     * Removes staging files a killed process left behind (they can be whole videos). Only call it when no
     * import is running.
     */
    fun clearStaging(context: Context) {
        for (dir in listOf(stageDir(context), mtpDir(context))) clearDirectory(dir)
    }

    fun clearRequest(context: Context) {
        requestFile(context).delete()
    }
}

/** Deletes what is inside [dir], keeping the directory. */
internal fun clearDirectory(dir: File) {
    dir.listFiles()?.forEach { it.deleteRecursively() }
}
