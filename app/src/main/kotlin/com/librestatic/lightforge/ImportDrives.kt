package com.librestatic.lightforge

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import android.provider.DocumentsContract
import androidx.core.content.IntentCompat
import com.librestatic.lightforge.feature.importer.ImportDeviceKind
import com.librestatic.lightforge.feature.importer.ImportDeviceUi
import java.io.File

/** USB drives and memory cards the system can read. The person still chooses the folder once. */
internal object ImportDrives {
    private fun volumes(context: Context): List<StorageVolume> =
        context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
            .filter { it.isRemovable && it.uuid != null && it.state == Environment.MEDIA_MOUNTED }

    private fun id(volume: StorageVolume) = "volume:${volume.uuid}"

    fun connected(context: Context): List<ImportDeviceUi> = volumes(context).map { volume ->
        val label = volume.getDescription(context)
        val card = listOf("SD", "microSD").any { label.contains(it, ignoreCase = false) }
        ImportDeviceUi(
            id(volume), label, if (card) ImportDeviceKind.MemoryCard else ImportDeviceKind.UsbDrive, allowedFolder(context, volume) != null,
        )
    }

    /** The folder of this drive the person chose last, if the app can still read it. */
    fun allowedFolder(context: Context, deviceId: String): Uri? =
        volumes(context).firstOrNull { id(it) == deviceId }?.let { allowedFolder(context, it) }

    private fun allowedFolder(context: Context, volume: StorageVolume): Uri? =
        context.contentResolver.persistedUriPermissions
            .filter { permission ->
                permission.isReadPermission && permission.uri.authority == "com.android.externalstorage.documents" &&
                    runCatching { DocumentsContract.getTreeDocumentId(permission.uri) }.getOrNull()
                        ?.startsWith("${volume.uuid}:", ignoreCase = true) == true
            }
            .maxByOrNull { it.persistedTime }?.uri

    /**
     * Where the system folder picker should start so that it shows this drive. Cameras keep their photos in DCIM, and
     * the system does not let anyone choose the top of a memory card, so that folder comes first when it is there.
     */
    fun start(context: Context, deviceId: String): Uri? {
        val volume = volumes(context).firstOrNull { id(it) == deviceId } ?: return null
        if (volume.directory?.let { File(it, Environment.DIRECTORY_DCIM).isDirectory } == true) {
            return DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "${volume.uuid}:${Environment.DIRECTORY_DCIM}",
            )
        }
        return IntentCompat.getParcelableExtra(
            volume.createOpenDocumentTreeIntent(), DocumentsContract.EXTRA_INITIAL_URI, Uri::class.java,
        )
    }

    /** The name of the card or drive when [treeUri] is its top or its DCIM folder, or null for any other folder. */
    fun nameForCameraFolder(context: Context, treeUri: Uri): String? {
        if (treeUri.authority != "com.android.externalstorage.documents") return null
        val id = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val path = id.substringAfter(':', "").trim('/')
        if (path.isNotEmpty() && !path.equals(Environment.DIRECTORY_DCIM, ignoreCase = true)) return null
        return volumes(context).firstOrNull { it.uuid.equals(id.substringBefore(':'), ignoreCase = true) }
            ?.getDescription(context)?.takeIf { it.isNotBlank() }
    }

    /** Drives coming and going, for a receiver. */
    fun filter() = android.content.IntentFilter().apply {
        addAction(Intent.ACTION_MEDIA_MOUNTED)
        addAction(Intent.ACTION_MEDIA_UNMOUNTED)
        addAction(Intent.ACTION_MEDIA_REMOVED)
        addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
        addAction(Intent.ACTION_MEDIA_EJECT)
        addDataScheme("file")
    }
}
