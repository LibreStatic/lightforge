package com.librestatic.lightforge.feature.scheduledbackup

enum class BackupFrequency {
    Manual,
    Every12Hours,
    Daily,
    Weekly,
}

enum class BackupScopeKind {
    NewSinceLast,
    All,
    Albums,
}

/** [albumIds] are MediaStore bucket ids and only matter for [BackupScopeKind.Albums]. */
data class BackupScope(
    val kind: BackupScopeKind = BackupScopeKind.NewSinceLast,
    val albumIds: Set<Long> = emptySet(),
)

/** A folder offered as what to copy; [bucketId] is the MediaStore bucket id. */
data class AlbumOption(val bucketId: Long, val name: String, val count: Int)

data class BackupSchedule(
    val enabled: Boolean = false,
    val frequency: BackupFrequency = BackupFrequency.Manual,
    val profileId: String? = null,
    val scope: BackupScope = BackupScope(),
    val unmeteredOnly: Boolean = true,
    val chargingOnly: Boolean = true,
    val batteryNotLow: Boolean = true,
) {
    val isPeriodic: Boolean
        get() = enabled && frequency != BackupFrequency.Manual && profileId != null
}
