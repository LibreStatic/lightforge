package com.librestatic.lightforge.feature.cast

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.foundation.layout.Box
import com.librestatic.lightforge.core.designsystem.LightforgeTheme

// Debug-only, zero-argument entry points for tools/compose-driver. They render the real sheet content
// (the modal sheet window itself cannot render headless) on fake state; nothing here touches the network.

private fun fakeDevice(name: String, udn: String, maker: String?, model: String?) = RendererDevice(
    name, udn, maker, model, "http://192.168.1.20:49152/desc.xml",
    ServiceEndpoint("urn:schemas-upnp-org:service:AVTransport:1", "http://192.168.1.20:49152/ctl", null), null,
)

private val devices = listOf(
    fakeDevice("Living room TV", "uuid:1", "Samsung", "UE55TU8000"),
    fakeDevice("Bedroom speaker with a very long friendly name that must not break the row", "uuid:2", null, null),
    fakeDevice("Kitchen display", "uuid:3", "LG", "webOS TV"),
)

private val slideshowOff = CastSlideshowOption(false, 5, {}, {})
private val slideshowOn = CastSlideshowOption(true, 10, {}, {})

private fun casting(
    kind: CastKind = CastKind.Video,
    title: String = "Summer holiday.mp4",
    preparing: Boolean = false,
    playing: Boolean = true,
    slideshow: Boolean = false,
    index: Int = 1,
    count: Int = 24,
) = CastUiState.Casting(
    deviceName = "Living room TV",
    title = title,
    kind = kind,
    preparing = preparing,
    playing = playing,
    positionMs = if (kind == CastKind.Video) 83_000 else 0,
    durationMs = if (kind == CastKind.Video) 312_000 else 0,
    volume = 35,
    index = index,
    count = count,
    slideshow = slideshow,
)

@Composable
private fun SheetHost(state: CastUiState, slideshow: CastSlideshowOption? = null) {
    var shown by remember { mutableStateOf(state) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Box(contentAlignment = Alignment.TopStart) {
                CastSheetContent(shown, onSelectDevice = {}, onRetry = { shown = CastUiState.Searching() }, onGrantPermission = {}, onOpenWifiSettings = {}, controls = CastControls.None, slideshow = slideshow)
            }
        }
    }
}

@Preview
@Composable
fun CastSearchingPreview() = SheetHost(CastUiState.Searching(), slideshowOff)
@Preview
@Composable
fun CastDevicesFoundPreview() = SheetHost(CastUiState.Searching(devices), slideshowOn)
@Preview
@Composable
fun CastNoneFoundPreview() = SheetHost(CastUiState.Searching(timedOut = true), slideshowOff)
@Preview
@Composable
fun CastSearchJourneyPreview() {
    // Walks through a search as it happens, to watch the sheet move from one state to the next.
    val steps = listOf(
        CastUiState.Searching(),
        CastUiState.Searching(timedOut = true),
        CastUiState.Searching(),
        CastUiState.Searching(devices.take(1)),
        casting(preparing = true, playing = false),
    )
    var step by remember { mutableIntStateOf(0) }
    LightforgeTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceDim) {
            Box(contentAlignment = Alignment.BottomCenter) {
                Surface(
                    Modifier.fillMaxWidth().clickable { step = (step + 1) % steps.size }.testTag("cast-journey"),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    CastSheetContent(
                        steps[step], onSelectDevice = {}, onRetry = {}, onGrantPermission = {}, onOpenWifiSettings = {},
                        controls = CastControls.None, slideshow = slideshowOff, modifier = Modifier.padding(top = 24.dp),
                    )
                }
            }
        }
    }
}
@Preview
@Composable
fun CastWifiOffPreview() = SheetHost(CastUiState.WifiOff)
@Preview
@Composable
fun CastPermissionNeededPreview() = SheetHost(CastUiState.PermissionNeeded)
@Preview
@Composable
fun CastErrorUnsupportedPreview() =
    SheetHost(CastUiState.Error(CastErrorReason.UnsupportedFormat, "UPnP error 714 (Illegal MIME-Type)", "Living room TV"))
@Preview
@Composable
fun CastErrorTranscodePreview() =
    SheetHost(CastUiState.Error(CastErrorReason.TranscodeFailed, "The video could not be converted: ERROR_CODE_ENCODING_FAILED", "Living room TV"))
@Preview
@Composable
fun CastPreparingPreview() = SheetHost(casting(preparing = true, playing = false))
@Preview
@Composable
fun CastVideoPreview() = SheetHost(casting())
@Preview
@Composable
fun CastSlideshowPreview() =
    SheetHost(casting(CastKind.Image, "IMG_20260814_1832.jpg", playing = true, slideshow = true, index = 6, count = 48))
@Preview
@Composable
fun CastPhotoPreview() = SheetHost(casting(CastKind.Image, "IMG_20260814_1832.jpg", count = 1, index = 0))
