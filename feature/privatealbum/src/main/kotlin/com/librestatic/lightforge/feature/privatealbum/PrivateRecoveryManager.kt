package com.librestatic.lightforge.feature.privatealbum

import android.app.Activity
import android.os.Build
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.librestatic.lightforge.core.security.PrivateRecoveryCode

/**
 * Keeps the recovery code in the password manager the person uses, which is the Google account on most
 * phones. The system shows its own screen, and the app never sees the account or anything else in it.
 */
internal object PrivateRecoveryManager {
    enum class Saved { Done, Cancelled }
    sealed interface Found {
        data class Code(val code: PrivateRecoveryCode) : Found
        /** Something was chosen, but it is not a recovery code. */
        data object Unreadable : Found
        data object Nothing : Found
        data object Cancelled : Found
    }

    /** Two phones on one account must never replace each other’s code, so the name carries both. */
    fun entryName(recoveryId: String) = "Lightforge · ${Build.MODEL} · $recoveryId"

    suspend fun save(activity: Activity, code: PrivateRecoveryCode, recoveryId: String): Saved = try {
        CredentialManager.create(activity).createCredential(activity, CreatePasswordRequest(entryName(recoveryId), code.text))
        Saved.Done
    } catch (_: CreateCredentialCancellationException) { Saved.Cancelled }

    suspend fun find(activity: Activity, recoveryId: String): Found = try {
        // An entry the person renamed is still offered when the exact name finds nothing.
        try { get(activity, setOf(entryName(recoveryId))) } catch (_: NoCredentialException) { get(activity, emptySet()) }
    } catch (_: NoCredentialException) { Found.Nothing }
    catch (_: GetCredentialCancellationException) { Found.Cancelled }

    private suspend fun get(activity: Activity, names: Set<String>): Found {
        val request = GetCredentialRequest(listOf(GetPasswordOption(allowedUserIds = names)))
        val credential = CredentialManager.create(activity).getCredential(activity, request).credential
        return (credential as? PasswordCredential)?.let { PrivateRecoveryCode.parse(it.password) }?.let(Found::Code) ?: Found.Unreadable
    }
}
