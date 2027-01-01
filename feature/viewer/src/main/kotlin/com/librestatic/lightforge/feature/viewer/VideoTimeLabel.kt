package com.librestatic.lightforge.feature.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

internal const val VIDEO_TIME_BACK_TEST_TAG = "viewer-time-back"
internal const val VIDEO_TIME_FORWARD_TEST_TAG = "viewer-time-forward"

/** One of the two times beside the seek bar. With [skipSeconds] a tap on it skips that far, [back] or forward. */
@Composable
internal fun VideoTimeLabel(time: String, style: TextStyle, back: Boolean, skipSeconds: Int?, onSkip: (Int) -> Unit, enabled: Boolean = true) {
    if (skipSeconds == null) {
        Text(time, style = style)
        return
    }
    val label = pluralStringResource(
        if (back) R.plurals.viewer_seek_back_description else R.plurals.viewer_seek_forward_description, skipSeconds, skipSeconds,
    )
    Box(
        Modifier.clip(CircleShape)
            .clickable(enabled = enabled, onClickLabel = label, role = Role.Button) { onSkip(if (back) -1 else 1) }
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .testTag(if (back) VIDEO_TIME_BACK_TEST_TAG else VIDEO_TIME_FORWARD_TEST_TAG),
        contentAlignment = Alignment.Center,
    ) { Text(time, style = style, maxLines = 1) }
}
