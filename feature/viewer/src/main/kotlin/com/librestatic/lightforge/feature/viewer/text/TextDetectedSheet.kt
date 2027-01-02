package com.librestatic.lightforge.feature.viewer.text

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.qr.ViewerChip

/** The chip that announces recognized text; tapping it opens [TextInPhotoPanel]. */
@Composable
internal fun TextChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ViewerChip(Icons.Outlined.TextFields, stringResource(R.string.viewer_detected_text_chip), onClick, modifier.testTag("viewerTextChip"))
}

/** Search box queries are single-line and short; the first lines are enough to find the photo again. */
internal fun searchQueryFor(text: String, maxChars: Int = 80): String =
    text.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ").take(maxChars).trim()

/** Android 13 and later confirm a copy with their own clipboard preview, so the app confirms only before that. */
internal val PlatformConfirmsCopy: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

internal fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.viewer_detected_text_clip_label), text))
}

internal fun shareText(context: Context, text: String) {
    val send = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
    try {
        context.startActivity(if (context is Activity) send else send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.viewer_qr_unavailable, Toast.LENGTH_SHORT).show()
    }
}
