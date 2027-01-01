package com.librestatic.lightforge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.librestatic.lightforge.core.database.PendingOperationEntity
import com.librestatic.lightforge.core.database.PendingOperationsDatabase
import com.librestatic.lightforge.core.model.EditOperationCodec
import com.librestatic.lightforge.core.model.EditRecipe
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.RawOutputFormat
import com.librestatic.lightforge.feature.photoeditor.PhotoPoint
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Everything needed to make an edited copy of a photo again from its original. */
data class PhotoSaveOrder(
    val recipe: EditRecipe,
    val isRaw: Boolean = false,
    val rawFormat: RawOutputFormat = RawOutputFormat.JpegSrgb,
    val eraseMarks: List<PhotoPoint> = emptyList(),
    val eraseGeometry: List<com.librestatic.lightforge.core.model.EditOperation>? = null,
    /** Set when only the cut-out of the subject at this point is saved. */
    val clipSeed: PhotoPoint? = null,
)

internal object PhotoSaveOrderCodec {
    fun encode(order: PhotoSaveOrder): String = JSONObject()
        .put("recipe", order.recipe.recipeId)
        .put("generation", order.recipe.sourceGenerationModified)
        .put("revision", order.recipe.revision)
        .put("operations", JSONArray(order.recipe.operations.map(EditOperationCodec::encode)))
        .put("raw", order.isRaw)
        .put("rawFormat", order.rawFormat.name)
        .put("erase", points(order.eraseMarks))
        .put("eraseGeometry", order.eraseGeometry?.let { JSONArray(it.map(EditOperationCodec::encode)) })
        .put("clip", order.clipSeed?.let { points(listOf(it)) })
        .toString()

    fun decode(source: MediaKey, text: String): PhotoSaveOrder {
        val json = JSONObject(text)
        return PhotoSaveOrder(
            recipe = EditRecipe(
                recipeId = json.getString("recipe"),
                source = source,
                sourceGenerationModified = json.getLong("generation"),
                operations = json.getJSONArray("operations").strings().map(EditOperationCodec::decode),
                revision = json.getInt("revision"),
            ),
            isRaw = json.getBoolean("raw"),
            rawFormat = RawOutputFormat.valueOf(json.getString("rawFormat")),
            eraseMarks = json.getJSONArray("erase").points(),
            eraseGeometry = json.optJSONArray("eraseGeometry")?.strings()?.map(EditOperationCodec::decode),
            clipSeed = json.optJSONArray("clip")?.points()?.firstOrNull(),
        )
    }

    private fun points(values: List<PhotoPoint>) =
        JSONArray().apply { values.forEach { put(it.x.toDouble()); put(it.y.toDouble()) } }

    private fun JSONArray.points() =
        (0 until length() step 2).map { PhotoPoint(getDouble(it).toFloat(), getDouble(it + 1).toFloat()) }

    private fun JSONArray.strings() = (0 until length()).map(::getString)
}

/** An edited copy that was not finished. [order] is null when it cannot be read any more. */
internal class InterruptedPhotoSave(
    val id: Long,
    val source: MediaKey,
    val uri: Uri,
    val order: PhotoSaveOrder?,
    /** [order] as it was written down, which is what tells whether kept parts belong to it. */
    val orderText: String,
    val preview: Bitmap?,
)

/** The photo copies being made, written down so closing the app does not lose them. */
internal class PendingPhotoSaves(private val context: Context) {
    private val dao by lazy { PendingOperationsDatabase.open(context).operations() }
    private val pictures get() = File(context.filesDir, "pending-operations")

    suspend fun add(id: Long, source: MediaKey, uri: Uri, orderText: String, preview: Bitmap?) = quietly("write down") {
        dao.put(
            PendingOperationEntity(
                id = id, kind = Kind, sourceUri = uri.toString(), sourceVolume = source.volumeName,
                sourceMediaId = source.mediaStoreId, payload = orderText,
                createdAtMillis = System.currentTimeMillis(), attempts = 1,
            ),
        )
        if (preview != null && !preview.isRecycled) {
            pictures.mkdirs()
            picture(id).outputStream().use { preview.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        }
    }

    suspend fun remove(id: Long) = quietly("clear") {
        dao.remove(id)
        picture(id).delete()
    }

    /** Whether the copy is still to be made. True when the list cannot be read, so that no copy is given up for it. */
    suspend fun contains(id: Long): Boolean = withContext(Dispatchers.IO) {
        try { dao.all().any { it.id == id } } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { true }
    }

    /**
     * The copies that were not finished, those that wait for the person included. None is ever dropped here: only its
     * end, or the person, takes a copy off the list. Null when the list cannot be read.
     */
    suspend fun unfinished(): List<InterruptedPhotoSave>? = withContext(Dispatchers.IO) {
        val rows = try { dao.all() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            Log.w(Tag, "Could not read the pending operations", failure)
            return@withContext null
        }
        rows.filter { it.kind == Kind }.map { row ->
            val source = MediaKey(row.sourceVolume, row.sourceMediaId)
            InterruptedPhotoSave(
                id = row.id,
                source = source,
                uri = Uri.parse(row.sourceUri),
                order = runCatching { PhotoSaveOrderCodec.decode(source, row.payload) }.getOrNull(),
                orderText = row.payload,
                preview = runCatching { BitmapFactory.decodeFile(picture(row.id).path) }.getOrNull(),
            )
        }
    }

    private fun picture(id: Long) = File(pictures, "$id.jpg")

    /** Losing the note must not lose the copy itself, which is being made at the same time. */
    private suspend fun quietly(what: String, block: suspend () -> Unit) = withContext(Dispatchers.IO) {
        try { block() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            Log.w(Tag, "Could not $what a pending copy", failure)
        }
        Unit
    }

    private companion object {
        const val Tag = "LightforgePending"
        const val Kind = "photo-copy"
    }
}
