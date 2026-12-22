package org.fossify.gallery.vault

import android.app.Activity
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.view.WindowManager

/**
 * Keeps vault screens out of screenshots/recents and locks the session whenever the user leaves the vault
 * or turns the screen off. Folder pickers, biometric prompts, and moving between vault screens can call
 * [suppressNextLock] so they do not close the session.
 */
internal class VaultSessionGuard(
    private val activity: Activity,
    private val lockOnFinish: Boolean = true,
    private val onLocked: () -> Unit
) {
    private var suppressLock = false
    private var receiverRegistered = false
    private val handler = Handler(Looper.getMainLooper())
    private val awayLock = Runnable { lockNow() }

    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                lockNow()
            }
        }
    }

    fun attach() {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun onStart() {
        suppressLock = false
        handler.removeCallbacks(awayLock)
        if (!receiverRegistered) {
            activity.registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            receiverRegistered = true
        }
    }

    fun onStop() {
        val wasSuppressed = suppressLock
        suppressLock = false
        if (!activity.isChangingConfigurations && ((lockOnFinish && activity.isFinishing) || !wasSuppressed)) {
            lockNow()
        }
    }

    fun onDestroy() {
        if (receiverRegistered) {
            try {
                activity.unregisterReceiver(screenOffReceiver)
            } catch (ignored: IllegalArgumentException) {
                // already unregistered
            }
            receiverRegistered = false
        }
    }

    fun suppressNextLock() {
        suppressLock = true
    }

    /** Like [suppressNextLock], for a trip to another app: the vault still locks if the user stays away too long. */
    fun suppressNextLockFor(maxAwayMillis: Long) {
        suppressNextLock()
        handler.removeCallbacks(awayLock)
        handler.postDelayed(awayLock, maxAwayMillis)
    }

    fun clearSuppressLock() {
        suppressLock = false
        handler.removeCallbacks(awayLock)
    }

    fun secureDialog(dialog: Dialog): Dialog {
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        return dialog
    }

    private fun lockNow() {
        Vault.getInstance(activity).lock(activity)
        onLocked()
    }
}
