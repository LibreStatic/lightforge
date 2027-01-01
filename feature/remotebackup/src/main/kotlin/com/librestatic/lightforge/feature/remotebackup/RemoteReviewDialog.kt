package com.librestatic.lightforge.feature.remotebackup

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp

/** What a prepared upload or a downloaded backup holds, and what to do with it. */
@Composable
internal fun RemoteReviewDialog(
    name: String,
    location: String,
    review: RemoteArchiveReview,
    upload: Boolean,
    busy: Boolean,
    allowPartial: Boolean,
    onAllowPartialChange: (Boolean) -> Unit,
    importGlobal: Boolean,
    onImportGlobalChange: (Boolean) -> Unit,
    onUpload: () -> Unit,
    onRestoreToGallery: () -> Unit,
    onRestoreToFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val galleryRestore =
        galleryRestoreChoice(review.manifest, review.organization, allowPartial)
    AlertDialog(
        modifier =
            Modifier.testTag("remote-review").semantics { testTagsAsResourceId = true },
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.remote_review)) },
        text = {
            Column(Modifier.heightIn(max = 460.dp)) {
                LazyColumn(
                    Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        Text(name)
                        Text(location)
                        Text(
                            pluralStringResource(
                                R.plurals.remote_archive_summary,
                                review.manifest.entries.size,
                                review.manifest.version,
                                review.manifest.entries.size,
                                Formatter.formatShortFileSize(context, review.manifest.totalBytes),
                            )
                        )
                        Text(
                            stringResource(
                                if (galleryRestore == GalleryRestoreChoice.PhotosOnly)
                                    R.string.remote_restore_scope_photos
                                else R.string.remote_restore_scope
                            )
                        )
                        review.organization?.let { org ->
                            Text(
                                stringResource(
                                    R.string.remote_org_summary,
                                    org.sourceCount,
                                    org.totalSources,
                                    org.omitted,
                                    org.unresolved,
                                )
                            )
                            if (!upload && org.partial)
                                LabelledCheck(
                                    allowPartial,
                                    onAllowPartialChange,
                                    stringResource(R.string.remote_partial),
                                )
                            if (!upload && org.globalRuleCount > 0)
                                LabelledCheck(
                                    importGlobal,
                                    onImportGlobalChange,
                                    stringResource(R.string.remote_global),
                                )
                        }
                    }
                    items(review.manifest.entries, key = { it.path }) { entry ->
                        Text(
                            entry.name +
                                " · " +
                                Formatter.formatShortFileSize(context, entry.bytes)
                        )
                    }
                }
                // A gray button says why, in sight without scrolling.
                val reason =
                    when (galleryRestore) {
                        GalleryRestoreChoice.NeedsConsent ->
                            stringResource(
                                R.string.remote_gallery_needs_consent,
                                stringResource(R.string.remote_partial),
                            )
                        GalleryRestoreChoice.Unavailable ->
                            stringResource(R.string.remote_gallery_unavailable)
                        else -> null
                    }
                if (!upload && reason != null)
                    Text(
                        reason,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 12.dp).testTag("remote-gallery-reason"),
                    )
            }
        },
        confirmButton = {
            if (upload)
                Button(onClick = onUpload, enabled = !busy) {
                    Text(stringResource(R.string.remote_upload))
                }
            else
                Button(
                    onClick = onRestoreToGallery,
                    enabled = !busy && galleryRestore.allowed,
                    modifier = Modifier.testTag("remote-restore-gallery"),
                ) {
                    Text(stringResource(R.string.remote_gallery))
                }
        },
        // The dialog lines these up with the main button, or wraps them on a narrow screen.
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.remote_back)) }
            if (!upload)
                TextButton(onClick = onRestoreToFolder, enabled = !busy) {
                    Text(stringResource(R.string.remote_restore_folder))
                }
        },
    )
}

@Composable
internal fun LabelledCheck(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    // One control: the label toggles too, and TalkBack reads it together with the box.
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(label, Modifier.weight(1f))
    }
}
