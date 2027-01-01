package com.librestatic.lightforge

import com.librestatic.lightforge.core.model.RawFormats
import com.librestatic.lightforge.feature.photoeditor.canOpenInPhotoEditor
import com.librestatic.lightforge.feature.viewer.PhotoFailure
import com.librestatic.lightforge.feature.viewer.PhotoLoadState

/**
 * Whether the viewer may offer Edit for a photo. Vector files and photos the viewer itself could not
 * read would only open an empty editor. A camera RAW the viewer cannot show is still offered, because
 * the editor develops those files itself.
 */
internal fun photoCanBeEdited(displayName: String?, mimeType: String?, photo: PhotoLoadState?): Boolean {
    if (!canOpenInPhotoEditor(displayName, mimeType)) return false
    val unreadable = (photo as? PhotoLoadState.Error)?.reason == PhotoFailure.CorruptOrUnsupported
    return !unreadable || RawFormats.isRaw(mimeType, displayName)
}
