package com.librestatic.lightforge.core.jxl

/**
 * Budget for the memory libjxl allocates while decoding (excluding the output bitmap). A file's
 * header can declare far more pixels than its size suggests, so a decode that needs more than
 * the budget fails instead of exhausting the process. Thumbnail-sized targets get less, since
 * they are decoded in bulk, often in parallel.
 */
internal object JxlMemoryPolicy {
    const val THUMBNAIL_BUDGET_MB = 512
    const val VIEWER_BUDGET_MB = 1024

    /** Targets up to this many pixels (about 1 MP) are treated as thumbnails. */
    const val THUMBNAIL_MAX_TARGET_PIXELS = 1_048_576L

    fun budgetMb(targetPixels: Long): Int =
        if (targetPixels <= THUMBNAIL_MAX_TARGET_PIXELS) THUMBNAIL_BUDGET_MB else VIEWER_BUDGET_MB
}
