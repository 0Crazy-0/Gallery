package org.fossify.gallery.vault

import android.content.ContentResolver
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import java.io.File

// OWASP's recommendation for PBKDF2-HMAC-SHA256
private const val PIN_ITERATIONS = 600_000
private const val VAULT_DIRECTORY = "vault"

private class AndroidVaultClock(private val resolver: ContentResolver) : VaultClock {
    override fun elapsedMillis() = SystemClock.elapsedRealtime()

    override fun bootCount() = Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, 0)
}

/** Entry point to the vault. There is a single instance, so that there is a single session. */
internal class Vault private constructor(context: Context) {
    private val environment = VaultEnvironment(
        // left out of Auto Backup, and apart from filesDir, which emptying the recycle bin wipes
        directory = File(context.noBackupFilesDir, VAULT_DIRECTORY),
        clock = AndroidVaultClock(context.contentResolver),
        hardware = AndroidVaultHardwareKeys(),
        pinIterations = PIN_ITERATIONS
    )

    val session = environment.session
    val unlocker = VaultUnlocker(environment)
    val enrollment = VaultEnrollment(environment)

    val exists: Boolean get() = environment.store.exists()

    companion object {
        @Volatile
        private var instance: Vault? = null

        fun getInstance(context: Context): Vault {
            return instance ?: synchronized(this) {
                instance ?: Vault(context.applicationContext).also { instance = it }
            }
        }
    }
}
