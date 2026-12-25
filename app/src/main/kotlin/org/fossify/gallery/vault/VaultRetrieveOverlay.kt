package org.fossify.gallery.vault

import android.app.Activity
import org.fossify.gallery.R
import org.fossify.gallery.dialogs.BusyOverlay
import org.fossify.gallery.dialogs.isBulkOperation

/** The overlay for taking files out of the vault, or null if that is quick enough to go without one. */
internal fun Activity.retrieveOverlay(includesAlbums: Boolean, looseItems: List<VaultItem>): BusyOverlay? {
    return if (includesAlbums || isBulkOperation(looseItems.map { it.size })) {
        BusyOverlay(this, R.string.vault_retrieving)
    } else {
        null
    }
}
