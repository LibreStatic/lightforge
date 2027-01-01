package com.librestatic.lightforge.feature.viewer.qr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContactPage
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.model.QrPayload
import com.librestatic.lightforge.core.model.QrWifiSecurity
import com.librestatic.lightforge.feature.viewer.R

internal fun QrKind.icon(): ImageVector = when (this) {
    QrKind.Link -> Icons.Outlined.Link
    QrKind.Wifi -> Icons.Outlined.Wifi
    QrKind.Contact -> Icons.Outlined.ContactPage
    QrKind.Phone -> Icons.Outlined.Call
    QrKind.Email -> Icons.Outlined.Email
    QrKind.Event -> Icons.Outlined.CalendarMonth
    QrKind.Place -> Icons.Outlined.Place
    QrKind.Text -> Icons.Outlined.QrCode2
}

/** The chip of one code: its icon and a short reading of what it holds. Tapping it opens the sheet. */
@Composable
internal fun QrChip(code: QrViewerCode, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = when (val text = qrChipText(code.payload)) {
        is QrChipText.Verbatim -> text.text
        is QrChipText.ConnectWifi -> stringResource(R.string.viewer_qr_connect_wifi, text.ssid)
        QrChipText.AddContact -> stringResource(R.string.viewer_qr_add_contact)
        QrChipText.AddEvent -> stringResource(R.string.viewer_qr_add_event)
    }
    ViewerChip(code.payload.kind().icon(), label, onClick, modifier.testTag("viewerQrChip"))
}

