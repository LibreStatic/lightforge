package com.librestatic.lightforge

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.librestatic.lightforge.feature.photoeditor.PhotoDrawImage
import com.librestatic.lightforge.feature.picker.PickerActivity

/**
 * The photo editor's Draw tab asks for a picture through this: it opens the gallery's own picker (not the system one)
 * and reports the chosen image with its pixel size. Returns the `onPickDrawImage` callback of `PhotoEditorContent`.
 * A pick that cannot be read, or one that arrives after the screen was recreated, is dropped.
 */
@Composable
internal fun rememberDrawImagePicker(): ((PhotoDrawImage) -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<((PhotoDrawImage) -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val callback = pending
        pending = null
        val uri = result.data?.data ?: return@rememberLauncherForActivityResult
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) } }
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            callback?.invoke(PhotoDrawImage(uri.toString(), bounds.outWidth, bounds.outHeight))
        }
    }
    return remember(launcher, context) {
        { onPicked ->
            pending = onPicked
            launcher.launch(
                Intent(context, PickerActivity::class.java).apply {
                    action = Intent.ACTION_GET_CONTENT
                    type = "image/*"
                    addCategory(Intent.CATEGORY_OPENABLE)
                },
            )
        }
    }
}
