package com.librestatic.lightforge

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Asks for ACCESS_MEDIA_LOCATION once, right before an edit that rewrites files, so the unredacted original
 * can be read and a photo's GPS is not lost. The edit goes ahead whatever the answer: a denied permission
 * makes the affected files fail later with their own reason. Nothing is asked when it is already granted.
 *
 * The system shows no dialog when photo access was already given: both belong to the same permission group, so it
 * grants this one at once and the answer comes back by itself.
 */
internal class LocationAccessGate(private val isGranted: () -> Boolean) {
    private val mutableRequest = MutableStateFlow(false)
    private var pending: (() -> Unit)? = null
    private var asked = false
    private var refusalTold = false

    /** True while the host should show the system permission dialog. */
    val request: StateFlow<Boolean> get() = mutableRequest

    /** Runs [action] now, or after the permission was answered when it must be asked first. */
    fun run(action: () -> Unit) {
        if (pending != null) return // the system dialog is up; a second tap must not start a second edit
        if (isGranted() || asked) {
            action()
            return
        }
        asked = true
        pending = action
        mutableRequest.value = true
    }

    /**
     * True only the first time it is called after the person said no, for a save that went ahead without the
     * location: they are told once, not after every save.
     */
    fun takeRefusalNotice(): Boolean {
        if (!asked || refusalTold || isGranted()) return false
        refusalTold = true
        return true
    }

    /** The host calls this once the system dialog closed, whatever the answer. */
    fun onAnswered() {
        mutableRequest.value = false
        val action = pending ?: return
        pending = null
        action()
    }
}

/** Launches the system dialog whenever [gate] asks for it. */
@Composable
internal fun LocationAccessLauncher(gate: LocationAccessGate) {
    val requested by gate.request.collectAsState()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { gate.onAnswered() }
    LaunchedEffect(requested) {
        if (requested) launcher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
    }
}
