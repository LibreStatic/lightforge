package com.librestatic.lightforge.feature.cast

/**
 * Private-album media lives in the app's own encrypted store and is never a MediaStore item, while
 * every item the viewer can cast comes from MediaStore. Anything else is treated as private and refused.
 */
object CastPrivacy {
    fun isLibraryUri(scheme: String?, authority: String?): Boolean =
        scheme == "content" && authority == "media"
}
