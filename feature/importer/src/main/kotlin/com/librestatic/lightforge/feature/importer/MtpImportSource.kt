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
    /** Handle of the folder it is in; 0 at the top or when unknown. */
    val parent: Int = 0,
)

/** Thin seam over [MtpDevice] so the source logic is testable without USB. */
interface MtpApi {
    fun objects(): List<MtpObject>

    fun thumbnail(handle: Int): ByteArray?

    /** Copies the object to [dest]; false on failure (usually the device went away). */
    fun importTo(handle: Int, dest: File): Boolean

    fun delete(handle: Int): Boolean

    fun isConnected(): Boolean = true
}

class AndroidMtpApi(usbDevice: UsbDevice, connection: UsbDeviceConnection) : MtpApi {
    private val device = MtpDevice(usbDevice)

    init {
        if (!device.open(connection)) throw IOException("Cannot open MTP device")
    }

    override fun objects(): List<MtpObject> {
        val out = mutableListOf<MtpObject>()
        for (storage in (device.storageIds ?: IntArray(0))) {
            out += mtpObjects(
                handles = { folder -> device.getObjectHandles(storage, 0, folder) ?: IntArray(0) },
                info = { handle ->
                    device.getObjectInfo(handle)?.let { info ->
                        MtpObject(
                            handle,
                            info.name.orEmpty(),
                            info.compressedSizeLong,
                            info.dateModified.takeIf { it > 0 } ?: info.dateCreated,
                            info.format == 0x3001,
                            info.parent,
                        )
                    }
                },
            )
        }
        return out
    }

    override fun thumbnail(handle: Int): ByteArray? = device.getThumbnail(handle)

    override fun importTo(handle: Int, dest: File): Boolean = device.importFile(handle, dest.absolutePath)

    override fun delete(handle: Int): Boolean = device.deleteObject(handle)

    override fun isConnected(): Boolean = device.deviceInfo != null

    fun close() = device.close()
}

/**
 * Every object of a storage. Asking for the handles of folder 0 should answer with all of them, but
 * some devices only answer with what is at the top. So any folder that came without contents is asked
 * for them; on a device that listed everything, those are just its empty folders.
 */
internal fun mtpObjects(handles: (folder: Int) -> IntArray, info: (handle: Int) -> MtpObject?): List<MtpObject> {
    val found = LinkedHashMap<Int, MtpObject>()
    fun read(folder: Int) = handles(folder).forEach { if (it !in found) info(it)?.let { item -> found[it] = item } }
    read(0)
    val asked = HashSet<Int>()
    while (true) {
        val filled = found.values.mapTo(HashSet()) { it.parent }
        val pending = found.values.filter { it.isAssociation && it.handle !in filled && asked.add(it.handle) }
        if (pending.isEmpty()) return found.values.toList()
        pending.forEach { read(it.handle) }
    }
}

class MtpImportSource(
    private val api: MtpApi,
    private val cacheDir: File,
    override val id: String,
    override val label: String,
) : ImportSource {
    override suspend fun list(): List<SourceItem> {
        val objects = api.objects()
        // An unplugged camera answers with an empty list, which would look like nothing to import.
        if (!isConnected()) throw IOException("The device is not connected")
        val folders = objects.filter { it.isAssociation }.associateBy { it.handle }
        return objects
            .filter { !it.isAssociation && !it.name.startsWith(".") && SourceMime.isMedia(it.name, null) }
            .map {
                SourceItem(
                    it.name, it.sizeBytes, it.dateMillis, SourceMime.resolve(it.name, null), it.handle.toString(),
                    folderOf(it, folders),
                )
            }
    }

    /** Null when a folder on the way is missing from the listing: half a path would look like another folder. */
    private fun folderOf(item: MtpObject, folders: Map<Int, MtpObject>): String? {
        val names = ArrayDeque<String>()
        var parent = item.parent
        while (parent != 0 && parent != MtpRoot) {
            if (names.size >= MaxFolderDepth) return null
            val folder = folders[parent] ?: return null
            names.addFirst(folder.name)
            parent = folder.parent
        }
        return names.joinToString("/", prefix = "/").takeIf { names.isNotEmpty() }
    }

    override fun isConnected(): Boolean = runCatching { api.isConnected() }.getOrDefault(false)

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

    override fun thumbnail(item: SourceItem, sizePx: Int): ByteArray? = runCatching { api.thumbnail(item.handle.toInt()) }.getOrNull()

    override fun delete(item: SourceItem): Boolean = runCatching { api.delete(item.handle.toInt()) }.getOrDefault(false)

    private companion object {
        /** Some devices use this instead of 0 for the top of the storage. */
        const val MtpRoot = -1
        const val MaxFolderDepth = 32
    }
}
