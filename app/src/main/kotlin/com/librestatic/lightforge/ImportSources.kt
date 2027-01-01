package com.librestatic.lightforge

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.provider.DocumentsContract
import com.librestatic.lightforge.feature.importer.AndroidMtpApi
import com.librestatic.lightforge.feature.importer.ImportSource
import com.librestatic.lightforge.feature.importer.MtpImportSource
import com.librestatic.lightforge.feature.importer.SafImportSource
import java.io.File
import java.io.IOException

/** A source that is open and must be closed; [source] is only valid until then. */
internal class OpenedImportSource(val source: ImportSource, private val onClose: () -> Unit = {}) : AutoCloseable {
    override fun close() = onClose()
}

/**
 * True for a still-image (PTP) interface, which is what cameras and phones in "PTP/MTP" mode expose, or
 * for the vendor-specific interface named "MTP" that Android itself treats as MTP.
 */
internal fun isImportInterface(usbClass: Int, subclass: Int, protocol: Int, name: String?): Boolean =
    (usbClass == UsbConstants.USB_CLASS_STILL_IMAGE && subclass == 1 && protocol == 1) ||
        (usbClass == 0xFF && subclass == 0xFF && protocol == 0 && name == "MTP")

/**
 * True when a device with these ids is the camera [specId] names (see [ImportSources.cameraId]). The
 * serial number is unreadable until the user allows the device, so a null [serial] matches on vendor and
 * product alone.
 */
internal fun cameraIdMatches(specId: String, vendorId: Int, productId: Int, serial: String?): Boolean {
    val base = "mtp:%04x:%04x".format(vendorId, productId)
    val known = serial?.takeIf { it.isNotBlank() }
    return when {
        specId == base -> true
        known == null -> specId.startsWith("$base:")
        else -> specId == "$base:$known"
    }
}

internal object ImportSources {
    fun cameras(context: Context): List<UsbDevice> =
        context.getSystemService(UsbManager::class.java)?.deviceList.orEmpty().values
            .filter { device ->
                (0 until device.interfaceCount).any {
                    val i = device.getInterface(it)
                    isImportInterface(i.interfaceClass, i.interfaceSubclass, i.interfaceProtocol, i.name)
                }
            }
            .sortedBy { it.deviceName }

    fun cameraLabel(device: UsbDevice): String =
        device.productName?.takeIf { it.isNotBlank() } ?: device.manufacturerName?.takeIf { it.isNotBlank() } ?: "Camera"

    /** Stable across re-plugging: vendor and product id, plus the serial number when the system lets us read it. */
    fun cameraId(device: UsbDevice): String {
        val serial = runCatching { device.serialNumber }.getOrNull()?.takeIf { it.isNotBlank() }
        return "mtp:%04x:%04x".format(device.vendorId, device.productId) + (serial?.let { ":$it" } ?: "")
    }

    /**
     * The attached device for [spec]. The USB name changes every time the camera is plugged in, so a
     * camera that was re-plugged is found by its id.
     */
    fun attachedCamera(context: Context, spec: ImportSourceSpec.Camera): UsbDevice? {
        fun UsbDevice.matches() =
            cameraIdMatches(spec.id, vendorId, productId, runCatching { serialNumber }.getOrNull())
        val usb = context.getSystemService(UsbManager::class.java) ?: return null
        return usb.deviceList[spec.usbName]?.takeIf { it.matches() } ?: cameras(context).firstOrNull { it.matches() }
    }

    fun cameraSpec(device: UsbDevice) = ImportSourceSpec.Camera(cameraId(device), cameraLabel(device), device.deviceName)

    fun folderSpec(context: Context, treeUri: Uri): ImportSourceSpec.Folder {
        // "DCIM" says nothing about where the photos came from; the name of the card or drive does.
        val name = ImportDrives.nameForCameraFolder(context, treeUri) ?: runCatching {
            val doc = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        }.getOrNull()
        return ImportSourceSpec.Folder("saf:$treeUri", name?.takeIf { it.isNotBlank() } ?: "Folder", treeUri.toString())
    }

    /** Opens [spec]; throws [IOException] when the device is gone, access was lost or it cannot be opened. */
    fun open(context: Context, spec: ImportSourceSpec): OpenedImportSource = when (spec) {
        is ImportSourceSpec.Folder -> OpenedImportSource(
            SafImportSource(context.contentResolver, Uri.parse(spec.treeUri), spec.id, spec.label),
        )
        is ImportSourceSpec.Camera -> {
            val usb = context.getSystemService(UsbManager::class.java) ?: throw IOException("No USB host")
            val device = attachedCamera(context, spec) ?: throw IOException("Device not attached")
            if (!usb.hasPermission(device)) throw IOException("No permission for the device")
            val connection = usb.openDevice(device) ?: throw IOException("Cannot open the device")
            val api = try {
                AndroidMtpApi(device, connection)
            } catch (e: IOException) {
                connection.close()
                throw e
            }
            val source = MtpImportSource(api, ImportFiles.mtpDir(context), spec.id, spec.label)
            OpenedImportSource(source) { runCatching { api.close() }; runCatching { connection.close() } }
        }
    }
}
