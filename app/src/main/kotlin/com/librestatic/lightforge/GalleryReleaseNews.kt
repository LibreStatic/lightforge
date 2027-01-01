package com.librestatic.lightforge

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import com.librestatic.lightforge.feature.settings.WhatsNewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Play production 1.0.2 (140), 89e09cc45. Draft for build 259 (private testing), see docs/whats-new.md.
// Assign the actual candidate code only after reconciling the final Play release diff.
private const val PREVIOUS_PLAY_CODE = 140
private val candidatePlayCode = BuildConfig.NEWS_CANDIDATE_CODE.takeIf { it > PREVIOUS_PLAY_CODE }

internal fun shouldPresentNews(
    previous: Int,
    candidate: Int?,
    installed: Int,
    seen: Int,
    disabled: Boolean,
    updated: Boolean,
): Boolean = candidate != null && candidate > previous && installed == candidate &&
    updated && !disabled && seen < candidate

@Composable
internal fun GalleryReleaseNews() {
    val candidate = candidatePlayCode ?: return
    val context = LocalContext.current.applicationContext
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(context, candidate) {
        visible = withContext(Dispatchers.IO) {
            val prefs = context.getSharedPreferences("release_news", Context.MODE_PRIVATE)
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val updated = info.lastUpdateTime > info.firstInstallTime
            val show = shouldPresentNews(
                PREVIOUS_PLAY_CODE, candidate, BuildConfig.VERSION_CODE,
                prefs.getInt("seen", 0), prefs.getBoolean("disabled", false), updated,
            )
            // A later reinstall of the same build must not turn first launch into an update.
            if (!updated && BuildConfig.VERSION_CODE == candidate) {
                prefs.edit().putInt("seen", candidate).apply()
            }
            show
        }
    }
    // Wait for the other notices that can open at launch, so that the dialogs never stack.
    if (visible && !otherNoticeShowing()) WhatsNewDialog { never ->
        context.getSharedPreferences("release_news", Context.MODE_PRIVATE).edit()
            .putInt("seen", candidate).putBoolean("disabled", never).apply()
        visible = false
    }
}

/** Kept here because ProductionGalleryApp is at the method size limit. */
@Composable
private fun otherNoticeShowing(): Boolean {
    val activity = LocalActivity.current as? ComponentActivity ?: return false
    val gallery = remember(activity) { ViewModelProvider(activity)[GalleryViewModel::class.java] }
    val storage = remember(activity) { ViewModelProvider(activity)[AdvancedStorageMigrationViewModel::class.java] }
    val memoryRecovery by gallery.manualMomentRecovery.collectAsState()
    val storageOffer by storage.visible.collectAsState()
    val unhide = rememberStorageAccessSettings()?.state?.unhidePromptCount ?: 0
    return memoryRecovery != null || storageOffer || unhide > 0
}
