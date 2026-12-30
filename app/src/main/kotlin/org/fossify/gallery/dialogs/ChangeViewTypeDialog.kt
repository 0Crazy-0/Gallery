package org.fossify.gallery.dialogs

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.gallery.databinding.DialogChangeViewTypeBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.RECYCLE_BIN
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.SPACE_FILES
import java.io.File

class ChangeViewTypeDialog(
    val activity: BaseSimpleActivity,
    val fromFoldersView: Boolean,
    val path: String = "",
    val spaceId: String = activity.config.getActiveSpace()?.id.orEmpty(),
    val allowIncludeSubfolders: Boolean = true,
    val customGroupDirectSubfolders: Boolean? = null,
    val onCustomGroupDirectSubfolders: (Boolean) -> Unit = {},
    val customHasSubdirectories: Boolean? = null,
    val customShowGroupDirectSubfolders: Boolean? = null,
    val callback: () -> Unit
) {
    private val binding = DialogChangeViewTypeBinding.inflate(activity.layoutInflater)
    private var config = activity.config
    private var pathToUse = path.ifEmpty { SHOW_ALL }
    private val isValidFolderPath = path.isNotEmpty() && path != SHOW_ALL && path != FAVORITES && path != RECYCLE_BIN && path != SPACE_FILES
    private val isGroupDirectSubfoldersEnabled = customGroupDirectSubfolders ?: config.getSpaceGroupDirectSubfolders(spaceId)
    private val canGroupDirectSubfolders = customShowGroupDirectSubfolders
        ?: (fromFoldersView && (path.isEmpty() || customGroupDirectSubfolders != null))
    private val hasSubdirectories = customHasSubdirectories ?: (
        !fromFoldersView && isValidFolderPath && !activity.isPathOnOTG(path) &&
            (File(path).listFiles()?.any { it.isDirectory && !it.name.startsWith(".") } == true)
        )
    private val canIncludeSubfolders = allowIncludeSubfolders && isValidFolderPath && (
        (fromFoldersView && isGroupDirectSubfoldersEnabled) ||
            (!fromFoldersView && (config.getFolderIncludeSubfolders(pathToUse) || (isGroupDirectSubfoldersEnabled && hasSubdirectories)))
        )

    init {
        binding.apply {
            val viewToCheck = if (fromFoldersView) {
                if (config.viewTypeFolders == VIEW_TYPE_GRID) {
                    changeViewTypeDialogRadioGrid.id
                } else {
                    changeViewTypeDialogRadioList.id
                }
            } else {
                val currViewType = config.getFolderViewType(pathToUse)
                if (currViewType == VIEW_TYPE_GRID) {
                    changeViewTypeDialogRadioGrid.id
                } else {
                    changeViewTypeDialogRadioList.id
                }
            }

            changeViewTypeDialogRadio.check(viewToCheck)
            groupDirectSubfoldersDivider.beVisibleIf(canGroupDirectSubfolders || !fromFoldersView || canIncludeSubfolders)
            changeViewTypeDialogGroupDirectSubfolders.apply {
                beVisibleIf(canGroupDirectSubfolders)
                isChecked = canGroupDirectSubfolders && isGroupDirectSubfoldersEnabled
            }

            changeViewTypeDialogUseForThisFolder.apply {
                beVisibleIf(!fromFoldersView)
                isChecked = config.hasCustomViewType(pathToUse)
            }

            changeViewTypeDialogIncludeSubfolders.apply {
                beVisibleIf(canIncludeSubfolders)
                isChecked = canIncludeSubfolders && config.getFolderIncludeSubfolders(pathToUse)
            }
        }

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok) { dialog, which -> dialogConfirmed() }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(binding.root, this)
            }
    }

    private fun dialogConfirmed() {
        val viewType = if (binding.changeViewTypeDialogRadio.checkedRadioButtonId == binding.changeViewTypeDialogRadioGrid.id) {
            VIEW_TYPE_GRID
        } else {
            VIEW_TYPE_LIST
        }

        if (fromFoldersView) {
            config.viewTypeFolders = viewType
            if (canGroupDirectSubfolders) {
                val isChecked = binding.changeViewTypeDialogGroupDirectSubfolders.isChecked
                if (customGroupDirectSubfolders != null) {
                    onCustomGroupDirectSubfolders(isChecked)
                } else {
                    config.saveSpaceGroupDirectSubfolders(spaceId, isChecked)
                }
            }
        } else {
            if (binding.changeViewTypeDialogUseForThisFolder.isChecked) {
                config.saveFolderViewType(pathToUse, viewType)
            } else {
                config.removeFolderViewType(pathToUse)
                config.viewTypeFiles = viewType
            }
        }

        if (canIncludeSubfolders) {
            config.saveFolderIncludeSubfolders(pathToUse, binding.changeViewTypeDialogIncludeSubfolders.isChecked)
        }


        callback()
    }
}
