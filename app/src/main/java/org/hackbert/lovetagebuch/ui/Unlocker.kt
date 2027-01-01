package org.hackbert.lovetagebuch.ui

import android.app.KeyguardManager
import android.content.Context
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.hackbert.lovetagebuch.R

/** Fragt, ob wirklich die Besitzerin oder der Besitzer das Handy hält. */
interface Unlocker {
    /** Ohne PIN, Muster oder Passwort am Handy gibt es nichts, womit sich jemand ausweisen könnte. */
    fun isAvailable(context: Context): Boolean
    fun ask(activity: FragmentActivity, onResult: (Boolean) -> Unit)
}

/** Fingerabdruck oder Gesicht, sonst die PIN des Handys. Die App selbst kennt kein Passwort. */
class DeviceUnlocker : Unlocker {

    override fun isAvailable(context: Context) =
        context.getSystemService(KeyguardManager::class.java).isDeviceSecure

    override fun ask(activity: FragmentActivity, onResult: (Boolean) -> Unit) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onResult(true)
            override fun onAuthenticationError(code: Int, message: CharSequence) = onResult(false)
        }
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(activity.getString(R.string.lock_prompt))
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .setConfirmationRequired(false)
                .build()
        )
    }
}
