package com.librestatic.lightforge.core.model

/**
 * What the person decided about a photo of a server (schema 7). The photo itself is in no backup: it is told by its
 * place on the server. [server] stands for the address and the account without saying them.
 */
data class PortableServerMark(
    val server: String,
    /** From the top of the server: "/photos/2024". */
    val folder: String,
    val name: String,
    val isFavorite: Boolean,
    val archivedAtMillis: Long?,
) {
    /** Whether a backup can carry it. */
    val fits: Boolean
        get() = bytes <= MaximumTextBytes

    val bytes: Int
        get() = server.toByteArray().size + folder.toByteArray().size + name.toByteArray().size

    fun validate() {
        require(fits && server.startsWith(AddressPrefix) && server.length > AddressPrefix.length)
        require(folder.startsWith("/") && (folder == "/" || !folder.endsWith("/")))
        require(name.isNotEmpty() && '/' !in name)
        require(folder.split('/').none { it == ".." || it == "." } && name != ".." && name != ".")
        require(isFavorite || archivedAtMillis != null)
        require(archivedAtMillis == null || archivedAtMillis >= 0)
    }

    companion object {
        const val AddressPrefix = "address:"
        const val Maximum = 50_000
        const val MaximumTextBytes = 4096
        /** For all of them together, so that they never leave a backup without room for the rest. */
        const val MaximumTotalBytes = 8 * 1024 * 1024
    }
}
