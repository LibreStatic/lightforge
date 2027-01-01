package com.librestatic.lightforge

import android.content.Context
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import com.librestatic.lightforge.feature.privatealbum.BiometricGate

/**
 * "Confirm it's you" before something is deleted, for the photos of the device and the ones on servers alike.
 * Exactly one of [block] and [onRefused] runs.
 */
internal fun Context.runBehindDestructiveLock(locked: Boolean, onRefused: () -> Unit = {}, block: () -> Unit) {
    if (!locked) return block()
    val activity = this as? FragmentActivity ?: return onRefused()
    if (!BiometricGate.canAuthenticate(this)) {
        // No biometrics or device credential left to ask for: say so instead of failing silently.
        Toast.makeText(this, getString(R.string.destructive_auth_unavailable), Toast.LENGTH_LONG).show()
        return onRefused()
    }
    BiometricGate.authenticate(
        activity = activity,
        title = getString(R.string.destructive_auth_title),
        subtitle = getString(R.string.destructive_auth_body),
        onSuccess = block,
        onError = { onRefused() },
        onFail = {},
    )
}
