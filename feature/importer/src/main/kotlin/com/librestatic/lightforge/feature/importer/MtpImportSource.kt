package com.librestatic.lightforge.feature.importer

import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.mtp.MtpDevice
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

data class MtpObject(
    val handle: Int,
    val name: String,
    val sizeBytes: Long,
    val dateMillis: Long,
    val isAssociation: Boolean,
)

/** Thin seam over [MtpDevice] so the source logic is testable without USB. */
interface MtpApi {
    fun objects(): List<MtpObject>

    fun thumbnail(handle: Int): ByteArray?

    /** Copies the object to [dest]; false on failure (usually the device went away). */
    fun importTo(handle: Int, dest: File): Boolean

    fun delete(handle: Int): Boolean
}

class AndroidMtpApi(usbDevice: UsbDevice, connection: UsbDeviceConnection) : MtpApi {
    private val device = MtpDevice(usbDevice)

    init {
        if (!device.open(connection)) throw IOException("Cannot open MTP device")
    }

    override fun objects(): List<MtpObject> {
        val out = mutableListOf<MtpObject>()
        for (storage in (device.storageIds ?: IntArray(0))) {
            for (handle in (device.getObjectHandles(storage, 0, 0) ?: IntArray(0))) {
                val info = device.getObjectInfo(handle) ?: continue
                out += MtpObject(
                    handle,
                    info.name.orEmpty(),
                    info.compressedSizeLong,
                    info.dateModified.takeIf { it > 0 } ?: info.dateCreated,
                    info.format == 0x3001,
                )
            }
        }
        return out
    }

    override fun thumbnail(handle: Int): ByteArray? = device.getThumbnail(handle)

    override fun importTo(handle: Int, dest: File): Boolean = device.importFile(handle, dest.absolutePath)

    override fun delete(handle: Int): Boolean = device.deleteObject(handle)

    fun close() = device.close()
}

class MtpImportSource(
    private val api: MtpApi,
    private val cacheDir: File,
    override val id: String,
    override val label: String,
) : ImportSource {
    override suspend fun list(): List<SourceItem> = api.objects()
        .filter { !it.isAssociation && !it.name.startsWith(".") && SourceMime.isMedia(it.name, null) }
        .map {
            SourceItem(it.name, it.sizeBytes, it.dateMillis, SourceMime.resolve(it.name, null), it.handle.toString())
        }

    /** MTP has no random-access stream, so the object is imported into the app cache and deleted on close. */
    override fun open(item: SourceItem): InputStream {
        cacheDir.mkdirs()
        val temp = File(cacheDir, "mtp-${item.handle}-${System.nanoTime()}.tmp")
        if (!api.importTo(item.handle.toInt(), temp)) {
            temp.delete()
            throw IOException("MTP transfer failed for ${item.name}")
        }
        return object : FileInputStream(temp) {
            override fun close() {
                try { super.close() } finally { temp.delete() }
            }
        }
    }

    override fun thumbnail(item: SourceItem): ByteArray? = runCatching { api.thumbnail(item.handle.toInt()) }.getOrNull()

    override fun delete(item: SourceItem): Boolean = runCatching { api.delete(item.handle.toInt()) }.getOrDefault(false)
}
