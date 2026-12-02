package com.litewebapps.app.util

import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.util.concurrent.ConcurrentHashMap

/**
 * Handles per-app fingerprint / biometric / device credential lock and short-lived handoff tokens.
 */
object BiometricHelper {
    private val recentUnlocks = ConcurrentHashMap<String, Long>()
    private const val HANDOFF_WINDOW_MS = 10_000L

    fun markUnlocked(appId: String) {
        recentUnlocks[appId] = System.currentTimeMillis()
    }

    fun consumeRecentUnlock(appId: String): Boolean {
        val ts = recentUnlocks.remove(appId) ?: return false
        return (System.currentTimeMillis() - ts) <= HANDOFF_WINDOW_MS
    }

    fun authenticate(
        activity: FragmentActivity,
        appName: String,
        onSuccess: () -> Unit,
        onCancel: () -> Unit = {}
    ) {
        val authenticators = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        val manager = BiometricManager.from(activity)
        val status = manager.canAuthenticate(authenticators)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                Toast.makeText(
                    activity,
                    "No screen lock or fingerprint set up on this device",
                    Toast.LENGTH_SHORT
                ).show()
            }
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onCancel()
                }
            }
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock $appName")
            .setSubtitle("Verify your fingerprint or device lock to open this enclosed app")
            .setAllowedAuthenticators(authenticators)
            .build()

        prompt.authenticate(promptInfo)
    }
}
