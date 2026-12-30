package org.fossify.gallery.dialogs

import android.os.Parcelable
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.signature.ObjectKey
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.StoragePickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getDirectChildrenCount
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getOTGItems
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.handleHiddenFolderPasswordProtection
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isMediaFile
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
import org.fossify.gallery.helpers.SpacePathMatcher
import org.fossify.gallery.models.Space
import java.io.File

/** Browser dialog allowing the user to check and add multiple directories or individual media files at once. */
class MultiFolderPickerDialog(
    private val activity: BaseSimpleActivity,
    initialPath: String = activity.internalStoragePath,
    existingFolders: Collection<String> = emptyList(),
    existingExcludedFolders: Collection<String> = emptyList(),
    existingFiles: Collection<String> = emptyList(),
    existingExcludedFiles: Collection<String> = emptyList(),
    private var showHidden: Boolean = false,
    private val canAddShowHiddenButton: Boolean = true,
    private val allowFolderSelection: Boolean = true,
    titleResId: Int = R.string.select_folders,
    private val callback: (pickedFolders: List<String>, pickedFiles: List<String>) -> Unit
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
            ?.let { ArrayList(it) },
        files = existingFiles
            .map { it.normalizeSpacePath() }
            .filter { it.isNotEmpty() }
            .ifEmpty { null }
            ?.let { ArrayList(it) },
        excludedFiles = existingExcludedFiles
            .map { it.normalizeSpacePath() }
            .filter { it.isNotEmpty() }
            .ifEmpty { null }
            ?.let { ArrayList(it) }
    )
    // existingSpace is an immutable snapshot, so reusing one matcher across binds avoids re-resolving paths.
    private val existingSpaceMatcher = SpacePathMatcher(existingSpace)
    private val selectedFolderPaths = LinkedHashMap<String, String>()
    private val selectedFilePaths = LinkedHashMap<String, String>()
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
                        if (selectedFolderPaths.isNotEmpty() || selectedFilePaths.isNotEmpty()) {
                            callback(selectedFolderPaths.values.toList(), selectedFilePaths.values.toList())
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
        val itemComparator = compareBy<FileDirItem> { !it.isDirectory }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

        if (activity.isPathOnOTG(path)) {
            activity.getOTGItems(path, showHidden, false) { items ->
                val filtered = items
                    .filter { it.isDirectory || it.path.isMediaFile() }
                    .sortedWith(itemComparator)
                    .toCollection(ArrayList())
                onLoaded(filtered)
            }
            return
        }

        val items = File(path).listFiles().orEmpty()
            .filter { file ->
                (showHidden || !file.name.startsWith(".")) &&
                    (file.isDirectory || file.absolutePath.isMediaFile())
            }
            .mapTo(ArrayList()) { file ->
                val fullPath = file.absolutePath
                val isDir = file.isDirectory
                FileDirItem(
                    path = fullPath,
                    name = fullPath.getFilenameFromPath(),
                    isDirectory = isDir,
                    children = if (isDir) file.getDirectChildrenCount(activity, showHidden) else 0,
                    size = if (isDir) 0L else file.length(),
                    modified = file.lastModified()
                )
            }
        items.sortWith(itemComparator)
        onLoaded(items)
    }

    private fun updateItems(items: ArrayList<FileDirItem>) {
        val layoutManager = binding.multiFolderPickerList.layoutManager as LinearLayoutManager
        if (prevPath.isNotEmpty()) {
            layoutManager.onSaveInstanceState()?.let { state ->
                scrollStates[prevPath.normalizeSpacePath()] = state
            }
        }

        binding.multiFolderPickerPlaceholder.apply {
            text = activity.getString(org.fossify.commons.R.string.no_items_found)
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
        val hasExcludedFolder = existingSpace.excludedFolders.orEmpty().any { it.isPathInSpace(listOf(path)) }
        val hasExcludedFile = existingSpace.excludedFiles.orEmpty().any { it.isPathInSpace(listOf(path)) }
        return hasExcludedFolder || hasExcludedFile
    }

    private fun isAlreadyInSpace(item: FileDirItem, normalizedPath: String): Boolean {
        return if (item.isDirectory) {
            existingSpaceMatcher.containsFolder(normalizedPath) && !hasExcludedDescendants(normalizedPath)
        } else {
            existingSpaceMatcher.containsMedium(normalizedPath, normalizedPath.getParentPath())
        }
    }

    private fun isPartiallyInSpace(item: FileDirItem, normalizedPath: String): Boolean {
        return item.isDirectory && existingSpaceMatcher.containsFolder(normalizedPath) && hasExcludedDescendants(normalizedPath)
    }

    private fun isCoveredBySelectedParent(item: FileDirItem, normalizedPath: String, key: String): Boolean {
        return if (item.isDirectory) {
            !selectedFolderPaths.containsKey(key) && normalizedPath.isPathInSpace(selectedFolderPaths.values)
        } else {
            normalizedPath.getParentPath().isPathInSpace(selectedFolderPaths.values)
        }
    }

    private fun toggleSelection(item: FileDirItem): Boolean {
        val normalized = item.path.normalizeSpacePath()
        val key = normalized.lowercase()
        val isLocked = normalized.isEmpty() ||
            isAlreadyInSpace(item, normalized) ||
            isCoveredBySelectedParent(item, normalized, key)
        if (isLocked) {
            return false
        }

        val isNowSelected = if (item.isDirectory) {
            if (selectedFolderPaths.containsKey(key)) {
                selectedFolderPaths.remove(key)
                false
            } else {
                selectedFolderPaths.entries.removeAll { (_, selectedPath) ->
                    selectedPath.isPathInSpace(listOf(normalized))
                }
                selectedFilePaths.entries.removeAll { (_, selectedFile) ->
                    selectedFile.getParentPath().isPathInSpace(listOf(normalized))
                }
                selectedFolderPaths[key] = normalized
                true
            }
        } else {
            if (selectedFilePaths.containsKey(key)) {
                selectedFilePaths.remove(key)
                false
            } else {
                selectedFilePaths[key] = normalized
                true
            }
        }
        updatePositiveButton()
        return isNowSelected
    }

    private fun updatePositiveButton() {
        val positiveButton = dialog?.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val okLabel = activity.getString(org.fossify.commons.R.string.ok)
        val count = selectedFolderPaths.size + selectedFilePaths.size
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
        private val folderIconPadding = activity.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.medium_margin)
        private val folderDrawable = activity.resources.getColoredDrawableWithColor(
            org.fossify.commons.R.drawable.ic_folder_vector,
            primaryColor
        )

        fun submitList(newItems: List<FileDirItem>) {
            val oldItems = items
            val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = newItems.size
                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    return oldItems[oldItemPosition].path == newItems[newItemPosition].path
                }
                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    val oldItem = oldItems[oldItemPosition]
                    val newItem = newItems[newItemPosition]
                    return oldItem.path == newItem.path &&
                        oldItem.name == newItem.name &&
                        oldItem.isDirectory == newItem.isDirectory &&
                        oldItem.children == newItem.children &&
                        oldItem.size == newItem.size &&
                        oldItem.modified == newItem.modified
                }
            })
            items = newItems
            diffResult.dispatchUpdatesTo(this)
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

        override fun onViewRecycled(holder: FolderViewHolder) {
            super.onViewRecycled(holder)
            if (!activity.isDestroyed) {
                Glide.with(activity).clear(holder.iconView)
            }
        }

        override fun getItemCount(): Int = items.size

        inner class FolderViewHolder(private val itemBinding: ItemMultiFolderPickerBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            val iconView: ImageView
                get() = itemBinding.multiFolderItemIcon

            fun bind(item: FileDirItem) {
                val normalized = item.path.normalizeSpacePath()
                val key = normalized.lowercase()
                val alreadyInSpace = isAlreadyInSpace(item, normalized)
                val partiallyInSpace = isPartiallyInSpace(item, normalized)
                val coveredBySelectedParent = isCoveredBySelectedParent(item, normalized, key)
                val isLocked = alreadyInSpace || coveredBySelectedParent
                val isSelected = isLocked || if (item.isDirectory) {
                    selectedFolderPaths.containsKey(key)
                } else {
                    selectedFilePaths.containsKey(key)
                }

                Glide.with(activity).clear(itemBinding.multiFolderItemIcon)
                if (item.isDirectory) {
                    itemBinding.multiFolderItemIcon.apply {
                        setPadding(folderIconPadding, folderIconPadding, folderIconPadding, folderIconPadding)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        setImageDrawable(folderDrawable)
                    }
                } else {
                    itemBinding.multiFolderItemIcon.apply {
                        setPadding(0, 0, 0, 0)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }
                    val options = RequestOptions()
                        .centerCrop()
                        .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                        .signature(ObjectKey("${item.path}${item.modified}"))
                    Glide.with(activity)
                        .load(item.path)
                        .apply(options)
                        .into(itemBinding.multiFolderItemIcon)
                }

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
                        item.isDirectory -> activity.resources.getQuantityString(
                            org.fossify.commons.R.plurals.items,
                            item.children,
                            item.children
                        )
                        else -> item.size.formatSize()
                    }
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }

                itemBinding.multiFolderCheckboxHolder.beVisibleIf(!item.isDirectory || allowFolderSelection)
                itemBinding.multiFolderItemCheckbox.apply {
                    setColors(textColor, primaryColor, backgroundColor)
                    isChecked = isSelected
                    isEnabled = !isLocked
                    alpha = if (isLocked) EXISTING_ITEM_ALPHA else 1f
                }

                itemBinding.multiFolderCheckboxHolder.setOnClickListener {
                    if (!isLocked && (!item.isDirectory || allowFolderSelection)) {
                        itemBinding.multiFolderItemCheckbox.isChecked = toggleSelection(item)
                    }
                }

                itemBinding.multiFolderItemHolder.setOnClickListener {
                    if (item.isDirectory) {
                        currPath = item.path.normalizeSpacePath()
                        tryUpdateItems()
                    } else if (!isLocked) {
                        itemBinding.multiFolderItemCheckbox.isChecked = toggleSelection(item)
                    }
                }

                itemBinding.multiFolderItemHolder.setOnLongClickListener {
                    if (!isLocked && (!item.isDirectory || allowFolderSelection)) {
                        itemBinding.multiFolderItemCheckbox.isChecked = toggleSelection(item)
                    }
                    true
                }
            }
        }
    }
}