/**
 * Full content of one code and what can be done with it. Nothing is opened, dialled or connected
 * until the user taps an action here.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun QrCodeSheet(
    code: QrViewerCode,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onAction: (QrAction) -> Unit = QrCodeSheetDefaults.launcher(LocalContext.current, code.payload),
) {
    val payload = code.payload
    val kind = payload.kind()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        // The photo stays undimmed so the outline around the code is easy to see.
        scrimColor = Color.Transparent,
        modifier = modifier.testTag("viewerQrSheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(kind.icon(), contentDescription = null, Modifier.size(24.dp))
                Text(stringResource(kind.titleRes()), style = MaterialTheme.typography.titleLarge)
            }
            qrWarnings(payload).forEach { QrWarningNote(it) }
            // A URL, phone number or text is shown whole so a lookalike address cannot hide in a shortened form.
            when (payload) {
                is QrPayload.Url -> FullText(payload.url)
                is QrPayload.Phone -> FullText(payload.number)
                is QrPayload.Text -> FullText(payload.raw)
                else -> Unit
            }
            if (payload is QrPayload.Wifi) {
                QrDetailRow(stringResource(R.string.viewer_qr_label_security), wifiSecurityName(payload.security))
                if (payload.security == QrWifiSecurity.Wep && payload.password.isNullOrEmpty()) {
                    Text(stringResource(R.string.viewer_qr_manual_wifi))
                }
            }
            qrDetails(payload).forEach { QrDetailRow(stringResource(it.label.labelRes()), it.value) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                qrActions(payload).forEachIndexed { index, action ->
                    val onClick = { onAction(action) }
                    if (index == 0) Button(onClick) { Text(stringResource(action.labelRes())) }
                    else OutlinedButton(onClick) { Text(stringResource(action.labelRes())) }
                }
            }
        }
    }
}

internal object QrCodeSheetDefaults {
    fun launcher(context: android.content.Context, payload: QrPayload): (QrAction) -> Unit =
        { action -> QrActionLauncher.perform(context, payload, action) }
}

@Composable
private fun FullText(text: String) {
    SelectionContainer {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.fillMaxWidth().testTag("viewerQrFullText"))
    }
}

@Composable
private fun QrDetailRow(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun QrWarningNote(warning: QrWarning) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("viewerQrWarning"),
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Warning, contentDescription = null, Modifier.size(20.dp))
            Text(stringResource(warning.messageRes()), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun wifiSecurityName(security: QrWifiSecurity): String = when (security) {
    QrWifiSecurity.Open -> stringResource(R.string.viewer_qr_security_open)
    QrWifiSecurity.Wep -> "WEP"
    QrWifiSecurity.Wpa -> "WPA/WPA2"
    QrWifiSecurity.Wpa3 -> "WPA3"
}

private fun QrKind.titleRes() = when (this) {
    QrKind.Link -> R.string.viewer_qr_title_link
    QrKind.Wifi -> R.string.viewer_qr_title_wifi
    QrKind.Contact -> R.string.viewer_qr_title_contact
    QrKind.Phone -> R.string.viewer_qr_title_phone
    QrKind.Email -> R.string.viewer_qr_title_email
    QrKind.Event -> R.string.viewer_qr_title_event
    QrKind.Place -> R.string.viewer_qr_title_location
    QrKind.Text -> R.string.viewer_qr_title_text
}

private fun QrWarning.messageRes() = when (this) {
    QrWarning.NotHttps -> R.string.viewer_qr_warn_not_https
    QrWarning.LookalikeHost -> R.string.viewer_qr_warn_lookalike
    QrWarning.UserInfo -> R.string.viewer_qr_warn_userinfo
    QrWarning.UnsafeScheme -> R.string.viewer_qr_warn_unsafe
}

private fun QrAction.labelRes() = when (this) {
    QrAction.Open -> R.string.viewer_qr_act_open
    QrAction.Copy -> R.string.viewer_qr_act_copy
    QrAction.Share -> R.string.viewer_qr_act_share
    QrAction.ConnectWifi -> R.string.viewer_qr_act_connect
    QrAction.CopyPassword -> R.string.viewer_qr_act_copy_password
    QrAction.AddContact -> R.string.viewer_qr_act_add_contact
    QrAction.Call -> R.string.viewer_qr_act_call
    QrAction.Email -> R.string.viewer_qr_act_email
    QrAction.AddToCalendar -> R.string.viewer_qr_act_add_event
    QrAction.OpenLocation -> R.string.viewer_qr_act_open_location
}

private fun QrDetailLabel.labelRes() = when (this) {
    QrDetailLabel.Network -> R.string.viewer_qr_label_network
    QrDetailLabel.Name -> R.string.viewer_qr_label_name
    QrDetailLabel.Organization -> R.string.viewer_qr_label_organization
    QrDetailLabel.JobTitle -> R.string.viewer_qr_label_job_title
    QrDetailLabel.Phone -> R.string.viewer_qr_label_phone
    QrDetailLabel.Email -> R.string.viewer_qr_label_email
    QrDetailLabel.Website -> R.string.viewer_qr_label_website
    QrDetailLabel.Address -> R.string.viewer_qr_label_address
    QrDetailLabel.Subject -> R.string.viewer_qr_label_subject
    QrDetailLabel.Message -> R.string.viewer_qr_label_message
    QrDetailLabel.Event -> R.string.viewer_qr_label_event
    QrDetailLabel.Starts -> R.string.viewer_qr_label_starts
    QrDetailLabel.Ends -> R.string.viewer_qr_label_ends
    QrDetailLabel.Place -> R.string.viewer_qr_label_place
    QrDetailLabel.Description -> R.string.viewer_qr_label_description
    QrDetailLabel.Coordinates -> R.string.viewer_qr_label_coordinates
    QrDetailLabel.Query -> R.string.viewer_qr_label_query
}

/**
 * Outline of the tapped code, drawn inside the photo's transformed layer so it follows zoom, pan and
 * turns. [imageRect] is the fitted image in layer coordinates and [layerScale] keeps the stroke a
 * constant width on screen.
 */
@Composable
internal fun QrOutline(code: QrViewerCode, imageRect: Rect, layerScale: Float, modifier: Modifier = Modifier) {
    val outline = MaterialTheme.colorScheme.primary
    val halo = MaterialTheme.colorScheme.scrim
    Canvas(modifier.fillMaxSize().testTag("viewerQrOutline")) {
        if (imageRect.isEmpty) return@Canvas
        val scale = layerScale.coerceAtLeast(0.0001f)
        val pad = 6.dp.toPx() / scale
        val topLeft = Offset(imageRect.left + code.left * imageRect.width - pad, imageRect.top + code.top * imageRect.height - pad)
        val size = Size((code.right - code.left) * imageRect.width + pad * 2, (code.bottom - code.top) * imageRect.height + pad * 2)
        val corner = CornerRadius(8.dp.toPx() / scale)
        // A dark halo under the colored stroke keeps the outline visible on both light and dark photos.
        drawRoundRect(halo.copy(alpha = 0.6f), topLeft, size, corner, Stroke(width = 6.dp.toPx() / scale))
        drawRoundRect(outline, topLeft, size, corner, Stroke(width = 3.dp.toPx() / scale))
    }
}
