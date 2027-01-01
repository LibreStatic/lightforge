package com.librestatic.lightforge.core.data

import com.librestatic.lightforge.core.model.AlbumFolderRef
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.NaturalOrder
import java.util.Locale

/** Pure rules of album folders, kept free of Android and Room so they can be unit tested on the JVM. */
object AlbumFolderRules {
    /** A top-level folder has depth 1. */
    const val MAX_FOLDER_DEPTH = 8
    const val MaxNameLength = 200
    const val MaxCovers = 4

    private val Whitespace = Regex("\\s+")

    /** Trims and collapses whitespace; blank or over-long names are rejected like album names. */
    fun displayName(name: String): String = name.trim().replace(Whitespace, " ").also {
        require(it.isNotEmpty()) { "Folder name cannot be blank" }
        require(it.length <= MaxNameLength) { "Folder name is too long" }
    }

    fun normalized(displayName: String): String = displayName.lowercase(Locale.ROOT)

    /** [existingNormalizedSiblings] holds the normalized names already taken in the target parent. */
    fun requireNoNameConflict(normalizedName: String, existingNormalizedSiblings: Set<String>) {
        require(normalizedName !in existingNormalizedSiblings) { "A folder with that name already exists here" }
    }

    /** "Trip", "Trip (2)", ... first free name; used when a deleted folder's children move up. */
    fun uniqueName(name: String, takenNormalized: Set<String>): String {
        if (normalized(name) !in takenNormalized) return name
        var n = 2
        while (normalized("$name ($n)") in takenNormalized) n++
        return "$name ($n)"
    }

    /** [parentDepth] is the depth of the folder that will hold the new one (0 = top level). */
    fun requireDepthAllowed(parentDepth: Int, subtreeHeight: Int = 1) {
        require(parentDepth + subtreeHeight <= MAX_FOLDER_DEPTH) { "Folders cannot be nested deeper than $MAX_FOLDER_DEPTH levels" }
    }

    /**
     * Validates moving [folderId] under [newParentId] (null = top level).
     * [descendantIds] is the moved subtree including the folder itself, [subtreeHeight] its number of levels
     * (a lone folder is 1) and [newParentDepth] the depth of the new parent (0 for top level).
     */
    fun requireMoveAllowed(
        folderId: Long,
        newParentId: Long?,
        descendantIds: Set<Long>,
        subtreeHeight: Int,
        newParentDepth: Int,
    ) {
        require(newParentId != folderId) { "A folder cannot be moved into itself" }
        require(newParentId == null || newParentId !in descendantIds) { "A folder cannot be moved into its own subfolder" }
        requireDepthAllowed(newParentDepth, subtreeHeight)
    }

    /** Folder nodes as stored; [id] -> [parentId] forms a forest. */
    data class Node(val id: Long, val parentId: Long?, val name: String)

    /** Direct album covers first, then those of subfolders in name order; at most [MaxCovers], no duplicates. */
    fun mosaicCovers(
        folderId: Long,
        nodes: List<Node>,
        directCovers: Map<Long, List<MediaKey>>,
    ): List<MediaKey> {
        val children = nodes.groupBy { it.parentId }
        val out = LinkedHashSet<MediaKey>()
        fun visit(id: Long) {
            if (out.size >= MaxCovers) return
            directCovers[id].orEmpty().forEach { if (out.size < MaxCovers) out.add(it) }
            children[id].orEmpty().sortedWith(compareBy(NaturalOrder) { it.name }).forEach { visit(it.id) }
        }
        visit(folderId)
        return out.toList()
    }

    /** Ids of [folderId] and everything below it. */
    fun subtree(folderId: Long, nodes: List<Node>): Set<Long> {
        val children = nodes.groupBy { it.parentId }
        val out = LinkedHashSet<Long>()
        val stack = ArrayDeque(listOf(folderId))
        while (stack.isNotEmpty()) {
            val id = stack.removeLast()
            if (out.add(id)) children[id].orEmpty().forEach { stack.addLast(it.id) }
        }
        return out
    }

    /** Breadcrumb from the root down to [folderId]; empty when the folder is unknown. Cycles are cut. */
    fun path(folderId: Long, nodes: List<Node>): List<AlbumFolderRef> {
        val byId = nodes.associateBy { it.id }
        val out = ArrayList<AlbumFolderRef>()
        var current = byId[folderId]
        while (current != null && out.size <= MAX_FOLDER_DEPTH * 4 && out.none { it.id == current!!.id }) {
            out.add(AlbumFolderRef(current.id, current.name))
            current = current.parentId?.let(byId::get)
        }
        return out.reversed()
    }
}
