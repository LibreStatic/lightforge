package com.librestatic.lightforge.feature.viewer.slideshow

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.preferences.SlideshowSettings
import com.librestatic.lightforge.core.preferences.SlideshowTransition
import com.librestatic.lightforge.feature.viewer.R

const val SLIDESHOW_OPTIONS_SHEET_TEST_TAG = "slideshow-options-sheet"
const val SLIDESHOW_START_TEST_TAG = "slideshow-start"

/**
 * The slideshow options in a modal bottom sheet. Every change is reported at once so it can be
 * saved as the last choice. With [onStart] the sheet ends in a Start button (the entry points);
 * without it the options apply live to the slideshow that is running.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideshowOptionsSheet(
    settings: SlideshowSettings,
    onSettingsChange: (SlideshowSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onStart: (() -> Unit)? = null,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = modifier.testTag(SLIDESHOW_OPTIONS_SHEET_TEST_TAG),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.slideshow_options_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.slideshow_interval),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            ChipRow {
                SlideshowSettings.IntervalSeconds.forEach { seconds ->
                    FilterChip(
                        selected = settings.intervalSeconds == seconds,
                        onClick = { onSettingsChange(settings.copy(intervalSeconds = seconds)) },
                        label = { Text(stringResource(R.string.slideshow_interval_seconds, seconds)) },
                        modifier = Modifier.testTag("slideshow-interval-$seconds"),
                    )
                }
            }
            Text(
                stringResource(R.string.slideshow_transition),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = 8.dp),
            )
            ChipRow {
                SlideshowTransition.entries.forEach { transition ->
                    FilterChip(
                        selected = settings.transition == transition,
                        onClick = { onSettingsChange(settings.copy(transition = transition)) },
                        label = {
                            Text(
                                stringResource(
                                    when (transition) {
                                        SlideshowTransition.Fade -> R.string.slideshow_transition_fade
                                        SlideshowTransition.KenBurns -> R.string.slideshow_transition_ken_burns
                                    },
                                ),
                            )
                        },
                        modifier = Modifier.testTag("slideshow-transition-${transition.name}"),
                    )
                }
            }
            SwitchRow(stringResource(R.string.slideshow_shuffle), settings.shuffle, "slideshow-shuffle") {
                onSettingsChange(settings.copy(shuffle = it))
            }
            SwitchRow(stringResource(R.string.slideshow_include_videos), settings.includeVideos, "slideshow-include-videos") {
                onSettingsChange(settings.copy(includeVideos = it))
            }
            SwitchRow(stringResource(R.string.slideshow_repeat), settings.repeat, "slideshow-repeat") {
                onSettingsChange(settings.copy(repeat = it))
            }
            SwitchRow(stringResource(R.string.slideshow_keep_screen_on), settings.keepScreenOn, "slideshow-keep-screen-on") {
                onSettingsChange(settings.copy(keepScreenOn = it))
            }
            if (onStart != null) {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 16.dp)
                        .testTag(SLIDESHOW_START_TEST_TAG),
                ) {
                    Text(stringResource(R.string.slideshow_start))
                }
            } else {
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, onValueChange = onChange, role = Role.Switch)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}
