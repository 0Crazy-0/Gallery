package org.fossify.gallery.vault

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.fossify.gallery.R
import javax.crypto.Cipher

/** Strong (Class 3) biometric helper bound to a Keystore [Cipher]. */
internal object VaultBiometrics {

    fun isAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    fun isNoneEnrolled(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
    }

    fun authenticate(
        activity: FragmentActivity,
        cipher: Cipher,
        title: String,
        negativeText: String,
        onBeforeShow: () -> Unit = {},
        onFinished: () -> Unit = {},
        onNegativeButton: (() -> Unit)? = null,
        onSuccess: (Cipher) -> Unit,
        onCancelledOrFailed: (String?) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onFinished()
                val authenticatedCipher = result.cryptoObject?.cipher
                if (authenticatedCipher != null) {
                    onSuccess(authenticatedCipher)
                } else {
                    onCancelledOrFailed(activity.getString(R.string.vault_biometric_failed))
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onFinished()
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON && onNegativeButton != null) {
                    onNegativeButton()
                    return
                }
                val userCancelled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                onCancelledOrFailed(if (userCancelled) null else errString.toString())
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setNegativeButtonText(negativeText)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .build()

        onBeforeShow()
        BiometricPrompt(activity, executor, callback).authenticate(
            promptInfo,
            BiometricPrompt.CryptoObject(cipher)
        )
    }
}
