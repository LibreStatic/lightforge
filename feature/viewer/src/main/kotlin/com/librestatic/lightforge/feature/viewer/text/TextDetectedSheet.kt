package com.librestatic.lightforge.feature.viewer.text

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.feature.viewer.R
import com.librestatic.lightforge.feature.viewer.qr.ViewerChip

/** The chip that announces recognized text; tapping it opens [TextDetectedSheet]. */
@Composable
internal fun TextChip(onClick: () -> Unit, modifier: Modifier = Modifier) {
    ViewerChip(Icons.Outlined.TextFields, stringResource(R.string.viewer_detected_text_chip), onClick, modifier.testTag("viewerTextChip"))
}

/** The recognized [text], selectable, with Copy, Share and (when [onSearch] is set) a search for it. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TextDetectedSheet(
    text: String,
    onDismiss: () -> Unit,
    onSearch: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        scrimColor = Color.Transparent,
        modifier = modifier.testTag("viewerTextSheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.TextFields, contentDescription = null, Modifier.size(24.dp))
                Text(stringResource(R.string.viewer_detected_text_title), style = MaterialTheme.typography.titleLarge)
            }
            SelectionContainer {
                Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().testTag("viewerTextFull"))
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ copyText(context, text) }) { Text(stringResource(R.string.viewer_detected_text_copy)) }
                OutlinedButton({ shareText(context, text) }) { Text(stringResource(R.string.viewer_detected_text_share)) }
                if (onSearch != null) {
                    OutlinedButton({ onDismiss(); onSearch(searchQueryFor(text)) }) { Text(stringResource(R.string.viewer_detected_text_search)) }
                }
            }
        }
    }
}

/** Search box queries are single-line and short; the first lines are enough to find the photo again. */
internal fun searchQueryFor(text: String, maxChars: Int = 80): String =
    text.lineSequence().map(String::trim).filter(String::isNotEmpty).joinToString(" ").take(maxChars).trim()

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.viewer_detected_text_clip_label), text))
    // Android 13+ shows its own clipboard confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, R.string.viewer_detected_text_copied, Toast.LENGTH_SHORT).show()
    }
}

private fun shareText(context: Context, text: String) {
    val send = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
    try {
        context.startActivity(if (context is Activity) send else send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.viewer_qr_unavailable, Toast.LENGTH_SHORT).show()
    }
}
