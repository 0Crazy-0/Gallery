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
import org.fossify.gallery.helpers.Config
import org.fossify.gallery.helpers.RECYCLE_BIN
import java.io.File

// listed by the notice, but there is no folder to move for them
private val VIRTUAL_FOLDERS = setOf(FAVORITES, RECYCLE_BIN)

/**
 * Forgets the old lock of the albums that are in the vault now. The rest, whether they failed to move or could not be
 * reached, are kept to be told about again. Once none are left, everything stored for the lock is erased.
 */
internal fun Config.removeMovedFolderLocks(summary: VaultMoveSummary) {
    val (moved, others) = getLegacyLockedFolders().partition(summary::hasMoved)
    if (others.all { it in VIRTUAL_FOLDERS }) {
        removeLegacyFolderLocks()
    } else {
        removeLegacyFolderLocks(moved)
    }
}

/**
 * The old album lock is gone. Tells which albums had it, offering to move them into the vault, until the user
 * moves or dismisses them. Only then is what was stored for the lock erased. Nothing is moved on its own.
 */
internal fun Activity.showRemovedLockNotice(
    onMoved: () -> Unit,
    onDismiss: () -> Unit = {},
    onMoveFinished: () -> Unit = onDismiss,
    onMoveHandedOff: () -> Unit = onDismiss
): Boolean {
    val locked = config.getLegacyLockedFolders()
    if (locked.isEmpty()) {
        config.removeLegacyFolderLocks()
        return false
    }

    // a folder inside another one of the list goes along with it; unavailable paths stay in the notice,
    // but cannot be offered for moving until they are reachable
    val (folders, unavailable) = locked.filterNot { it in VIRTUAL_FOLDERS }.partition { File(it).isDirectory }
    val movable = folders.filter { folder -> folders.none { folder.startsWith("$it/") } }
    val names = locked.joinToString("\n") {
        if (it in VIRTUAL_FOLDERS) getFolderNameFromPath(it) else humanizePath(it)
    }

    var message = getString(R.string.vault_lock_removed_message, names)
    if (unavailable.isNotEmpty()) {
        val unavailableNames = unavailable.joinToString("\n") { humanizePath(it) }
        message += "\n\n" + getString(R.string.vault_lock_removed_unavailable, unavailableNames)
    }
    var moveSelected = false
    val builder = getAlertDialogBuilder()
        .setOnDismissListener {
            if (!moveSelected) {
                onDismiss()
            }
        }
    if (movable.isEmpty()) {
        builder.setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
            config.removeLegacyFolderLocks()
        }
    } else {
        val offer = if (unavailable.isEmpty()) {
            R.string.vault_lock_removed_offer
        } else {
            R.string.vault_lock_removed_offer_available
        }
        message += "\n\n" + getString(offer)
        builder
            .setPositiveButton(R.string.move_to_vault) { _, _ ->
                moveSelected = true
                val handedOff = VaultTransferHelper.moveFoldersToVault(
                    activity = this,
                    folderPaths = movable,
                    clearLegacyLocks = true,
                    onFinished = onMoveFinished,
                    onComplete = {
                        config.removeMovedFolderLocks(it)
                        onMoved()
                    }
                )
                if (handedOff) {
                    onMoveHandedOff()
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
