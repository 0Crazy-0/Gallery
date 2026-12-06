package org.fossify.gallery.dialogs

import android.util.TypedValue
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getOTGItems
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.extensions.humanizePath
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.setupDialogStuff
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.databinding.DialogManageSpaceFoldersBinding
import org.fossify.gallery.databinding.ItemManageSpaceFolderBinding
import org.fossify.gallery.extensions.compactSpaceFolders
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.isPathInSpace
import org.fossify.gallery.extensions.normalizeSpacePath
import org.fossify.gallery.models.Space
import java.io.File

/** Dialog allowing the user to browse Space folders and select folders or subfolders to remove. */
class ManageSpaceFoldersDialog(
    private val activity: BaseSimpleActivity,
    private val space: Space,
    initialPath: String = "",
    private val onRemoveFolders: (List<String>) -> Unit
) {
    companion object {
        private const val LOCKED_ITEM_ALPHA = 0.5f
        private const val DISABLED_BUTTON_ALPHA = 0.5f
    }

    private data class SpaceFolderItem(
        val path: String,
        val displayName: String,
        val subDirsCount: Int
    )

    private val binding = DialogManageSpaceFoldersBinding.inflate(activity.layoutInflater)
    private val selectedFolders = LinkedHashMap<String, String>()
    private val navigationStack = ArrayDeque<String>()
    private val showHidden = activity.config.shouldShowHidden

    private var dialog: AlertDialog? = null
    private var adapter: SpaceFoldersAdapter? = null
    private var requestToken = 0
    private var fallbackIfEmptyFromInitial = false

    init {
        navigationStack.addAll(buildInitialNavigationStack(initialPath, space))
        fallbackIfEmptyFromInitial = navigationStack.isNotEmpty()
        setupViews()

        val builder = activity.getAlertDialogBuilder()
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)

        if (space.folders.isNotEmpty()) {
            builder.setPositiveButton(org.fossify.commons.R.string.remove, null)
        }

        builder.apply {
            activity.setupDialogStuff(
                view = binding.root,
                dialog = this,
                titleId = R.string.remove_folder_from_space
            ) { alertDialog ->
                dialog = alertDialog
                updatePositiveButton()
                alertDialog.onBackPressedDispatcher.addCallback(alertDialog) {
                    if (navigationStack.isNotEmpty()) {
                        navigateUp()
                    } else {
                        isEnabled = false
                        alertDialog.onBackPressedDispatcher.onBackPressed()
                    }
                }
                alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                    if (selectedFolders.isNotEmpty()) {
                        onRemoveFolders(selectedFolders.values.toList())
                        alertDialog.dismiss()
                    }
                }
            }
        }

        loadCurrentLevel()
    }

    private fun setupViews() {
        val textColor = activity.getProperTextColor()
        binding.manageSpaceFoldersEmpty.setTextColor(textColor)
        binding.manageSpaceFoldersCurrentPath.setTextColor(textColor)
        binding.manageSpaceFoldersBackIcon.setImageDrawable(
            activity.resources.getColoredDrawableWithColor(
                org.fossify.commons.R.drawable.ic_arrow_left_vector,
                textColor
            )
        )
        binding.manageSpaceFoldersHeader.setOnClickListener {
            navigateUp()
        }
        binding.manageSpaceFoldersList.layoutManager = LinearLayoutManager(activity)
    }

    private fun navigateUp() {
        if (navigationStack.isNotEmpty()) {
            navigationStack.removeLast()
            fallbackIfEmptyFromInitial = false
            loadCurrentLevel()
        }
    }

    private fun loadCurrentLevel() {
        val currentPath = navigationStack.lastOrNull()
        val token = ++requestToken

        binding.manageSpaceFoldersHeader.beVisibleIf(currentPath != null)
        if (currentPath != null) {
            binding.manageSpaceFoldersCurrentPath.text = activity.humanizePath(currentPath)
        }

        if (space.folders.isEmpty()) {
            binding.manageSpaceFoldersEmpty.apply {
                text = activity.getString(R.string.space_no_folders)
                beVisible()
            }
            binding.manageSpaceFoldersList.beGone()
            return
        }

        ensureBackgroundThread {
            loadItemsForPath(currentPath) { items ->
                activity.runOnUiThread {
                    if (activity.isDestroyed || activity.isFinishing || token != requestToken) {
                        return@runOnUiThread
                    }
                    if (items.isEmpty() && fallbackIfEmptyFromInitial && navigationStack.isNotEmpty()) {
                        navigationStack.removeLast()
                        fallbackIfEmptyFromInitial = false
                        loadCurrentLevel()
                        return@runOnUiThread
                    }
                    fallbackIfEmptyFromInitial = false
                    renderItems(items, isRoot = currentPath == null)
                }
            }
        }
    }

    private fun loadItemsForPath(
        currentPath: String?,
        onLoaded: (List<SpaceFolderItem>) -> Unit
    ) {
        if (currentPath == null) {
            val rootItems = space.folders.compactSpaceFolders(space.excludedFolders.orEmpty()).map { normalized ->
                SpaceFolderItem(
                    path = normalized,
                    displayName = activity.humanizePath(normalized),
                    subDirsCount = countSpaceSubdirectories(activity, normalized, space, showHidden)
                )
            }
            onLoaded(rootItems)
            return
        }

        if (activity.isPathOnOTG(currentPath)) {
            activity.getOTGItems(currentPath, showHidden, false) { items ->
                val childItems = items
                    .filter { it.isDirectory && it.path.isPathInSpace(space) }
                    .sorted()
                    .map { item ->
                        val normalized = item.path.normalizeSpacePath()
                        SpaceFolderItem(
                            path = normalized,
                            displayName = item.name,
                            subDirsCount = countSpaceSubdirectories(activity, normalized, space, showHidden)
                        )
                    }
                onLoaded(childItems)
            }
            return
        }

        val childItems = File(currentPath).listFiles().orEmpty()
            .filter { file ->
                file.isDirectory &&
                    (showHidden || !file.name.startsWith(".")) &&
                    file.absolutePath.isPathInSpace(space)
            }
            .sortedBy { it.name.lowercase() }
            .map { file ->
                val normalized = file.absolutePath.normalizeSpacePath()
                SpaceFolderItem(
                    path = normalized,
                    displayName = normalized.getFilenameFromPath(),
                    subDirsCount = countSpaceSubdirectories(activity, normalized, space, showHidden)
                )
            }
        onLoaded(childItems)
    }

    private fun renderItems(items: List<SpaceFolderItem>, isRoot: Boolean) {
        binding.manageSpaceFoldersEmpty.apply {
            text = activity.getString(if (isRoot) R.string.space_no_folders else R.string.space_no_subfolders)
            beVisibleIf(items.isEmpty())
        }
        binding.manageSpaceFoldersList.beVisibleIf(items.isNotEmpty())

        val currentAdapter = adapter
        if (currentAdapter == null) {
            adapter = SpaceFoldersAdapter(items)
            binding.manageSpaceFoldersList.adapter = adapter
        } else {
            currentAdapter.submitList(items)
        }
    }

    private fun isCoveredBySelectedParent(path: String, key: String): Boolean {
        return !selectedFolders.containsKey(key) && path.isPathInSpace(selectedFolders.values)
    }

    private fun toggleSelection(folderPath: String): Boolean {
        val normalized = folderPath.normalizeSpacePath()
        val key = normalized.lowercase()
        if (normalized.isEmpty() || isCoveredBySelectedParent(normalized, key)) {
            return false
        }

        val isNowSelected = if (selectedFolders.containsKey(key)) {
            selectedFolders.remove(key)
            false
        } else {
            selectedFolders.entries.removeAll { (_, selectedPath) ->
                selectedPath.isPathInSpace(listOf(normalized))
            }
            selectedFolders[key] = normalized
            true
        }
        updatePositiveButton()
        adapter?.notifySelectionChanged()
        return isNowSelected
    }

    private fun updatePositiveButton() {
        val positiveButton = dialog?.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val removeLabel = activity.getString(org.fossify.commons.R.string.remove)
        val count = selectedFolders.size
        positiveButton.text = if (count > 0) "$removeLabel ($count)" else removeLabel
        positiveButton.isEnabled = count > 0
        positiveButton.alpha = if (count > 0) 1f else DISABLED_BUTTON_ALPHA
    }

    private inner class SpaceFoldersAdapter(
        private var items: List<SpaceFolderItem>
    ) : RecyclerView.Adapter<SpaceFoldersAdapter.FolderViewHolder>() {

        private val textColor = activity.getProperTextColor()
        private val primaryColor = activity.getProperPrimaryColor()
        private val backgroundColor = activity.getProperBackgroundColor()
        private val fontSize = activity.getTextSize()
        private val folderDrawable = activity.resources.getColoredDrawableWithColor(
            org.fossify.commons.R.drawable.ic_folder_vector,
            primaryColor
        )

        fun submitList(newItems: List<SpaceFolderItem>) {
            val oldItems = items
            val diffResult = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldItems.size
                override fun getNewListSize(): Int = newItems.size
                override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    return oldItems[oldItemPosition].path == newItems[newItemPosition].path
                }
                override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                    return oldItems[oldItemPosition] == newItems[newItemPosition]
                }
            })
            items = newItems
            diffResult.dispatchUpdatesTo(this)
        }

        fun notifySelectionChanged() {
            notifyItemRangeChanged(0, items.size)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): FolderViewHolder {
            val itemBinding = ItemManageSpaceFolderBinding.inflate(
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

        inner class FolderViewHolder(private val itemBinding: ItemManageSpaceFolderBinding) :
            RecyclerView.ViewHolder(itemBinding.root) {

            fun bind(item: SpaceFolderItem) {
                val key = item.path.lowercase()
                val coveredByParent = isCoveredBySelectedParent(item.path, key)
                val isSelected = coveredByParent || selectedFolders.containsKey(key)

                itemBinding.spaceFolderIcon.setImageDrawable(folderDrawable)
                itemBinding.spaceFolderPath.apply {
                    text = item.displayName
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }

                itemBinding.spaceFolderDetails.apply {
                    when {
                        coveredByParent -> {
                            text = activity.getString(R.string.space_folder_included_in_selection)
                            beVisible()
                        }
                        item.subDirsCount > 0 -> {
                            text = activity.resources.getQuantityString(
                                R.plurals.space_subfolders_count,
                                item.subDirsCount,
                                item.subDirsCount
                            )
                            beVisible()
                        }
                        else -> beGone()
                    }
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
                }

                itemBinding.spaceFolderCheckbox.apply {
                    setColors(textColor, primaryColor, backgroundColor)
                    isChecked = isSelected
                    isEnabled = !coveredByParent
                    alpha = if (coveredByParent) LOCKED_ITEM_ALPHA else 1f
                }

                itemBinding.spaceFolderCheckboxHolder.setOnClickListener {
                    if (!coveredByParent) {
                        toggleSelection(item.path)
                    }
                }

                itemBinding.spaceFolderHolder.setOnClickListener {
                    if (item.subDirsCount > 0 || activity.isPathOnOTG(item.path)) {
                        navigationStack.addLast(item.path)
                        fallbackIfEmptyFromInitial = false
                        loadCurrentLevel()
                    } else if (!coveredByParent) {
                        toggleSelection(item.path)
                    }
                }

                itemBinding.spaceFolderHolder.setOnLongClickListener {
                    if (!coveredByParent) {
                        toggleSelection(item.path)
                    }
                    true
                }
            }
        }
    }
}

