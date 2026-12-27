package org.fossify.gallery.vault

import android.app.Activity
import org.fossify.gallery.dialogs.BusyOverlay

/** Asks the user about each conflict, skipping the file if [this] activity can no longer ask. */
internal fun Activity.vaultConflictResolver(waits: VaultConflictWaits, busy: BusyOverlay?): VaultConflictResolver {
    return VaultConflictResolver { existing ->
        waits.await { answer ->
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    answer.complete(VaultConflictResolution.SKIP)
                    return@runOnUiThread
                }

                busy?.pause()
                VaultDialogs.showConflictDialog(this, existing) { chosen ->
                    busy?.show()
                    answer.complete(chosen)
                }
            }
        }
    }
}
