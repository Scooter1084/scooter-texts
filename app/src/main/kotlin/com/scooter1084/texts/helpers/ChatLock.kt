package com.scooter1084.texts.helpers

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Opens locked chats with the phone's own fingerprint, face or screen-lock check. Nothing is stored by the app. */
object ChatLock {
    private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
    private const val GRACE_MILLIS = 60_000L
    private val lastUnlocked = HashMap<Long, Long>()

    /** False when the phone has no fingerprint and no screen lock to check against. */
    fun canLock(context: Context): Boolean = try {
        BiometricManager.from(context).canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS
    } catch (_: Exception) {
        false
    }

    /** A chat that was open moments ago does not ask again straight away. */
    fun wasJustUnlocked(threadId: Long): Boolean {
        val at = lastUnlocked[threadId] ?: return false
        return System.currentTimeMillis() - at < GRACE_MILLIS
    }

    fun markUnlocked(threadId: Long) {
        lastUnlocked[threadId] = System.currentTimeMillis()
    }

    fun ask(activity: FragmentActivity, title: String, onResult: (unlocked: Boolean) -> Unit) {
        if (!canLock(activity)) {
            // the phone's screen lock was removed, so there is nothing left to check against
            onResult(true)
            return
        }

        try {
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onResult(false)
            }
            val info = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(ALLOWED)
                .build()
            BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(info)
        } catch (_: Exception) {
            onResult(false)
        }
    }
}
