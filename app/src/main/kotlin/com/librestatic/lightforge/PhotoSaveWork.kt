package com.librestatic.lightforge

import com.librestatic.lightforge.core.editing.image.PhotoExportWarning
import com.librestatic.lightforge.core.model.work.PartialWork
import java.io.File

/** A picture some step has made. [file] is where it asked for it, or a part that is already kept. */
internal class DrawnPhoto(
    val file: File,
    val width: Int,
    val height: Int,
    val mimeType: String?,
    val warnings: List<PhotoExportWarning> = emptyList(),
    val missingLookId: String? = null,
)

/** The finished copy, not yet in the library. */
internal data class FinishedPhoto(
    val file: File,
    val mimeType: String,
    val extension: String,
    val warnings: List<PhotoExportWarning>,
    val missingLookId: String?,
)

/** The heavy steps of a save. They throw with the reason when they cannot do it. */
internal interface PhotoSaveTools {
    /** Develops the RAW original into [to], with its capture details where the format has them. */
    suspend fun develop(to: File): DrawnPhoto

    /**
     * Applies the edit to [from], or to the original when null. The picture is written to [to], or kept in [bands]
     * when it is so large that it has to be made in bands.
     */
    suspend fun render(from: File?, to: File, bands: PartialWork): DrawnPhoto

    /** The whole edited picture for the eraser and the cut-out, which work on one bitmap. */
    suspend fun renderWhole(to: File)

    /** Erases the marks from [from]. With [lossless] the result is only a step, and no quality is given up for it. */
    suspend fun erase(from: File, to: File, lossless: Boolean): DrawnPhoto

    suspend fun cutOut(from: File, to: File)
}

/**
 * The steps of a photo save. Each finished one is kept in [parts], so a run after the app was closed starts with the
 * first one that is missing; the drawing of a very large photo goes on inside its own step, band by band.
 */
internal class PhotoSaveSteps(private val parts: PartialWork, private val tools: PhotoSaveTools) {
    /**
     * @param mimeType what the copy is saved as unless a step has to use another format
     * @param geometryAfterRaw whether a developed RAW file still has an edit to apply
     */
    suspend fun make(
        isRaw: Boolean,
        geometryAfterRaw: Boolean,
        hasEraseMarks: Boolean,
        isCutOut: Boolean,
        mimeType: String,
        extension: String,
    ): FinishedPhoto {
        kept()?.let { return it }
        return when {
            isCutOut -> {
                val whole = whole()
                val source = if (hasEraseMarks) parts.part(ErasedPart) { tools.erase(whole, it, lossless = true) } else whole
                val result = parts.part(ResultPart) { tools.cutOut(source, it) }
                keep(FinishedPhoto(result, "image/png", "png", emptyList(), null))
            }
            isRaw && !geometryAfterRaw -> drawn(mimeType, extension) { tools.develop(it) }
            isRaw -> {
                val developed = parts.part(DevelopedPart) { tools.develop(it) }
                drawn("image/jpeg", "jpg") { tools.render(developed, it, parts) }
            }
            hasEraseMarks -> {
                val whole = whole()
                drawn(mimeType, extension) { tools.erase(whole, it, lossless = false) }
            }
            else -> drawn(mimeType, extension) { tools.render(null, it, parts) }
        }
    }

    private suspend fun whole(): File = parts.part(WholePart) { tools.renderWhole(it) }

    private suspend fun drawn(mimeType: String, extension: String, draw: suspend (File) -> DrawnPhoto): FinishedPhoto {
        val draft = parts.draft(ResultPart)
        val drawn = draw(draft)
        val file = if (drawn.file == draft) parts.complete(ResultPart, draft) else drawn.file
        return keep(FinishedPhoto(file, drawn.mimeType ?: mimeType, extension, drawn.warnings, drawn.missingLookId))
    }

    /** What earlier steps were made for is no longer needed once the result exists. */
    private fun keep(photo: FinishedPhoto): FinishedPhoto {
        parts.record(
            ResultNote,
            listOf(
                photo.file.name, photo.mimeType, photo.extension, photo.warnings.joinToString(",") { it.name },
                photo.missingLookId.orEmpty(),
            ).joinToString("\n"),
        )
        listOf(DevelopedPart, WholePart, ErasedPart).forEach(parts::discard)
        return photo
    }

    private fun kept(): FinishedPhoto? {
        val note = parts.value(ResultNote)?.split('\n')?.takeIf { it.size == 5 } ?: return null
        val file = parts.finished(note[0]) ?: return null
        return FinishedPhoto(
            file, note[1], note[2],
            note[3].split(',').mapNotNull { name -> PhotoExportWarning.entries.firstOrNull { it.name == name } },
            note[4].ifEmpty { null },
        )
    }

    private companion object {
        const val DevelopedPart = "developed"
        const val WholePart = "whole"
        const val ErasedPart = "erased.png"
        const val ResultPart = "result"
        const val ResultNote = "result"
    }
}

/**
 * About how much room the steps of a save and its hidden copy in the library take, in bytes. On the safe side for
 * the usual photo, but not so far that a phone with little room is turned away for nothing.
 */
internal fun photoSaveBytes(pixels: Long, isRaw: Boolean, isTiff: Boolean, inBands: Boolean): Long = when {
    pixels <= 0 -> 0
    // Sixteen bits for each of three colors, twice.
    isTiff -> pixels * 12
    // A picture made in bands is saved without loss.
    inBands -> pixels * 4
    isRaw -> pixels * 3 / 2
    else -> pixels
}
