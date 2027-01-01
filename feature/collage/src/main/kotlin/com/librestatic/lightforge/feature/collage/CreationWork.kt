package com.librestatic.lightforge.feature.collage

import android.content.ContentResolver
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Finished steps of the GIFs and collages being made, one directory per draft, so that one that is cut short goes on
 * from them. Whatever belongs to no draft that is still to be made can be removed with [sweep].
 */
object CreationWork {
    private val taken = ConcurrentHashMap.newKeySet<String>()

    private fun root(context: Context) = File(context.noBackupFilesDir.canonicalFile, "creation-work")

    private fun directory(context: Context, sessionId: String) =
        File(root(context), PartialWork.sha256(sessionId).take(32))

    /** The steps kept for [sessionId]. [signature] covers what is made from what; the app version is added to it. */
    internal fun open(context: Context, sessionId: String, signature: String): PartialWork {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        return PartialWork.open(directory(context, sessionId), "$version\n$signature")
    }

    /** Only one at a time may use the steps of a draft. False when they are in use. */
    internal fun take(sessionId: String): Boolean = taken.add(sessionId)

    internal fun giveBack(sessionId: String) {
        taken.remove(sessionId)
    }

    /** How far a draft got, see [PartialWork.progress]. */
    fun progress(context: Context, sessionId: String): Long = PartialWork.progressIn(directory(context, sessionId))

    /** Lets go of the steps of a draft that will not be made. */
    fun forget(context: Context, sessionId: String) {
        directory(context, sessionId).deleteRecursively()
    }

    /** Removes the steps of every draft that is not in [keep] and is not being made now. */
    fun sweep(context: Context, keep: Collection<String>) {
        val names = (keep + taken).map { directory(context, it).name }.toSet()
        root(context).listFiles().orEmpty().filter { it.name !in names }.forEach { it.deleteRecursively() }
    }

    /**
     * Removes the hidden, empty gallery entry of a publication that was cut short between being created and being
     * written down. Its name holds a random number that only this publication ever used.
     */
    internal fun removeUnrecorded(context: Context, name: String, relativePath: String) {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
            "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaStore.MediaColumns.IS_PENDING}=1"
        context.contentResolver.delete(
            images,
            Bundle().apply {
                putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(name, relativePath, context.packageName))
                putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
            },
        )
    }
}