private fun buildInitialNavigationStack(initialPath: String, space: Space): List<String> {
    val normalizedInitial = initialPath.normalizeSpacePath()
    if (normalizedInitial.isEmpty() || !normalizedInitial.isPathInSpace(space)) {
        return emptyList()
    }

    val canonicalInitial = canonicalizeSpacePath(normalizedInitial)
    val matchedEntry = space.folders
        .map { it.normalizeSpacePath() }
        .filter { it.isNotEmpty() }
        .mapNotNull { root ->
            val canonicalRoot = canonicalizeSpacePath(root)
            when {
                hasSpacePathPrefix(normalizedInitial, root) -> Triple(root, normalizedInitial, root)
                hasSpacePathPrefix(canonicalInitial, canonicalRoot) -> Triple(root, canonicalInitial, canonicalRoot)
                else -> null
            }
        }
        .maxByOrNull { (_, _, prefix) -> prefix.length }
        ?: return emptyList()

    val (matchingRoot, targetPath, prefixPath) = matchedEntry
    val stack = ArrayList<String>()
    stack.add(matchingRoot)
    if (!targetPath.equals(prefixPath, ignoreCase = true)) {
        val relative = targetPath.substring(prefixPath.length).trim('/')
        var runningPath = if (matchingRoot == "/") "" else matchingRoot
        relative.split('/').filter { it.isNotEmpty() }.forEach { segment ->
            runningPath = "$runningPath/$segment"
            stack.add(runningPath)
        }
    }
    return stack
}

private fun canonicalizeSpacePath(path: String): String {
    return try {
        File(path).canonicalPath.normalizeSpacePath()
    } catch (_: Exception) {
        path.normalizeSpacePath()
    }
}

private fun hasSpacePathPrefix(path: String, prefix: String): Boolean {
    if (prefix.isEmpty()) {
        return false
    }
    if (prefix == "/") {
        return path.startsWith("/")
    }
    return path.equals(prefix, ignoreCase = true) ||
        "$path/".startsWith("$prefix/", ignoreCase = true)
}

private fun countSpaceSubdirectories(
    activity: BaseSimpleActivity,
    parentPath: String,
    space: Space,
    showHidden: Boolean
): Int {
    if (activity.isPathOnOTG(parentPath)) {
        return 0
    }
    return File(parentPath).listFiles().orEmpty().count { child ->
        child.isDirectory &&
            (showHidden || !child.name.startsWith(".")) &&
            child.absolutePath.isPathInSpace(space)
    }
}
