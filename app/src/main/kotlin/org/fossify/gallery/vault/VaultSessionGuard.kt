package org.fossify.gallery.vault

import android.app.Activity
import android.app.Dialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.view.WindowManager

/**
 * Coordinates the underlying `VaultActivity` stop caused when `VaultViewerActivity` toggles window
 * translucency during a drag-to-dismiss gesture.
 *
 * A stop is suppressed only while the viewer that initiated the translucency cycle is still
 * resumed and a stop from restoring opacity is pending. Any genuine departure (viewer pause,
 * finish, destroy, or vault lock/screen-off) clears the suppression so a later stop still locks.
 */
internal class VaultDragSuppression {
    private var activeOwner: Any? = null
    private var isResumed = false
    private var isWindowTranslucent = false
    private var pendingStopCount = 0

    @Synchronized
    fun onViewerResumed(owner: Any) {
        if (activeOwner !== owner) {
            activeOwner = owner
            isWindowTranslucent = false
            pendingStopCount = 0
        }
        isResumed = true
    }

    @Synchronized
    fun onViewerPaused(owner: Any) {
        if (activeOwner === owner) {
            clear()
        }
    }

    @Synchronized
    fun onViewerDestroyed(owner: Any) {
        if (activeOwner === owner) {
            clear()
        }
    }

    @Synchronized
    fun onTranslucencyChanged(owner: Any, translucent: Boolean) {
        if (activeOwner !== owner || !isResumed) {
            return
        }
        if (translucent) {
            isWindowTranslucent = true
        } else if (isWindowTranslucent) {
            isWindowTranslucent = false
            pendingStopCount++
        }
    }

    @Synchronized
    fun consumeSuppressStop(): Boolean {
        if (activeOwner != null && isResumed && pendingStopCount > 0) {
            pendingStopCount--
            return true
        }
        return false
    }

    @Synchronized
    fun clear() {
        activeOwner = null
        isResumed = false
        isWindowTranslucent = false
        pendingStopCount = 0
    }
}

/**
 * Keeps vault screens out of screenshots/recents and locks the session whenever the user leaves the vault
 * or turns the screen off. Folder pickers, biometric prompts, and moving between vault screens can call
 * [suppressNextLock] so they do not close the session.
 */
internal class VaultSessionGuard(
    private val activity: Activity,
    private val lockOnFinish: Boolean = true,
    private val shouldSuppressStop: (() -> Boolean)? = null,
    private val onLocked: () -> Unit
) {
    private var suppressLock = false
    private var receiverRegistered = false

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
        if (!receiverRegistered) {
            activity.registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
            receiverRegistered = true
        }
    }

    fun onStop() {
        val wasSuppressed = suppressLock
        suppressLock = false
        if (activity.isChangingConfigurations) {
            return
        }
        val mustLockOnFinish = lockOnFinish && activity.isFinishing
        val isSuppressed = wasSuppressed || (!mustLockOnFinish && shouldSuppressStop?.invoke() == true)
        if (mustLockOnFinish || !isSuppressed) {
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

    fun clearSuppressLock() {
        suppressLock = false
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
