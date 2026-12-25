package org.fossify.gallery.vault

import android.app.Activity
import org.fossify.commons.databinding.DialogMessageBinding
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.FAVORITES
import org.fossify.gallery.R
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getFolderNameFromPath
import org.fossify.gallery.helpers.RECYCLE_BIN
import java.io.File

/**
 * The old album lock is gone. Tells which albums had it, offering to move them into the vault, until the user
 * moves or dismisses them. Only then is what was stored for the lock erased. Nothing is moved on its own.
 */
internal fun Activity.showRemovedLockNotice(onMoved: () -> Unit, onDismiss: () -> Unit = {}): Boolean {
    val virtualFolders = setOf(FAVORITES, RECYCLE_BIN)
    val locked = config.getLegacyLockedFolders().filter { it in virtualFolders || File(it).isDirectory }
    if (locked.isEmpty()) {
        config.removeLegacyFolderLocks()
        return false
    }

    // a folder inside another one of the list goes along with it
    val folders = locked.filterNot { it in virtualFolders }
    val movable = folders.filter { folder -> folders.none { folder.startsWith("$it/") } }
    val names = locked.joinToString("\n") {
        if (it in virtualFolders) getFolderNameFromPath(it) else humanizePath(it)
    }

    var message = getString(R.string.vault_lock_removed_message, names)
    val builder = getAlertDialogBuilder()
        .setOnDismissListener { onDismiss() }
    if (movable.isEmpty()) {
        builder.setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
            config.removeLegacyFolderLocks()
        }
    } else {
        message += "\n\n" + getString(R.string.vault_lock_removed_offer)
        builder
            .setPositiveButton(R.string.move_to_vault) { _, _ ->
                VaultTransferHelper.moveFoldersToVault(this, movable, clearLegacyLocks = true) {
                    config.removeLegacyFolderLocks()
                    onMoved()
                }
            }
            .setNegativeButton(R.string.vault_not_now) { _, _ ->
                config.removeLegacyFolderLocks()
            }
    }

    val view = DialogMessageBinding.inflate(layoutInflater)
    view.message.text = message
    setupDialogStuff(view.root, builder, titleId = R.string.vault_lock_removed_title, cancelOnTouchOutside = false)
    return true
}
