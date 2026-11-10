package com.librestatic.lightforge.feature.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/**
 * "Keep playing audio in the background". The playback notification needs the notification
 * permission on Android 13+, so turning the switch on asks for it; the setting stays on even if
 * the request is refused (audio then continues without a visible notification).
 */
@Composable
internal fun BackgroundAudioSwitchRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    SettingsSwitchRow(
        stringResource(R.string.settings_background_audio),
        checked,
        supporting = stringResource(R.string.settings_background_audio_summary),
    ) { enabled ->
        onCheckedChange(enabled)
        if (enabled && Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
