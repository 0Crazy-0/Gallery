package org.fossify.gallery.dialogs

import android.os.Parcelable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.StoragePickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getDirectChildrenCount
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getOTGItems
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.handleHiddenFolderPasswordProtection
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.FileDirItem
import org.fossify.commons.views.Breadcrumbs
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogMultiFolderPickerBinding
import org.fossify.gallery.databinding.ItemMultiFolderPickerBinding
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.Space
import java.io.File

/** Folder browser dialog allowing the user to check and add multiple directories at once. */
class MultiFolderPickerDialog(
    private val activity: BaseSimpleActivity,
    initialPath: String = activity.internalStoragePath,
    existingFolders: Collection<String> = emptyList(),
    existingExcludedFolders: Collection<String> = emptyList(),
    private var showHidden: Boolean = false,
    private val canAddShowHiddenButton: Boolean = true,
    titleResId: Int = R.string.select_folders,
    private val callback: (pickedPaths: List<String>) -> Unit
) : Breadcrumbs.BreadcrumbsListener {

    companion object {
        private const val EXISTING_ITEM_ALPHA = 0.5f
        private const val DISABLED_BUTTON_ALPHA = 0.5f
    }

    private val binding = DialogMultiFolderPickerBinding.inflate(activity.layoutInflater)
    private val existingSpace = Space(
        id = "",
        name = "",
        folders = existingFolders.map { it.normalizeSpacePath() }.filter { it.isNotEmpty() }.toCollection(ArrayList()),
        excludedFolders = existingExcludedFolders
            .map { it.normalizeSpacePath() }
            .filter { it.isNotEmpty() }
            .ifEmpty { null }
            ?.let(::ArrayList)
    )
    private val selectedPaths = LinkedHashMap<String, String>()
    private val scrollStates = HashMap<String, Parcelable>()

    private var currPath = if (activity.getDoesFilePathExist(initialPath)) {
        initialPath.normalizeSpacePath()
    } else {
        activity.internalStoragePath.normalizeSpacePath()
    }
    private var prevPath = ""
    private var dialog: AlertDialog? = null
    private var adapter: FolderPickerAdapter? = null

    init {
        setupViews()
        tryUpdateItems()

        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.ok, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupDialogStuff(
                    view = binding.root,
                    dialog = this,
                    titleId = titleResId
                ) { alertDialog ->
                    dialog = alertDialog
                    updatePositiveButton()
                    setupBackHandler(alertDialog)
                    alertDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        if (selectedPaths.isNotEmpty()) {
                            callback(selectedPaths.values.toList())
                            alertDialog.dismiss()
                        }
                    }
                }
            }
    }

    override fun breadcrumbClicked(id: Int) {
        if (id == 0) {
            StoragePickerDialog(activity, currPath, showRoot = false, pickSingleOption = true) {
                val targetPath = it.normalizeSpacePath()
                if (currPath.normalizeSpacePath() != targetPath) {
                    currPath = targetPath
                    tryUpdateItems()
                }
            }
        } else {
            val item = binding.multiFolderPickerBreadcrumbs.getItem(id)
            val targetPath = item.path.normalizeSpacePath()
            if (currPath.normalizeSpacePath() != targetPath) {
                currPath = targetPath
                tryUpdateItems()
            }
        }
    }

    private fun setupViews() {
        val textColor = activity.getProperTextColor()
        val primaryColor = activity.getProperPrimaryColor()

        binding.multiFolderPickerBreadcrumbs.apply {
            isShownInDialog = true
            listener = this@MultiFolderPickerDialog
            updateColor(textColor)
            updateFontSize(activity.getTextSize(), false)
        }

        binding.multiFolderPickerPlaceholder.setTextColor(textColor)
        binding.multiFolderPickerFastscroller.updateColors(primaryColor)

        binding.multiFolderPickerFabShowHidden.apply {
            beVisibleIf(!showHidden && canAddShowHiddenButton)
            setImageDrawable(
                activity.resources.getColoredDrawableWithColor(
                    org.fossify.commons.R.drawable.ic_unhide_vector,
                    primaryColor.getContrastColor()
                )
            )
            setOnClickListener {
                activity.handleHiddenFolderPasswordProtection {
                    beGone()
                    showHidden = true
                    tryUpdateItems()
                }
            }
        }
    }

    private fun setupBackHandler(alertDialog: AlertDialog) {
        alertDialog.onBackPressedDispatcher.addCallback(alertDialog) {
            val breadcrumbs = binding.multiFolderPickerBreadcrumbs
            if (breadcrumbs.getItemCount() > 1) {
                breadcrumbs.removeBreadcrumb()
                currPath = breadcrumbs.getLastItem().path.normalizeSpacePath()
                tryUpdateItems()
            } else {
                isEnabled = false
                alertDialog.onBackPressedDispatcher.onBackPressed()
            }
        }
    }

    private fun tryUpdateItems() {
        val requestedPath = currPath
        binding.multiFolderPickerBreadcrumbs.setBreadcrumb(requestedPath)
        binding.multiFolderPickerPlaceholder.apply {
            text = activity.getString(org.fossify.commons.R.string.loading)
            beVisible()
        }

        ensureBackgroundThread {
            loadDirectoryItems(requestedPath) { items ->
                activity.runOnUiThread {
                    if (activity.isDestroyed || activity.isFinishing || currPath != requestedPath) {
                        return@runOnUiThread
                    }
                    updateItems(items)
                }
            }
        }
    }

    private fun loadDirectoryItems(path: String, onLoaded: (ArrayList<FileDirItem>) -> Unit) {
        if (activity.isPathOnOTG(path)) {
            activity.getOTGItems(path, showHidden, false) { items ->
                val dirs = items.filter { it.isDirectory }.sorted().toCollection(ArrayList())
                onLoaded(dirs)
            }
            return
        }

        val dirs = File(path).listFiles().orEmpty()
            .filter { file -> file.isDirectory && (showHidden || !file.name.startsWith(".")) }
            .mapTo(ArrayList()) { file ->
                val fullPath = file.absolutePath
                FileDirItem(
                    path = fullPath,
                    name = fullPath.getFilenameFromPath(),
                    isDirectory = true,
                    children = file.getDirectChildrenCount(activity, showHidden),
                    size = 0L,
                    modified = file.lastModified()
                )
            }
        dirs.sort()
        onLoaded(dirs)
    }

    private fun updateItems(items: ArrayList<FileDirItem>) {
        val layoutManager = binding.multiFolderPickerList.layoutManager as LinearLayoutManager
        if (prevPath.isNotEmpty()) {
            layoutManager.onSaveInstanceState()?.let { state ->
                scrollStates[prevPath.normalizeSpacePath()] = state
            }
        }

        binding.multiFolderPickerPlaceholder.apply {
            text = activity.getString(R.string.space_no_subfolders)
            beVisibleIf(items.isEmpty())
        }

        val currentAdapter = adapter
        if (currentAdapter == null) {
            adapter = FolderPickerAdapter(items)
            binding.multiFolderPickerList.adapter = adapter
        } else {
            currentAdapter.submitList(items)
        }

        val restoredState = scrollStates[currPath.normalizeSpacePath()]
        if (restoredState != null) {
            layoutManager.onRestoreInstanceState(restoredState)
        } else {
            layoutManager.scrollToPosition(0)
        }
        prevPath = currPath
    }

    private fun hasExcludedDescendants(path: String): Boolean {
        val excluded = existingSpace.excludedFolders ?: return false
        return excluded.any { it.isPathInSpace(listOf(path)) }
    }

    private fun isAlreadyInSpace(path: String): Boolean {
        return path.isPathInSpace(existingSpace) && !hasExcludedDescendants(path)
    }

    private fun isPartiallyInSpace(path: String): Boolean {
        return path.isPathInSpace(existingSpace) && hasExcludedDescendants(path)
    }

    private fun isCoveredBySelectedParent(path: String, key: String): Boolean {
        return !selectedPaths.containsKey(key) && path.isPathInSpace(selectedPaths.values)
    }

    private fun toggleSelection(folderPath: String): Boolean {
        val normalized = folderPath.normalizeSpacePath()
        val key = normalized.lowercase()
        val isLocked = normalized.isEmpty() ||
            isAlreadyInSpace(normalized) ||
            isCoveredBySelectedParent(normalized, key)
        if (isLocked) {
            return false
        }

        val isNowSelected = if (selectedPaths.containsKey(key)) {
            selectedPaths.remove(key)
            false
        } else {
            selectedPaths.entries.removeAll { (_, selectedPath) ->
                selectedPath.isPathInSpace(listOf(normalized))
            }
            selectedPaths[key] = normalized
            true
        }
        updatePositiveButton()
        return isNowSelected
    }

    private fun updatePositiveButton() {
        val positiveButton = dialog?.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val okLabel = activity.getString(org.fossify.commons.R.string.ok)
        val count = selectedPaths.size
        positiveButton.text = if (count > 0) "$okLabel ($count)" else okLabel
        positiveButton.isEnabled = count > 0
        positiveButton.alpha = if (count > 0) 1f else DISABLED_BUTTON_ALPHA
    }

    private inner class FolderPickerAdapter(
        private var items: List<FileDirItem>
    ) : RecyclerView.Adapter<FolderPickerAdapter.FolderViewHolder>() {

        private val textColor = activity.getProperTextColor()
        private val primaryColor = activity.getProperPrimaryColor()
        private val backgroundColor = activity.getProperBackgroundColor()
        private val fontSize = activity.getTextSize()
        private val folderDrawable = activity.resources.getColoredDrawableWithColor(
            org.fossify.commons.R.drawable.ic_folder_vector,
            primaryColor
        )

        fun submitList(newItems: List<FileDirItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
            val itemBinding = ItemMultiFolderPickerBinding.inflate(
                LayoutInflater.from(parent.context),
                parent,
                false
            )
            return FolderViewHolder(itemBinding)
        }

        override fun onBindViewHolder(holder: FolderViewHolder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class FolderViewHolder(private val itemBinding: ItemMultiFolderPickerBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: FileDirItem) {
                val normalized = item.path.normalizeSpacePath()
                val key = normalized.lowercase()
                val alreadyInSpace = isAlreadyInSpace(normalized)
                val partiallyInSpace = isPartiallyInSpace(normalized)
                val coveredBySelectedParent = isCoveredBySelectedParent(normalized, key)
                val isLocked = alreadyInSpace || coveredBySelectedParent
                val isSelected = isLocked || selectedPaths.containsKey(key)

                itemBinding.multiFolderItemIcon.setImageDrawable(folderDrawable)
                itemBinding.multiFolderItemName.apply {
                    text = item.name
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }
                itemBinding.multiFolderItemDetails.apply {
                    text = when {
                        alreadyInSpace -> activity.getString(R.string.space_folder_already_added)
                        coveredBySelectedParent -> {
                            activity.getString(R.string.space_folder_included_in_selection)
                        }
                        partiallyInSpace -> activity.getString(R.string.space_folder_restore_excluded)
                        else -> activity.resources.getQuantityString(
                            org.fossify.commons.R.plurals.items,
                            item.children,
                            item.children
                        )
                    }
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }

                itemBinding.multiFolderItemCheckbox.apply {
                    setColors(textColor, primaryColor, backgroundColor)
                    isChecked = isSelected
                    isEnabled = !isLocked
                    alpha = if (isLocked) EXISTING_ITEM_ALPHA else 1f
                }

                itemBinding.multiFolderCheckboxHolder.setOnClickListener {
                    if (!isLocked) {
                        itemBinding.multiFolderItemCheckbox.isChecked = toggleSelection(normalized)
                    }
                }

                itemBinding.multiFolderItemHolder.setOnClickListener {
                    currPath = item.path.normalizeSpacePath()
                    tryUpdateItems()
                }

                itemBinding.multiFolderItemHolder.setOnLongClickListener {
                    if (!isLocked) {
                        itemBinding.multiFolderItemCheckbox.isChecked = toggleSelection(normalized)
                    }
                    true
                }
            }
        }
    }
}
