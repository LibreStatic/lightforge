package com.librestatic.lightforge

import com.librestatic.lightforge.core.database.MediaItemEntity
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.feature.collections.cleanupFolderLabel

/**
 * What tells the copies of a duplicate group apart: the folder of each one, or its file name when
 * another copy of the group is in the same folder.
 */
internal fun cleanupCopyLabels(copies: List<Pair<MediaKey, MediaItemEntity>>): Map<MediaKey, String> {
    val perFolder = copies.groupingBy { (_, item) -> item.relativePath }.eachCount()
    return copies.mapNotNull { (key, item) ->
        val folder = cleanupFolderLabel(item.relativePath, item.bucketDisplayName)
        val name = item.displayName?.takeIf { perFolder.getValue(item.relativePath) > 1 && it.isNotBlank() }
        (name ?: folder)?.let { key to it }
    }.toMap()
}
