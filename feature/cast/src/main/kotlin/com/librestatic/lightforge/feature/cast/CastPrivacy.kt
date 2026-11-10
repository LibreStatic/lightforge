package com.librestatic.lightforge.feature.cast

import java.util.concurrent.ConcurrentHashMap

/**
 * Decides which items may never be cast. Private-album media lives in the app's own encrypted store and is
 * never a MediaStore item, so anything that is not a library URI is refused. The album's index (which source
 * item went in) is encrypted behind its unlock session and cannot be read from here, so the moment the user
 * moves items into the album [markMovedToPrivate] records their URIs for the life of the process: the
 * MediaStore original can stay in the viewer's timeline until the system confirms its deletion, and it must
 * not be cast in between.
 */
object CastPrivacy {
    private val moved: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun isLibraryUri(scheme: String?, authority: String?): Boolean =
        scheme == "content" && authority == "media"

    /** Remembers [uris] (library item URIs as strings) as belonging to the private album from now on. */
    fun markMovedToPrivate(uris: Collection<String>) {
        moved += uris
    }

    /** True for an item that is not a plain library item, or was moved into the private album. */
    fun isPrivate(uri: String, scheme: String?, authority: String?): Boolean =
        !isLibraryUri(scheme, authority) || uri in moved

    internal fun forgetAllForTests() = moved.clear()
}
