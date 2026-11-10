package com.librestatic.lightforge.feature.remotebackup

/**
 * Human-readable location of a server folder, e.g. `nas.local:22/backups` or `files.lan/archive/lightforge`.
 * Joins the share and the root with exactly one slash and no doubled or trailing slash; an empty share or
 * root (or a root of "/") leaves just the host.
 */
internal fun remoteLocationLabel(host: String, share: String, root: String): String {
    val path = listOf(share, root).map { it.trim('/') }.filter { it.isNotEmpty() }.joinToString("/")
    return if (path.isEmpty()) host else "$host/$path"
}
