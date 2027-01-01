package com.librestatic.lightforge.core.database

import androidx.room.Entity

data class CleanupSummaryRow(
    val exactGroupCount: Long,
    val exactRecoverableBytes: Long,
    val largeVideoCount: Long,
    val largeVideoBytes: Long,
    val screenshotCount: Long,
    val screenshotBytes: Long,
    val blurryCandidateCount: Long,
    val blurryBytes: Long,
)

/** The copy the user chose to keep in an exact-duplicate group, remembered across refreshes. */
@Entity(tableName = "cleanup_keep_choices", primaryKeys = ["groupId"])
data class CleanupKeepChoiceEntity(
    val groupId: String,
    val volumeName: String,
    val mediaStoreId: Long,
)
