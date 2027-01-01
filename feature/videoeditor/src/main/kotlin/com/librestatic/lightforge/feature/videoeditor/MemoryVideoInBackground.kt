package com.librestatic.lightforge.feature.videoeditor

import android.net.Uri
import androidx.compose.runtime.staticCompositionLocalOf
import com.librestatic.lightforge.core.editing.video.MemoryVideoProgress
import com.librestatic.lightforge.core.editing.video.MemoryVideoRequest

/** Creates memory videos outside their screen, so one can go on after the screen is left. */
interface MemoryVideoExportHost {
    /** Cancelling the caller cancels the video, unless [leave] was called first. */
    suspend fun export(request: MemoryVideoRequest, onProgress: (MemoryVideoProgress) -> Unit): Uri

    /** True when the video goes on without its screen; false when it has already ended. */
    fun leave(): Boolean
}

/** Null where leaving the screen has to end the export. */
val LocalMemoryVideoExportHost = staticCompositionLocalOf<MemoryVideoExportHost?> { null }
