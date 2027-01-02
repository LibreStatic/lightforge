package com.librestatic.lightforge

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.storage.StorageManager
import com.librestatic.lightforge.core.database.StorageCategory
import com.librestatic.lightforge.core.database.StorageCategoryRow
import com.librestatic.lightforge.core.database.StorageFolderRow
import com.librestatic.lightforge.feature.collections.StorageBreakdownUi
import com.librestatic.lightforge.feature.collections.StorageFolderUi
import com.librestatic.lightforge.feature.collections.StorageKind
import com.librestatic.lightforge.feature.collections.StorageSegmentUi

/** Total and used bytes of the device's main storage; null when the platform does not answer. */
internal fun deviceStorageBytes(context: Context): Pair<Long, Long>? = runCatching {
    val stats = context.getSystemService(StorageStatsManager::class.java)
    val total = stats.getTotalBytes(StorageManager.UUID_DEFAULT)
    val free = stats.getFreeBytes(StorageManager.UUID_DEFAULT)
    if (total > 0 && free in 0..total) total to (total - free) else null
}.getOrNull()

/** Database aggregates mapped to the chart's model, in the chart's category order. */
internal fun storageBreakdownUi(
    rows: List<StorageCategoryRow>,
    folders: List<StorageFolderRow>,
    device: Pair<Long, Long>?,
): StorageBreakdownUi {
    val byKey = rows.associateBy { it.category }
    return StorageBreakdownUi(
        segments = StorageKind.entries.mapNotNull { kind ->
            byKey[StorageCategory.valueOf(kind.name).key]?.takeIf { it.totalBytes > 0 }
                ?.let { StorageSegmentUi(kind, it.totalBytes, it.itemCount) }
        },
        folders = folders.filter { it.totalBytes > 0 }.map {
            StorageFolderUi(it.volumeName, it.relativePath, it.bucketId, it.displayName, it.totalBytes, it.itemCount)
        },
        deviceTotalBytes = device?.first,
        deviceUsedBytes = device?.second,
    )
}
