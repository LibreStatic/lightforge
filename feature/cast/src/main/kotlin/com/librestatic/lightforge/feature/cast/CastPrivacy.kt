package com.librestatic.lightforge.feature.cast

import java.io.IOException
import java.io.InputStream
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

    /**
     * True for an item that is not a plain library item, or was moved into the private album. The one exception is the
     * photo or video of a server that the person chose to cast: [permit] says which one, and only until that cast ends.
     */
    fun isPrivate(uri: String, scheme: String?, authority: String?, permit: ServerCastPermit? = null): Boolean =
        (!isLibraryUri(scheme, authority) && permit?.allows(uri) != true) || uri in moved

    /**
     * For the item of a server that is on screen when the person picks a TV. Null for any address that is not one of
     * [serverAuthority], the provider of the server photos, so that nothing else can get through this way.
     */
    fun permitServerItem(uri: String, scheme: String?, authority: String?, serverAuthority: String): ServerCastPermit? =
        if (scheme == "content" && authority == serverAuthority) ServerCastPermit(uri) else null

    internal fun forgetAllForTests() = moved.clear()
}

/** Lets one item of a server be cast, once: when that cast ends, or another one takes its place, it is over for good. */
class ServerCastPermit internal constructor(private val uri: String) {
    @Volatile private var over = false

    val valid: Boolean get() = !over

    fun allows(uri: String): Boolean = valid && uri == this.uri

    internal fun end() {
        over = true
    }
}

/** Gives [source] only while [permit] lasts, whatever address the TV kept. */
internal class PermittedCastSource(private val source: CastSource, private val permit: ServerCastPermit) : CastSource by source {
    override suspend fun prepare() {
        check()
        source.prepare()
    }

    override fun openStream(offset: Long, length: Long?): InputStream {
        check()
        return source.openStream(offset, length)
    }

    private fun check() {
        if (!permit.valid) throw IOException("This cast is over")
    }
}
