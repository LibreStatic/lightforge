package com.librestatic.lightforge.feature.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.model.MediaKey
import com.librestatic.lightforge.core.model.QrPayloadParser
import com.librestatic.lightforge.feature.viewer.qr.QrChip
import com.librestatic.lightforge.feature.viewer.qr.QrCodeSheet
import com.librestatic.lightforge.feature.viewer.qr.QrViewerCode
import com.librestatic.lightforge.feature.viewer.qr.ViewerChipRow
import com.librestatic.lightforge.feature.viewer.qr.ViewerQrSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

// Debug-only entry points for the QR chips and sheet. The viewer previews run the real ViewerContent
// with a decoded fake photo and a fake source, so the chip row sits above the real action pill and
// tapping a chip (click tag=viewerQrChip) opens the real sheet and draws the outline on the photo.

/** What a driver preview feeds the viewer: the codes, and a photo with a stand-in QR square at each. */
internal class QrPreviewScene(private val codes: List<QrViewerCode>) {
    val source = object : ViewerQrSource {
        override fun persisted(key: MediaKey): Flow<List<QrViewerCode>?> = flowOf(codes)
        override suspend fun scan(bitmap: Bitmap): List<QrViewerCode> = emptyList()
    }

    fun paint(photo: Bitmap): Bitmap {
        val canvas = Canvas(photo)
        val white = Paint().apply { color = android.graphics.Color.WHITE }
        val black = Paint().apply { color = android.graphics.Color.BLACK }
        codes.forEach { code ->
            val l = code.left * photo.width
            val t = code.top * photo.height
            val r = code.right * photo.width
            val b = code.bottom * photo.height
            canvas.drawRect(l, t, r, b, white)
            val cell = (r - l) / 7f
            for (x in 0 until 7) for (y in 0 until 7) {
                if ((x * 3 + y * 5 + x * y) % 3 == 0) canvas.drawRect(l + x * cell, t + y * cell, l + (x + 1) * cell, t + (y + 1) * cell, black)
            }
        }
        return photo
    }
}

private fun code(raw: String, left: Float, top: Float, size: Float = 0.2f) =
    QrViewerCode(QrPayloadParser.parse(raw), left, top, left + size * 0.75f, top + size)

private val UrlCode = code("https://www.example.com/menu/today?table=7", 0.4f, 0.35f)
private val WifiCode = code("WIFI:T:WPA;S:Cafe Central;P:hunter2;;", 0.1f, 0.15f)
private val ContactCode = code("BEGIN:VCARD\nVERSION:3.0\nFN:Ana Ruiz\nORG:Acme\nTEL:+34600123456\nEMAIL:ana@acme.test\nEND:VCARD", 0.65f, 0.55f)
private val PhoneCode = code("tel:+34600123456", 0.1f, 0.6f)
private val LookalikeCode = code("http://paypal.com@xn--pple-43d.com/login", 0.4f, 0.35f)
private val TextCode = code("Order 4471\nTable 7: two coffees, one tea and a slice of the house cheesecake", 0.4f, 0.35f)
private val ScriptCode = code("javascript:alert(document.cookie)", 0.4f, 0.35f)
private val EventCode = code("BEGIN:VEVENT\nSUMMARY:Launch party\nDTSTART:20261224T200000\nDTEND:20261224T230000\nLOCATION:Calle Mayor 1\nEND:VEVENT", 0.4f, 0.35f)

/** The viewer with one URL code: a single chip above the action pill. */
@Preview
@Composable
fun ViewerQrSingleChipPreview() = ViewerPreviewFrame(selected = 13, detailsOpen = false, qr = QrPreviewScene(listOf(UrlCode)))

/** Several codes: the chips scroll sideways, each with its own icon and reading. */
@Preview
@Composable
fun ViewerQrManyChipsPreview() = ViewerPreviewFrame(
    selected = 13,
    detailsOpen = false,
    qr = QrPreviewScene(listOf(UrlCode, WifiCode, ContactCode, PhoneCode)),
)

/** The chip row alone over a fake photo, with a long text chip. */
@Preview
@Composable
fun ViewerQrChipRowPreview() = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim), contentAlignment = Alignment.BottomCenter) {
        ViewerChipRow(visible = true) {
            listOf(UrlCode, WifiCode, ContactCode, EventCode, TextCode).forEach { QrChip(it, onClick = {}) }
        }
    }
}

@Composable
private fun SheetFrame(code: QrViewerCode) = LightforgeTheme {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        QrCodeSheet(code, onDismiss = {}, onAction = {})
    }
}

/** A link: full address and Open, Copy, Share. */
@Preview
@Composable
fun ViewerQrUrlSheetPreview() = SheetFrame(UrlCode)

/** A link that is not HTTPS, hides a username and uses a punycode host: three warnings. */
@Preview
@Composable
fun ViewerQrWarningSheetPreview() = SheetFrame(LookalikeCode)

/** A Wi-Fi code: network and security, Connect and Copy password; the password is never shown. */
@Preview
@Composable
fun ViewerQrWifiSheetPreview() = SheetFrame(WifiCode)

@Preview
@Composable
fun ViewerQrManualWifiPreview() = SheetFrame(code("WIFI:T:WEP;S:Demo;;", 0.1f, 0.15f))

/** A contact card. */
@Preview
@Composable
fun ViewerQrContactSheetPreview() = SheetFrame(ContactCode)

/** A calendar event. */
@Preview
@Composable
fun ViewerQrEventSheetPreview() = SheetFrame(EventCode)

/** Script-scheme text: a warning and Copy only. */
@Preview
@Composable
fun ViewerQrScriptSheetPreview() = SheetFrame(ScriptCode)
