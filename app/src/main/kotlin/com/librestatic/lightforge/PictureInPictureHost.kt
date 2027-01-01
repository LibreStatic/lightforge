package com.librestatic.lightforge

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.content.ContextCompat
import com.librestatic.lightforge.feature.viewer.pip.PipActionIcon
import com.librestatic.lightforge.feature.viewer.pip.PipCommand
import com.librestatic.lightforge.feature.viewer.pip.PipSpec
import com.librestatic.lightforge.feature.viewer.pip.ViewerPipController
import com.librestatic.lightforge.feature.viewer.pip.pipActions
import com.librestatic.lightforge.feature.viewer.pip.shouldAutoEnterPip
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Activity side of the viewer's picture-in-picture: turns the viewer's [PipSpec] into window
 * params, handles the window's remote actions and reports the mode back through [controller].
 * Auto-enter is only ever armed while a video plays in the viewer and the setting is on.
 */
internal class PictureInPictureHost(
    private val activity: ComponentActivity,
    val controller: ViewerPipController,
    autoEnabledSetting: Flow<Boolean>,
) : DefaultLifecycleObserver {
    private val autoEnabledSetting = autoEnabledSetting
    private var autoEnabled = false
    val supported = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private var receiverRegistered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!activity.isInPictureInPictureMode || intent.action != ACTION_COMMAND) return
            val command = PipCommand.entries.getOrNull(intent.getIntExtra(EXTRA_COMMAND, -1)) ?: return
            controller.execute(command)
            // The play/pause glyph follows the engine state, which settles a moment after the command.
            activity.window.decorView.postDelayed({ applyParams(controller.spec.value) }, REFRESH_DELAY_MILLIS)
        }
    }

    init {
        activity.lifecycle.addObserver(this)
        controller.enterRequest = { enterNow() }
    }

    override fun onCreate(owner: LifecycleOwner) {
        if (!supported) return
        ContextCompat.registerReceiver(
            activity, receiver, IntentFilter(ACTION_COMMAND), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.CREATED) {
                combine(controller.spec, autoEnabledSetting) { spec, auto -> autoEnabled = auto; spec }
                    .collect { applyParams(it) }
            }
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        controller.enterRequest = null
        if (receiverRegistered) activity.unregisterReceiver(receiver)
        receiverRegistered = false
    }

    /** Android 11 has no auto-enter flag, so leaving the app while playing enters picture-in-picture here. */
    fun onUserLeaveHint() {
        if (!supported || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return
        if (shouldAutoEnterPip(controller.spec.value, autoEnabled)) enterNow()
    }

    fun onPictureInPictureModeChanged(inPip: Boolean) {
        controller.setInPip(inPip)
    }

    private fun enterNow() {
        val spec = controller.spec.value ?: return
        if (!supported || !spec.canEnter || activity.isInPictureInPictureMode) return
        runCatching { activity.enterPictureInPictureMode(buildParams(spec, autoEnter = false)) }
    }

    private fun applyParams(spec: PipSpec?) {
        if (!supported || activity.isFinishing || activity.isDestroyed) return
        runCatching {
            if (spec == null) {
                // No enterable video: make sure nothing can pull the activity into picture-in-picture.
                activity.setPictureInPictureParams(PictureInPictureParams.Builder().apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(false)
                }.build())
            } else {
                activity.setPictureInPictureParams(
                    buildParams(spec, autoEnter = shouldAutoEnterPip(spec, autoEnabled)),
                )
            }
        }
    }

    private fun buildParams(spec: PipSpec, autoEnter: Boolean): PictureInPictureParams =
        PictureInPictureParams.Builder().apply {
            // Truncating a tall video below 1 / 2.39 makes Android reject all window parameters.
            val ratio = Rational((spec.aspectRatio * RATIO_SCALE).toInt(), RATIO_SCALE)
            setAspectRatio(ratio.coerceIn(Rational(100, 239), Rational(239, 100)))
            spec.sourceRect?.takeIf { !it.isEmpty }?.let {
                setSourceRectHint(android.graphics.Rect(it.left, it.top, it.right, it.bottom))
            }
            setActions(pipActions(spec.isPlaying).map { remoteAction(it.command, it.icon) })
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setAutoEnterEnabled(autoEnter)
                setSeamlessResizeEnabled(false)
            }
        }.build()

    private fun remoteAction(command: PipCommand, icon: PipActionIcon): RemoteAction {
        val (iconRes, titleRes) = when (icon) {
            PipActionIcon.Replay10 -> R.drawable.ic_pip_replay_10 to R.string.pip_action_rewind
            PipActionIcon.Play -> R.drawable.ic_pip_play to R.string.pip_action_play
            PipActionIcon.Pause -> R.drawable.ic_pip_pause to R.string.pip_action_pause
            PipActionIcon.Forward10 -> R.drawable.ic_pip_forward_10 to R.string.pip_action_forward
        }
        val title = activity.getString(titleRes)
        val intent = Intent(ACTION_COMMAND).setPackage(activity.packageName).putExtra(EXTRA_COMMAND, command.ordinal)
        val pending = PendingIntent.getBroadcast(
            activity, command.ordinal, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteAction(Icon.createWithResource(activity, iconRes), title, title, pending)
    }

    private companion object {
        const val ACTION_COMMAND = "com.librestatic.lightforge.action.PIP_COMMAND"
        const val EXTRA_COMMAND = "command"
        const val RATIO_SCALE = 10_000
        const val REFRESH_DELAY_MILLIS = 150L
    }
}
