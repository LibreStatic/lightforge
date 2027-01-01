package com.librestatic.lightforge.core.model.folders

import com.librestatic.lightforge.core.model.NaturalOrder

private class MutableFolderNode<T>(
    val volumeName: String,
    val relativePath: String?,
    val name: String,
) {
    var direct: T? = null
    val children = linkedMapOf<String, MutableFolderNode<T>>()

    fun freeze(order: Comparator<String>): FolderNode<T> = FolderNode(
        volumeName = volumeName,
        relativePath = relativePath,
        name = name,
        direct = direct,
        children = children.values.map { it.freeze(order) }.sortedWith(compareBy(order) { it.name }),
    )
}

/**
 * Builds a forest of folders from flat items.
 *
 * Items whose normalised path is null become roots keyed by volume and [fallbackKeyOf]; the others
 * are placed along their path, creating synthetic intermediate nodes. Roots sort with
 * `external_primary` first, then by volume name, then by [nameOrder]; children sort by [nameOrder].
 * Items that land on the same node (paths that normalise alike) are merged through [combine]; the
 * default keeps the last one.
 */
fun <T> buildFolderForest(
    items: List<T>,
    volumeOf: (T) -> String,
    relativePathOf: (T) -> String?,
    fallbackKeyOf: (T) -> String,
    fallbackNameOf: (T) -> String,
    normalizeRelativePath: (String?) -> String? = ::normalizeFolderPath,
    nameOrder: Comparator<String> = String.CASE_INSENSITIVE_ORDER,
    combine: (existing: T, incoming: T) -> T = { _, incoming -> incoming },
): List<FolderNode<T>> {
    val roots = linkedMapOf<String, MutableFolderNode<T>>()
    items.forEach { item ->
        val volume = volumeOf(item)
        val normalizedPath = normalizeRelativePath(relativePathOf(item))
        if (normalizedPath == null) {
            val rootKey = "$volume|#${fallbackKeyOf(item)}"
            val existing = roots[rootKey]
            if (existing == null) {
                roots[rootKey] = MutableFolderNode<T>(volume, null, fallbackNameOf(item)).also { it.direct = item }
            } else {
                existing.direct = existing.direct?.let { combine(it, item) } ?: item
            }
            return@forEach
        }
        var parentChildren = roots
        val segments = normalizedPath.trimEnd('/').split('/')
        segments.forEachIndexed { index, segment ->
            val path = segments.take(index + 1).joinToString(separator = "/", postfix = "/")
            val node = parentChildren.getOrPut("$volume|$path") { MutableFolderNode(volume, path, segment) }
            if (index == segments.lastIndex) node.direct = node.direct?.let { combine(it, item) } ?: item
            parentChildren = node.children
        }
    }
    return roots.values.map { it.freeze(nameOrder) }
        .sortedWith(
            compareBy<FolderNode<T>> { if (it.volumeName == PRIMARY_VOLUME) 0 else 1 }
                .thenBy { it.volumeName }
                .thenBy(nameOrder) { it.name },
        )
}

private const val PRIMARY_VOLUME = "external_primary"

/** Default path normalisation: backslashes become slashes, blank segments drop, trailing slash added. */
fun normalizeFolderPath(value: String?): String? {
    val segments = value?.replace('\\', '/')?.split('/')?.filter(String::isNotBlank).orEmpty()
    return segments.takeIf(List<String>::isNotEmpty)?.joinToString(separator = "/", postfix = "/")
}

/** Case-insensitive order where digit runs compare numerically: "img2" < "img10". */
val NaturalNameOrder: Comparator<String> = NaturalOrder.Total
