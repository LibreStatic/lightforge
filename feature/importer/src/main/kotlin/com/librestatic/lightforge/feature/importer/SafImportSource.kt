package com.librestatic.lightforge.feature.importer

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import java.io.IOException
import java.io.InputStream

/** One entry of a document tree; thin seam over DocumentsContract so the walk is testable. */
interface SafNode {
    val name: String
    val isDirectory: Boolean
    val sizeBytes: Long
    val lastModified: Long
    val mimeType: String?
    val handle: String

    fun children(): List<SafNode>
}

/** Walks the tree, DCIM subtree first, skipping hidden entries and .thumbnails. */
object SafTreeWalker {
    fun collect(root: SafNode): List<SourceItem> {
        val out = mutableListOf<SourceItem>()
        val top = root.children()
        val dcim = top.filter { it.isDirectory && it.name.equals("DCIM", ignoreCase = true) }
        for (dir in dcim) walk(dir, "", out)
        // The picked folder may itself be DCIM or a camera folder: files directly inside count too.
        for (node in top) if (node !in dcim) walk(node, "", out)
        return out
    }

    private fun walk(node: SafNode, parent: String, out: MutableList<SourceItem>) {
        if (node.name.startsWith(".")) return
        if (node.isDirectory) {
            for (child in node.children()) walk(child, "$parent/${node.name}", out)
            return
        }
        val mime = SourceMime.resolve(node.name, node.mimeType)
        if (SourceMime.kindOf(mime) == null) return
        out += SourceItem(node.name, node.sizeBytes, node.lastModified, mime, node.handle, parent.ifEmpty { "/" })
    }
}

class SafImportSource(
    private val resolver: ContentResolver,
    private val treeUri: Uri,
    override val id: String,
    override val label: String,
) : ImportSource {
    override suspend fun list(): List<SourceItem> {
        val items = try {
            SafTreeWalker.collect(DocumentNode(rootUri(), "", true, 0, 0, null))
        } catch (e: IllegalArgumentException) {
            throw IOException("Cannot read the folder", e)
        }
        // The provider answers with empty folders once the drive is gone, which would look like nothing to import.
        if (!isConnected()) throw IOException("The storage device is not connected")
        return items
    }

    /** The picked folder itself: it cannot be found once its drive or card is taken out. */
    override fun isConnected(): Boolean = try {
        resolver.query(rootUri(), arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
            ?.use { it.moveToFirst() } ?: false
    } catch (_: RuntimeException) {
        false
    }

    private fun rootUri(): Uri =
        DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))

    override fun open(item: SourceItem): InputStream =
        resolver.openInputStream(Uri.parse(item.handle)) ?: throw IOException("Cannot open ${item.name}")

    override fun thumbnail(item: SourceItem, sizePx: Int): ByteArray? = runCatching {
        val bmp = DocumentsContract.getDocumentThumbnail(resolver, Uri.parse(item.handle), android.graphics.Point(sizePx, sizePx), null)
        bmp?.let {
            val out = java.io.ByteArrayOutputStream()
            it.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, out)
            out.toByteArray()
        }
    }.getOrNull()

    override fun delete(item: SourceItem): Boolean =
        runCatching { DocumentsContract.deleteDocument(resolver, Uri.parse(item.handle)) }.getOrDefault(false)

    private inner class DocumentNode(
        private val uri: Uri,
        override val name: String,
        override val isDirectory: Boolean,
        override val sizeBytes: Long,
        override val lastModified: Long,
        override val mimeType: String?,
    ) : SafNode {
        override val handle: String get() = uri.toString()

        override fun children(): List<SafNode> {
            val parentId = DocumentsContract.getDocumentId(uri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            )
            val result = mutableListOf<SafNode>()
            resolver.query(childrenUri, projection, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val mime = c.getString(2)
                    result += DocumentNode(
                        DocumentsContract.buildDocumentUriUsingTree(treeUri, c.getString(0)),
                        c.getString(1).orEmpty(),
                        mime == DocumentsContract.Document.MIME_TYPE_DIR,
                        if (c.isNull(3)) -1 else c.getLong(3),
                        if (c.isNull(4)) 0 else c.getLong(4),
                        mime,
                    )
                }
            }
            return result
        }
    }
}
