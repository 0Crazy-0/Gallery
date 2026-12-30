package org.fossify.gallery.vault

import android.content.ContentResolver
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import com.bumptech.glide.Glide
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
    // left out of Auto Backup, and apart from filesDir, which emptying the recycle bin wipes
    private val directory = File(context.noBackupFilesDir, VAULT_DIRECTORY)
    private val platform = AndroidVaultPlatform(context)
    private val environment = VaultEnvironment(
        directory = directory,
        clock = AndroidVaultClock(context.contentResolver),
        hardware = AndroidVaultHardwareKeys(),
        pinIterations = PIN_ITERATIONS
    )

    val session = environment.session
    val unlocker = VaultUnlocker(environment)
    val enrollment = VaultEnrollment(environment)
    val planner = VaultImportPlanner(platform)
    val deposit = VaultDeposit(directory, platform)
    val engine = VaultEngine(
        directory = directory,
        session = environment.session,
        index = VaultDatabase.create(context, directory).vaultIndex(),
        platform = platform,
        deposit = deposit
    )

    val exists: Boolean get() = environment.store.exists()
    val hasReadableKeys: Boolean get() = environment.store.loadOrNull() != null
    val hasPin: Boolean get() = environment.store.loadOrNull()?.pin != null
    val hasBiometric: Boolean get() = environment.store.loadOrNull()?.biometric != null
    val canDepositWhileLocked: Boolean get() = deposit.hasPublicKey()

    /** Set when sharing took the user out of the vault, so that coming back asks to unlock it again. */
    var lockedBySharing = false

    val dragSuppression = VaultDragSuppression()

    fun <T> withBlobs(block: (VaultBlobs) -> T): T? {
        return session.withMasterKey { masterKey -> block(VaultBlobs(directory, masterKey)) }
    }

    fun lock(context: Context) {
        dragSuppression.clear()
        session.lock()
        val appContext = context.applicationContext
        if (Looper.myLooper() == Looper.getMainLooper()) {
            Glide.get(appContext).clearMemory()
        } else {
            Handler(Looper.getMainLooper()).post { Glide.get(appContext).clearMemory() }
        }
    }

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
