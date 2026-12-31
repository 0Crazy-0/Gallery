package org.fossify.gallery.activities

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.core.content.edit
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.SORT_BY_CUSTOM
import org.fossify.commons.helpers.SORT_BY_NAME
import org.fossify.commons.helpers.SORT_BY_PATH
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.commons.helpers.VIEW_TYPE_GRID
import org.fossify.commons.helpers.VIEW_TYPE_LIST
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.views.MyGridLayoutManager
import org.fossify.gallery.R
import org.fossify.gallery.adapters.DirectoryAdapter
import org.fossify.gallery.adapters.MediaAdapter
import org.fossify.gallery.databinding.ActivityVaultBinding
import org.fossify.gallery.dialogs.BusyOverlay
import org.fossify.gallery.dialogs.ChangeGroupingDialog
import org.fossify.gallery.dialogs.ChangeSortingDialog
import org.fossify.gallery.dialogs.ChangeViewTypeDialog
import org.fossify.gallery.dialogs.FilterMediaDialog
import org.fossify.gallery.dialogs.PickSourceActionDialog
import org.fossify.gallery.dialogs.isBulkOperation
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getDirectorySortingValue
import org.fossify.gallery.extensions.getSortedDirectories
import org.fossify.gallery.extensions.movePinnedDirectoriesToFront
import org.fossify.gallery.helpers.GridSpacingItemDecoration
import org.fossify.gallery.helpers.LOCATION_INTERNAL
import org.fossify.gallery.helpers.MediaFetcher
import org.fossify.gallery.helpers.SHOW_ALL
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.SelectionAction
import org.fossify.gallery.helpers.SelectionActionBarHelper
import org.fossify.gallery.helpers.SelectionHeaderMorphHelper
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.models.Directory
import org.fossify.gallery.models.Medium
import org.fossify.gallery.models.ThumbnailItem
import org.fossify.gallery.helpers.MediaThumbnailBoundsRegistry
import org.fossify.gallery.models.ThumbnailSection
import org.fossify.gallery.vault.PendingCommitResult
import org.fossify.gallery.vault.PendingVaultKeys
import org.fossify.gallery.vault.RecoveryCodeRotationResult
import org.fossify.gallery.vault.Vault
import org.fossify.gallery.vault.VaultAlbum
import org.fossify.gallery.vault.VaultAlbumCreateResult
import org.fossify.gallery.vault.VaultAlbumRenameResult
import org.fossify.gallery.vault.VaultBiometricCipherResult
import org.fossify.gallery.vault.VaultBiometrics
import org.fossify.gallery.vault.VaultConflictWaits
import org.fossify.gallery.vault.VaultContents
import org.fossify.gallery.vault.VaultDialogs
import org.fossify.gallery.vault.VaultImageRef
import org.fossify.gallery.vault.VaultInternalTransferReport
import org.fossify.gallery.vault.VaultItem
import org.fossify.gallery.vault.VaultItemState
import org.fossify.gallery.vault.VaultRenameResult
import org.fossify.gallery.vault.VaultScreenTransition
import org.fossify.gallery.vault.VaultSelection
import org.fossify.gallery.vault.VaultSessionGuard
import org.fossify.gallery.vault.VaultShares
import org.fossify.gallery.vault.VaultTransferHelper
import org.fossify.gallery.vault.VaultUnlockResult
import org.fossify.gallery.vault.removeMovedFolderLocks
import org.fossify.gallery.vault.retrieveOverlay
import org.fossify.gallery.vault.vaultConflictResolver
import org.fossify.gallery.vault.subtreesOf
import org.fossify.gallery.vault.vaultContentUri
import java.io.File
import kotlin.math.ceil

private const val BULK_VAULT_DELETE = 15

class VaultActivity : SimpleActivity() {
    companion object {
        const val EXTRA_IMPORT_FOLDERS = "vault_import_folders"
        const val EXTRA_IMPORT_FILES = "vault_import_files"
        const val EXTRA_CLEAR_LEGACY_LOCKS = "vault_clear_legacy_locks"
        private const val VAULT_ROOT_PREF_KEY = "vault/"
        private const val VAULT_GROUP_SUBFOLDERS_KEY = "vault_group_direct_subfolders"
        private const val VAULT_SHOW_ALL_KEY = "vault_show_all"
        private const val VAULT_BIOMETRIC_INVALIDATED_KEY = "vault_biometric_invalidated"
        private const val VAULT_PATH_PREFIX = "vault/"
    }

    private val binding by viewBinding(ActivityVaultBinding::inflate)
    override var isSearchBarEnabled = true
    private lateinit var vault: Vault
    private lateinit var sessionGuard: VaultSessionGuard
    private var selectionActionBarHelper: SelectionActionBarHelper? = null
    private var selectionHeaderMorphHelper: SelectionHeaderMorphHelper? = null

    private var contents = VaultContents(emptyList(), emptyList())
    private var showingVaultContent = false
    private var reloadOnResume = false
    private var isSharing = false
    private var isSelectionModeActive = false
    private var pendingDepositRefresh = false
    private var currentAlbumId: String? = null
    private var showAllMedia = false
    private var gridSpacing: GridSpacingItemDecoration? = null
    private var searchQuery = ""
    private var pendingImportFolders: ArrayList<String>? = null
    private var pendingImportFiles: ArrayList<String>? = null
    private var pendingClearLegacyLocks = false
    private var pendingKeys: PendingVaultKeys? = null
    private var pickSourceTargetAlbumId: String? = null
    private var pickCoverTargetAlbumId: String? = null
    private var pickDestinationSelection: VaultSelection? = null
    private var pickDestinationIsCopy = false
    private var pickModeSavedAlbumId: String? = null
    private var pickModeSavedShowAll = false
    private var pickConfirmStartPadding = 0
    private var pickConfirmEndPadding = 0
    private val pickedSourceItemIds = LinkedHashSet<String>()
    private val screenTransition by lazy { VaultScreenTransition(this, binding.root) }
    private val conflictWaits = VaultConflictWaits()

    private fun isPickSourceMode() = pickSourceTargetAlbumId != null

    private fun isPickCoverMode() = pickCoverTargetAlbumId != null

    private fun isPickDestinationMode() = pickDestinationSelection != null

    private fun isInPickMode() = isPickSourceMode() || isPickCoverMode() || isPickDestinationMode()

    private fun currentAlbumPrefKey(): String = currentAlbumId?.let { "$VAULT_PATH_PREFIX$it" } ?: VAULT_ROOT_PREF_KEY

    private fun isIncludeSubfoldersEnabled(albumId: String): Boolean {
        return config.getFolderIncludeSubfolders("$VAULT_PATH_PREFIX$albumId")
    }

    private fun currentPrefKey(): String {
        return when {
            showAllMedia -> SHOW_ALL
            isShowingAlbums() || currentAlbumId == null -> VAULT_ROOT_PREF_KEY
            else -> "$VAULT_PATH_PREFIX$currentAlbumId"
        }
    }

    // albums are listed like folders outside: they need media of their own, be kept empty, or (when grouping) two+ subalbums
    private fun visibleAlbumIds(): Set<String> {
        val filter = config.filterMedia
        val albumsWithMedia = contents.items.filter { it.type and filter != 0 }.mapNotNullTo(HashSet()) { it.albumId }
        val childrenByParent = contents.albums.groupBy { it.parentId }
        val groupSubfolders = isGroupingDirectSubfolders()
        val visibleIds = HashSet<String>()

        fun visit(album: VaultAlbum) {
            val children = childrenByParent[album.id].orEmpty()
            children.forEach { visit(it) }
            if (album.id in albumsWithMedia || album.keepWhenEmpty || (groupSubfolders && children.count { it.id in visibleIds } >= 2)) {
                visibleIds.add(album.id)
            }
        }

        childrenByParent[null].orEmpty().forEach { visit(it) }
        return visibleIds
    }

    /** The album under which [album] is listed, or null if it is listed at the root. */
    private fun groupParentId(album: VaultAlbum, visibleIds: Set<String>): String? {
        return album.parentId?.takeIf { isGroupingDirectSubfolders() && it in visibleIds }
    }

    private fun albumsListedIn(albumId: String?, visibleIds: Set<String>): List<VaultAlbum> {
        return contents.albums.filter { it.id in visibleIds && groupParentId(it, visibleIds) == albumId }
    }

    private fun hasVisibleSubalbums(albumId: String): Boolean {
        return albumsListedIn(albumId, visibleAlbumIds()).isNotEmpty()
    }

    private fun isShowingAlbums(): Boolean {
        if (showAllMedia) {
            return false
        }
        val albumId = currentAlbumId
        if (albumId != null && !isPickDestinationMode() && isIncludeSubfoldersEnabled(albumId)) {
            return false
        }
        return albumsListedIn(albumId, visibleAlbumIds()).isNotEmpty()
    }

    // same settings as the gallery: albums are a folders view, everything else lists files
    private fun currentViewType(): Int {
        return if (isShowingAlbums()) config.viewTypeFolders else config.getFolderViewType(currentPrefKey())
    }

    private fun isGroupingDirectSubfolders(): Boolean {
        return getSharedPreferences("Prefs", MODE_PRIVATE).getBoolean(VAULT_GROUP_SUBFOLDERS_KEY, true)
    }

    private fun setGroupingDirectSubfolders(enabled: Boolean) {
        getSharedPreferences("Prefs", MODE_PRIVATE).edit { putBoolean(VAULT_GROUP_SUBFOLDERS_KEY, enabled) }
    }

    private fun isVaultShowAllEnabled(): Boolean {
        return getSharedPreferences("Prefs", MODE_PRIVATE).getBoolean(VAULT_SHOW_ALL_KEY, false)
    }

    private fun setVaultShowAllEnabled(enabled: Boolean) {
        getSharedPreferences("Prefs", MODE_PRIVATE).edit { putBoolean(VAULT_SHOW_ALL_KEY, enabled) }
    }

    private fun isBiometricInvalidated(): Boolean {
        return getSharedPreferences("Prefs", MODE_PRIVATE).getBoolean(VAULT_BIOMETRIC_INVALIDATED_KEY, false)
    }

    private fun setBiometricInvalidated(invalidated: Boolean) {
        getSharedPreferences("Prefs", MODE_PRIVATE).edit { putBoolean(VAULT_BIOMETRIC_INVALIDATED_KEY, invalidated) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = Vault.getInstance(this)
        sessionGuard = VaultSessionGuard(
            activity = this,
            shouldSuppressStop = { vault.dragSuppression.consumeSuppressStop() }
        ) {
            if (isSharing) {
                vault.lockedBySharing = true
            }
            clearVaultContent()
            // after sharing, stay here so that onStart can ask to unlock again
            if (!vault.lockedBySharing && !isFinishing && !isDestroyed) {
                finish()
            }
        }
        // a new screen asks to unlock on its own
        vault.lockedBySharing = false
        sessionGuard.attach()
        setContentView(binding.root)

        pendingImportFolders = intent.getStringArrayListExtra(EXTRA_IMPORT_FOLDERS)
        pendingImportFiles = intent.getStringArrayListExtra(EXTRA_IMPORT_FILES)
        pendingClearLegacyLocks = intent.getBooleanExtra(EXTRA_CLEAR_LEGACY_LOCKS, false)
        showAllMedia = isVaultShowAllEnabled()

        setupMenu()
        selectionHeaderMorphHelper = SelectionHeaderMorphHelper(this, binding.vaultMenu).also {
            attachSelectionHeaderMorphHelper(it)
        }
        setupPickUi()
        setupLockScreen()
        selectionActionBarHelper = SelectionActionBarHelper(
            activity = this,
            binding = binding.selectionActionBarLayout,
            targetRecyclerView = binding.vaultGrid,
            onAction = { action ->
                when (val adapter = binding.vaultGrid.adapter) {
                    is DirectoryAdapter -> adapter.performSelectionAction(action)
                    is MediaAdapter -> adapter.performSelectionAction(action)
                }
            }
        )
        setupEdgeToEdge()
        binding.vaultMenu.updateColors()
        selectionHeaderMorphHelper?.updateColors()
        binding.vaultFastscroller.updateColors(getProperPrimaryColor())
        binding.vaultEmptyPlaceholder.setTextColor(getProperTextColor())
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    !showingVaultContent -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                    binding.vaultMenu.isSearchOpen -> binding.vaultMenu.closeSearch()
                    currentAlbumId != null -> navigate(isClosing = true) {
                        val visibleIds = visibleAlbumIds()
                        currentAlbumId = contents.albums.firstOrNull { it.id == currentAlbumId }
                            ?.let { groupParentId(it, visibleIds) }
                    }
                    isInPickMode() -> cancelPickMode()
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
        binding.vaultRefreshLayout.setOnRefreshListener {
            binding.vaultRefreshLayout.isRefreshing = false
            loadContents()
        }

        if (!vault.exists) {
            startFirstAccessSetup()
        } else if (vault.session.isUnlocked) {
            onVaultUnlocked()
        } else {
            showLockScreen(tryBiometric = true)
        }
    }

    override fun onStart() {
        super.onStart()
        sessionGuard.onStart()
        if (vault.lockedBySharing) {
            vault.lockedBySharing = false
            clearVaultContent()
            showLockScreen(tryBiometric = true)
        } else if (showingVaultContent && !vault.session.isUnlocked) {
            clearVaultContent()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        // if the share sheet was dismissed we never left the vault
        isSharing = false
        VaultDialogs.clearExpiredRecoveryCodeClip(this, hasWindowFocus = hasWindowFocus())
        binding.vaultMenu.updateColors()
        selectionHeaderMorphHelper?.updateColors()
        binding.vaultFastscroller.updateColors(getProperPrimaryColor())
        binding.vaultEmptyPlaceholder.setTextColor(getProperTextColor())
        selectionActionBarHelper?.updateColors()
        updatePickOverlayColors()
        updateMenuItemColors(binding.vaultMenu.requireToolbar().menu)
        updateMenuState()

        // the viewer may have edited, deleted or retrieved items
        if (reloadOnResume && showingVaultContent && vault.session.isUnlocked) {
            reloadOnResume = false
            val scrollState = binding.vaultGrid.layoutManager?.onSaveInstanceState()
            loadContents { binding.vaultGrid.layoutManager?.onRestoreInstanceState(scrollState) }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            VaultDialogs.clearExpiredRecoveryCodeClip(this, hasWindowFocus = true)
        }
    }

    override fun onStop() {
        screenTransition.cancel()
        super.onStop()
        sessionGuard.onStop()
    }

    override fun onDestroy() {
        pendingDepositRefresh = false
        conflictWaits.close()
        pendingKeys?.discard()
        pendingKeys = null
        sessionGuard.onDestroy()
        super.onDestroy()
    }

    private fun setupMenu() {
        binding.vaultMenu.apply {
            requireToolbar().inflateMenu(R.menu.menu_vault)
            setupMenu()
            updateColors()
            findViewById<android.view.View>(org.fossify.commons.R.id.toolbar_container)
                ?.defaultFocusHighlightEnabled = false
            updateHintText(getString(org.fossify.commons.R.string.search_in_placeholder, getString(R.string.vault)))
            onSearchTextChangedListener = { text ->
                searchQuery = text
                renderContents()
            }
            requireToolbar().setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    R.id.vault_select_all -> toggleSelectAllForPickSource()
                    R.id.vault_show_all -> navigate(isClosing = false) {
                        showAllMedia = !showAllMedia
                        setVaultShowAllEnabled(showAllMedia)
                        if (showAllMedia) {
                            currentAlbumId = null
                        }
                    }
                    R.id.vault_toggle_filename -> toggleFilenameVisibility()
                    R.id.vault_sort -> showSortingDialog()
                    R.id.vault_filter -> showFilterDialog()
                    R.id.vault_group -> showGroupingDialog()
                    R.id.vault_change_view_type -> showViewTypeDialog()
                    R.id.vault_create_new_folder -> createNewAlbum()
                    R.id.vault_column_count -> cycleColumnCount()
                    R.id.vault_change_pin -> startChangePin()
                    R.id.vault_enable_biometric -> startEnableBiometric()
                    R.id.vault_regenerate_recovery_code -> startRegenerateRecoveryCode()
                    R.id.vault_lock -> {
                        vault.lock(this@VaultActivity)
                        finish()
                    }
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
        }
    }

    private fun updateMenuState() {
        val showingAlbums = isShowingAlbums()
        val inPickMode = isInPickMode()
        binding.vaultMenu.requireToolbar().menu.apply {
            findItem(R.id.vault_select_all)?.isVisible = isPickSourceMode() && !showingAlbums
            findItem(R.id.vault_show_all)?.apply {
                isVisible = !inPickMode && (showAllMedia || showingAlbums)
                title = getString(if (showAllMedia) R.string.folder_view else R.string.show_all)
                setIcon(if (showAllMedia) R.drawable.ic_folders_vector else R.drawable.ic_files_vector)
            }
            findItem(R.id.vault_group)?.isVisible = !inPickMode && !showingAlbums && !config.scrollHorizontally
            findItem(R.id.vault_create_new_folder)?.isVisible =
                !inPickMode && !showAllMedia && (currentAlbumId == null || isGroupingDirectSubfolders())
            val viewType = currentViewType()
            findItem(R.id.vault_column_count)?.isVisible = viewType == VIEW_TYPE_GRID
            findItem(R.id.vault_toggle_filename)?.isVisible = !showingAlbums && viewType == VIEW_TYPE_GRID
            findItem(R.id.vault_change_pin)?.isVisible = !inPickMode
            findItem(R.id.vault_enable_biometric)?.isVisible = false
            findItem(R.id.vault_regenerate_recovery_code)?.isVisible = !inPickMode
            findItem(R.id.vault_lock)?.isVisible = !inPickMode
        }
        val canUseBiometric = !inPickMode && VaultBiometrics.isAvailable(this@VaultActivity)
        ensureBackgroundThread {
            val hasPin = vault.hasPin
            val hasBiometric = vault.hasBiometric
            runOnUiThread {
                if (!isFinishing && !isDestroyed && !isInPickMode()) {
                    binding.vaultMenu.requireToolbar().menu.apply {
                        findItem(R.id.vault_change_pin)?.title =
                            getString(if (hasPin) R.string.vault_change_pin else R.string.vault_set_pin)
                        findItem(R.id.vault_enable_biometric)?.isVisible = canUseBiometric && !hasBiometric
                    }
                }
            }
        }
        updateMenuItemColors(binding.vaultMenu.requireToolbar().menu)

        val hintText = when {
            showAllMedia -> getString(org.fossify.commons.R.string.search_files)
            currentAlbumId != null -> contents.albums.firstOrNull { it.id == currentAlbumId }
                ?.let { getString(org.fossify.commons.R.string.search_in_placeholder, it.name) }
                ?: getString(org.fossify.commons.R.string.search_files)
            else -> getString(org.fossify.commons.R.string.search_in_placeholder, getString(R.string.vault))
        }
        binding.vaultMenu.updateHintText(hintText)
    }

    private fun setupLockScreen() {
        binding.vaultLockScreen.setBackgroundColor(getProperBackgroundColor())
        binding.vaultLockTitle.setTextColor(getProperTextColor())
        binding.vaultLockNotice.setTextColor(getProperTextColor())
        binding.vaultUnlockBiometric.setOnClickListener { tryBiometricUnlock() }
        binding.vaultUnlockPin.setOnClickListener { promptPinUnlock() }
        binding.vaultForgotPin.setOnClickListener { startRecoveryFlow() }
    }

    private fun showBiometricInvalidatedNotice(visible: Boolean, hasPin: Boolean) {
        if (visible) {
            val messageRes = if (hasPin) {
                R.string.vault_biometric_invalidated_with_pin
            } else {
                R.string.vault_biometric_invalidated
            }
            binding.vaultLockNotice.text = getString(messageRes)
            binding.vaultLockNotice.beVisible()
        } else {
            binding.vaultLockNotice.beGone()
        }
    }

    private fun showLockScreen(tryBiometric: Boolean) {
        showingVaultContent = false
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        binding.vaultMenu.beGone()
        binding.vaultRefreshLayout.beGone()
        binding.vaultEmptyPlaceholder.beGone()
        binding.vaultPickHeaderHolder.beGone()
        binding.vaultPickFabHolder.beGone()
        selectionHeaderMorphHelper?.hideImmediately()
        selectionActionBarHelper?.hideImmediately()
        binding.vaultLockScreen.beVisible()
        binding.vaultUnlockBiometric.beGone()
        binding.vaultUnlockPin.beGone()
        binding.vaultLockNotice.beGone()
        val canUseBiometric = VaultBiometrics.isAvailable(this)
        val noneEnrolled = !canUseBiometric && VaultBiometrics.isNoneEnrolled(this)
        ensureBackgroundThread {
            val hasPin = vault.hasPin
            val hasBiometric = vault.hasBiometric
            val biometricResult = if (canUseBiometric) vault.unlocker.biometricCipher() else null
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                binding.vaultUnlockPin.beVisibleIf(hasPin)
                binding.vaultForgotPin.text = getString(if (hasPin) R.string.vault_forgot_pin else R.string.vault_recover_access)
                when (biometricResult) {
                    is VaultBiometricCipherResult.Available -> {
                        setBiometricInvalidated(false)
                        showBiometricInvalidatedNotice(false, hasPin)
                        binding.vaultUnlockBiometric.beVisible()
                        if (tryBiometric) {
                            runBiometricUnlock(biometricResult.cipher, hasPin)
                        }
                    }
                    VaultBiometricCipherResult.Invalidated -> {
                        setBiometricInvalidated(true)
                        showBiometricInvalidatedNotice(true, hasPin)
                    }
                    VaultBiometricCipherResult.None -> {
                        val showNotice = isBiometricInvalidated()
                        showBiometricInvalidatedNotice(showNotice, hasPin)
                        if (tryBiometric && hasPin && !showNotice) {
                            promptPinUnlock()
                        }
                    }
                    VaultBiometricCipherResult.Unavailable -> {
                        showBiometricInvalidatedNotice(false, hasPin)
                        binding.vaultUnlockBiometric.beVisible()
                        if (tryBiometric && hasPin) {
                            promptPinUnlock()
                        }
                    }
                    null -> {
                        val invalidatedNow = noneEnrolled && hasBiometric
                        if (invalidatedNow) {
                            setBiometricInvalidated(true)
                        }
                        val showNotice = invalidatedNow || isBiometricInvalidated()
                        showBiometricInvalidatedNotice(showNotice, hasPin)
                        binding.vaultUnlockBiometric.beVisibleIf(hasBiometric && !showNotice)
                        if (tryBiometric && hasPin && !showNotice) {
                            promptPinUnlock()
                        }
                    }
                }
            }
        }
    }

    private fun tryBiometricUnlock() {
        ensureBackgroundThread {
            val hasPin = vault.hasPin
            val biometricResult = vault.unlocker.biometricCipher()
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                when (biometricResult) {
                    is VaultBiometricCipherResult.Available -> {
                        setBiometricInvalidated(false)
                        showBiometricInvalidatedNotice(false, hasPin)
                        runBiometricUnlock(biometricResult.cipher, hasPin)
                    }
                    VaultBiometricCipherResult.Invalidated -> {
                        setBiometricInvalidated(true)
                        binding.vaultUnlockBiometric.beGone()
                        showBiometricInvalidatedNotice(true, hasPin)
                    }
                    VaultBiometricCipherResult.None,
                    VaultBiometricCipherResult.Unavailable -> {
                        binding.vaultUnlockBiometric.beGone()
                        if (hasPin) {
                            promptPinUnlock()
                        } else {
                            toast(R.string.vault_unavailable)
                        }
                    }
                }
            }
        }
    }

    private fun runBiometricUnlock(cipher: javax.crypto.Cipher, hasPin: Boolean) {
        val generation = vault.session.generation
        val negativeText = getString(if (hasPin) R.string.vault_biometric_use_pin else org.fossify.commons.R.string.cancel)
        VaultBiometrics.authenticate(
            activity = this,
            cipher = cipher,
            title = getString(R.string.vault_unlock_title),
            negativeText = negativeText,
            onBeforeShow = { sessionGuard.suppressNextLock() },
            onFinished = { sessionGuard.clearSuppressLock() },
            onNegativeButton = if (hasPin) ({ promptPinUnlock() }) else null,
            onSuccess = { authenticated ->
                ensureBackgroundThread {
                    val result = vault.unlocker.unlockWithBiometric(authenticated, generation)
                    runOnUiThread { handleUnlockResult(result, fromPin = false, hasPin = hasPin) }
                }
            },
            onCancelledOrFailed = { error ->
                if (!error.isNullOrEmpty()) {
                    toast(error)
                }
            }
        )
    }

    private fun promptPinUnlock(errorMessage: String? = null) {
        VaultDialogs.showEnterPinDialog(
            activity = this,
            errorMessage = errorMessage,
            onPinEntered = { pin ->
                val generation = vault.session.generation
                ensureBackgroundThread {
                    val result = try {
                        vault.unlocker.unlockWithPin(pin, generation)
                    } finally {
                        pin.fill('\u0000')
                    }
                    runOnUiThread { handleUnlockResult(result, fromPin = true, hasPin = true) }
                }
            },
            onForgotPin = { startRecoveryFlow() }
        )
    }

    private fun handleUnlockResult(result: VaultUnlockResult, fromPin: Boolean, hasPin: Boolean) {
        when (result) {
            VaultUnlockResult.Success -> {
                val wasBiometricInvalidated = fromPin && isBiometricInvalidated()
                if (wasBiometricInvalidated) {
                    setBiometricInvalidated(false)
                }
                onVaultUnlocked()
                if (wasBiometricInvalidated) {
                    if (VaultBiometrics.isAvailable(this)) {
                        startEnableBiometric()
                    } else {
                        ensureBackgroundThread { vault.enrollment.clearBiometric() }
                    }
                }
            }
            // leaving already closed this screen, or left it showing the lock screen
            VaultUnlockResult.Interrupted -> Unit
            VaultUnlockResult.WrongPin -> promptPinUnlock(getString(R.string.vault_pin_wrong))
            is VaultUnlockResult.Throttled -> {
                val seconds = ceil(result.waitMillis / 1000.0).toInt().coerceAtLeast(1)
                promptPinUnlock(getString(R.string.vault_pin_throttled, seconds))
            }
            VaultUnlockResult.Unavailable -> {
                if (hasPin) {
                    promptPinUnlock(getString(R.string.vault_unavailable))
                } else {
                    toast(R.string.vault_unavailable)
                }
            }
        }
    }

    private fun startFirstAccessSetup() {
        showingVaultContent = false
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        binding.vaultMenu.beGone()
        binding.vaultRefreshLayout.beGone()
        binding.vaultLockScreen.beGone()
        if (VaultBiometrics.isAvailable(this)) {
            startBiometricOnlySetup()
        } else {
            startPinSetup()
        }
    }

    private fun startBiometricOnlySetup() {
        ensureBackgroundThread {
            val created = vault.enrollment.create(pin = null)
            enrollBiometricOnly(
                pending = created,
                showRecoveryCode = true,
                onUnavailable = { startPinSetup() },
                onCancelled = { finish() }
            )
        }
    }

    private fun startPinSetup() {
        VaultDialogs.showCreatePinDialog(
            activity = this,
            title = getString(R.string.vault_setup_pin_title),
            onPinConfirmed = { pin ->
                ensureBackgroundThread {
                    val created = try {
                        vault.enrollment.create(pin)
                    } finally {
                        pin.fill('\u0000')
                    }
                    pendingKeys = created
                    runOnUiThread { showRecoveryCodeAndCommit(created) }
                }
            },
            onCancel = { finish() }
        )
    }

    private fun enrollBiometricOnly(
        pending: PendingVaultKeys,
        showRecoveryCode: Boolean,
        generation: Long = vault.session.generation,
        onUnavailable: () -> Unit,
        onCancelled: () -> Unit
    ) {
        val cipher = pending.biometricCipher()
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                pending.discard()
                return@runOnUiThread
            }
            if (cipher == null) {
                pending.discard()
                onUnavailable()
                return@runOnUiThread
            }
            pendingKeys = pending
            VaultBiometrics.authenticate(
                activity = this,
                cipher = cipher,
                title = getString(R.string.vault_biometric_prompt_enable),
                negativeText = getString(org.fossify.commons.R.string.cancel),
                onBeforeShow = { sessionGuard.suppressNextLock() },
                onFinished = { sessionGuard.clearSuppressLock() },
                onSuccess = { authenticated ->
                    ensureBackgroundThread {
                        val added = pending.addBiometric(authenticated)
                        runOnUiThread {
                            if (isFinishing || isDestroyed) {
                                pending.discard()
                                pendingKeys = null
                                return@runOnUiThread
                            }
                            if (added) {
                                if (showRecoveryCode) {
                                    showRecoveryCodeAndCommit(pending)
                                } else {
                                    commitPending(pending, generation)
                                }
                            } else {
                                pending.discard()
                                pendingKeys = null
                                toast(R.string.vault_biometric_failed)
                                onUnavailable()
                            }
                        }
                    }
                },
                onCancelledOrFailed = { error ->
                    pending.discard()
                    pendingKeys = null
                    if (error != null) {
                        if (error.isNotEmpty()) {
                            toast(error)
                        }
                        onUnavailable()
                    } else {
                        onCancelled()
                    }
                }
            )
        }
    }

    private fun showRecoveryCodeAndCommit(pending: PendingVaultKeys) {
        VaultDialogs.showRecoveryCodeWarningDialog(
            activity = this,
            code = pending.recoveryCode,
            hasPin = pending.hasPin,
            onConfirmed = { commitPending(pending) },
            onCancel = {
                pending.discard()
                pendingKeys = null
                finish()
            }
        )
    }

    private fun commitPending(pending: PendingVaultKeys, generation: Long = vault.session.generation) {
        // confirmed keys get saved even if the screen goes away, so it must not discard them anymore
        pendingKeys = null
        ensureBackgroundThread {
            val result = pending.commit(generation)
            if (result != PendingCommitResult.CONFLICT) {
                setBiometricInvalidated(false)
            }
            runOnUiThread {
                when (result) {
                    PendingCommitResult.OPENED -> onVaultUnlocked()
                    PendingCommitResult.SAVED_LOCKED -> if (!isFinishing && !isDestroyed) {
                        showLockScreen(tryBiometric = false)
                    }
                    PendingCommitResult.CONFLICT -> if (!isFinishing && !isDestroyed) {
                        toast(R.string.vault_credentials_changed)
                        showLockScreen(tryBiometric = false)
                    }
                }
            }
        }
    }

    private fun startRecoveryFlow(errorMessage: String? = null) {
        VaultDialogs.showRecoveryCodeInputDialog(
            activity = this,
            errorMessage = errorMessage,
            onSubmitted = { rawCode ->
                if (VaultBiometrics.isAvailable(this)) {
                    val generation = vault.session.generation
                    ensureBackgroundThread {
                        val recovered = vault.enrollment.recover(rawCode, newPin = null)
                        if (recovered == null) {
                            runOnUiThread {
                                if (!isFinishing && !isDestroyed) {
                                    startRecoveryFlow(getString(R.string.vault_recovery_code_invalid))
                                }
                            }
                        } else {
                            enrollBiometricOnly(
                                pending = recovered,
                                showRecoveryCode = false,
                                generation = generation,
                                onUnavailable = { startPinRecovery(rawCode) },
                                onCancelled = {}
                            )
                        }
                    }
                } else {
                    startPinRecovery(rawCode)
                }
            }
        )
    }

    private fun startPinRecovery(rawCode: String) {
        VaultDialogs.showCreatePinDialog(
            activity = this,
            title = getString(R.string.vault_set_pin),
            onPinConfirmed = { newPin ->
                val generation = vault.session.generation
                ensureBackgroundThread {
                    val recovered = try {
                        vault.enrollment.recover(rawCode, newPin)
                    } finally {
                        newPin.fill('\u0000')
                    }
                    runOnUiThread {
                        if (recovered == null) {
                            if (!isFinishing && !isDestroyed) {
                                startRecoveryFlow(getString(R.string.vault_recovery_code_invalid))
                            }
                        } else {
                            commitPending(recovered, generation)
                        }
                    }
                }
            }
        )
    }

    private fun startRegenerateRecoveryCode() {
        val newCode = vault.enrollment.generateRecoveryCode()
        ensureBackgroundThread {
            val hasPin = vault.hasPin
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                VaultDialogs.showRecoveryCodeWarningDialog(
                    activity = this,
                    code = newCode,
                    hasPin = hasPin,
                    onConfirmed = {
                        ensureBackgroundThread {
                            val result = vault.enrollment.replaceRecoveryCode(newCode)
                            runOnUiThread {
                                val messageRes = when (result) {
                                    RecoveryCodeRotationResult.DURABLE -> R.string.vault_recovery_code_regenerated
                                    RecoveryCodeRotationResult.VISIBLE_NOT_SYNCED -> R.string.vault_recovery_code_not_synced
                                    RecoveryCodeRotationResult.CONFLICT -> R.string.vault_credentials_changed
                                    RecoveryCodeRotationResult.LOCKED -> R.string.vault_locked_toast
                                    RecoveryCodeRotationResult.INVALID_CODE,
                                    RecoveryCodeRotationResult.FAILED -> R.string.vault_unavailable
                                }
                                toast(messageRes)
                            }
                        }
                    },
                    onCancel = {}
                )
            }
        }
    }

    private fun startChangePin() {
        ensureBackgroundThread {
            val hasPin = vault.hasPin
            runOnUiThread {
                if (isFinishing || isDestroyed) {
                    return@runOnUiThread
                }
                VaultDialogs.showCreatePinDialog(
                    activity = this,
                    title = getString(if (hasPin) R.string.vault_change_pin else R.string.vault_set_pin),
                    onPinConfirmed = { newPin ->
                        ensureBackgroundThread {
                            val changed = try {
                                vault.enrollment.changePin(newPin)
                            } finally {
                                newPin.fill('\u0000')
                            }
                            runOnUiThread {
                                if (changed) {
                                    toast(R.string.vault_pin_changed)
                                    updateMenuState()
                                } else {
                                    toast(R.string.vault_locked_toast)
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    private fun startEnableBiometric() {
        if (!VaultBiometrics.isAvailable(this)) {
            return
        }
        ensureBackgroundThread {
            val cipher = vault.enrollment.biometricCipher()
            runOnUiThread {
                if (cipher == null) {
                    toast(R.string.vault_biometric_failed)
                    return@runOnUiThread
                }
                VaultBiometrics.authenticate(
                    activity = this,
                    cipher = cipher,
                    title = getString(R.string.vault_biometric_prompt_enable),
                    negativeText = getString(org.fossify.commons.R.string.cancel),
                    onBeforeShow = { sessionGuard.suppressNextLock() },
                    onFinished = { sessionGuard.clearSuppressLock() },
                    onSuccess = { authenticated ->
                        ensureBackgroundThread {
                            val ok = vault.enrollment.addBiometric(authenticated)
                            if (ok) {
                                setBiometricInvalidated(false)
                            }
                            runOnUiThread {
                                if (ok) {
                                    updateMenuState()
                                }
                                toast(if (ok) R.string.vault_biometric_enabled else R.string.vault_biometric_failed)
                            }
                        }
                    },
                    onCancelledOrFailed = { error ->
                        if (!error.isNullOrEmpty()) {
                            toast(error)
                        }
                    }
                )
            }
        }
    }

    private fun onVaultUnlocked() {
        showingVaultContent = true
        binding.vaultLockScreen.beGone()
        binding.vaultMenu.beVisible()
        binding.vaultRefreshLayout.beVisible()
        ensureBackgroundThread {
            val openResult = vault.engine.open()
            runOnUiThread {
                if (openResult == null) {
                    finish()
                    return@runOnUiThread
                }
                contents = openResult.contents
                renderContents()
                if (openResult.renamed.isNotEmpty() && !isFinishing && !isDestroyed) {
                    VaultDialogs.showMessageDialog(
                        activity = this,
                        title = getString(R.string.vault_move_renamed_title),
                        message = getString(R.string.vault_move_renamed_message, openResult.renamed.joinToString("\n"))
                    )
                }
                if (openResult.duplicates.isNotEmpty() && !isFinishing && !isDestroyed) {
                    VaultDialogs.showMessageDialog(
                        activity = this,
                        title = getString(R.string.vault_recovery_duplicates_title),
                        message = getString(R.string.vault_recovery_duplicates_message, openResult.duplicates.joinToString("\n"))
                    )
                }
                runPendingImportsIfAny()
                fillVideoDurations()
                ingestDepositsInBackground()
            }
        }
    }

    private fun ingestDepositsInBackground() {
        val hadNoContent = contents.items.isEmpty()
        ensureBackgroundThread {
            var refreshedOnce = false
            var pendingRefresh = false
            val duplicates = vault.engine.ingestPendingDeposits {
                // Surface newly ingested content promptly when the vault was empty; otherwise refresh once at the end to avoid thrashing.
                if (hadNoContent && !refreshedOnce) {
                    refreshedOnce = true
                    runOnUiThread { refreshContentsIfIdle() }
                } else {
                    pendingRefresh = true
                }
            }
            vault.engine.ensureDepositKeypair()
            if (pendingRefresh || duplicates.isNotEmpty()) {
                runOnUiThread {
                    if (!showingVaultContent || !vault.session.isUnlocked || isFinishing || isDestroyed) {
                        return@runOnUiThread
                    }
                    if (pendingRefresh) {
                        refreshContentsIfIdle()
                    }
                    if (duplicates.isNotEmpty()) {
                        VaultDialogs.showMessageDialog(
                            activity = this,
                            title = getString(R.string.vault_recovery_duplicates_title),
                            message = getString(R.string.vault_recovery_duplicates_message, duplicates.joinToString("\n"))
                        )
                    }
                }
            }
        }
    }

    override fun onSupportActionModeStarted(mode: androidx.appcompat.view.ActionMode) {
        super.onSupportActionModeStarted(mode)
        handleSelectionModeStarted()
    }

    override fun onSupportActionModeFinished(mode: androidx.appcompat.view.ActionMode) {
        super.onSupportActionModeFinished(mode)
        handleSelectionModeFinished()
    }

    override fun onSelectionActionModeStarted(mode: android.view.ActionMode) {
        super.onSelectionActionModeStarted(mode)
        handleSelectionModeStarted()
    }

    override fun onSelectionActionModeFinished(mode: android.view.ActionMode) {
        super.onSelectionActionModeFinished(mode)
        handleSelectionModeFinished()
    }

    private fun handleSelectionModeStarted() {
        isSelectionModeActive = true
    }

    private fun handleSelectionModeFinished() {
        isSelectionModeActive = false
        if (pendingDepositRefresh && showingVaultContent && vault.session.isUnlocked && !isFinishing && !isDestroyed) {
            pendingDepositRefresh = false
            val scrollState = binding.vaultGrid.layoutManager?.onSaveInstanceState()
            loadContents { binding.vaultGrid.layoutManager?.onRestoreInstanceState(scrollState) }
        }
    }

    private fun refreshContentsIfIdle() {
        if (!showingVaultContent || !vault.session.isUnlocked || isFinishing || isDestroyed) {
            return
        }
        if (isSelectionModeActive) {
            pendingDepositRefresh = true
            return
        }
        val scrollState = binding.vaultGrid.layoutManager?.onSaveInstanceState()
        loadContents { binding.vaultGrid.layoutManager?.onRestoreInstanceState(scrollState) }
    }

    private fun clearVaultContent() {
        screenTransition.cancel()
        showingVaultContent = false
        pendingDepositRefresh = false
        resetPickMode()
        finishSelectionMode()
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        binding.vaultMenu.beGone()
        binding.vaultPickHeaderHolder.beGone()
        binding.vaultPickFabHolder.beGone()
        selectionHeaderMorphHelper?.hideImmediately()
        selectionActionBarHelper?.hideImmediately()
        contents = VaultContents(emptyList(), emptyList())
        binding.vaultGrid.adapter = null
        binding.vaultRefreshLayout.beGone()
        binding.vaultEmptyPlaceholder.beGone()
    }

    private fun runPendingImportsIfAny() {
        val folders = pendingImportFolders.orEmpty()
        val files = pendingImportFiles.orEmpty()
        val clearLegacyLocks = pendingClearLegacyLocks
        pendingImportFolders = null
        pendingImportFiles = null
        pendingClearLegacyLocks = false
        if (folders.isNotEmpty() || files.isNotEmpty()) {
            VaultTransferHelper.moveToVault(this, folders, files) {
                if (clearLegacyLocks) {
                    config.removeMovedFolderLocks(it)
                }
                loadContents()
            }
        }
    }

    private fun loadContents(onLoaded: () -> Unit = {}) {
        ensureBackgroundThread {
            val loaded = vault.engine.contents()
            runOnUiThread {
                if (loaded == null) {
                    finish()
                    return@runOnUiThread
                }
                val wasShowingAlbums = isShowingAlbums()
                val prevAlbumId = currentAlbumId
                val prevHasAdapter = binding.vaultGrid.adapter != null
                contents = loaded
                val albumStillVisible = prevAlbumId != null && prevAlbumId in visibleAlbumIds()
                val shouldAnimate = showingVaultContent &&
                    prevHasAdapter &&
                    albumStillVisible &&
                    !isInPickMode() &&
                    wasShowingAlbums != isShowingAlbums()
                if (shouldAnimate) {
                    // match outside the vault: media -> subfolders closes back to the folder view,
                    // while subfolders -> media opens the regular media view on top
                    val isClosing = !wasShowingAlbums
                    screenTransition.play(isClosing, getProperBackgroundColor()) {
                        renderContents(isNewList = false)
                        onLoaded()
                    }
                } else {
                    renderContents()
                    onLoaded()
                }
                fillVideoDurations()
            }
        }
    }

    private fun fillVideoDurations() {
        ensureBackgroundThread {
            vault.engine.fillVideoDurations { itemId, seconds ->
                runOnUiThread { showVideoDuration(itemId, seconds) }
            }
        }
    }

    // updates only that thumbnail, rendering everything again would lose the scroll position and the selection
    private fun showVideoDuration(itemId: String, seconds: Int) {
        if (!showingVaultContent) {
            return
        }

        val items = contents.items.map { if (it.id == itemId) it.copy(videoDuration = seconds) else it }
        contents = VaultContents(contents.albums, items)

        val path = "$VAULT_PATH_PREFIX$itemId"
        when (val adapter = binding.vaultGrid.adapter) {
            is MediaAdapter -> {
                val position = adapter.media.indexOfFirst { (it as? Medium)?.path == path }
                if (position != -1) {
                    (adapter.media[position] as Medium).videoDuration = seconds
                    adapter.notifyItemChanged(position)
                }
            }

            // videos that are not in an album are listed next to the albums
            is DirectoryAdapter -> {
                val index = adapter.spaceMedia.indexOfFirst { it.path == path }
                if (index != -1) {
                    adapter.spaceMedia[index].videoDuration = seconds
                    adapter.notifyItemChanged(adapter.dirs.size + index)
                }
            }
        }
    }

    private fun navigate(isClosing: Boolean, changeLocation: () -> Unit) {
        val wasShowingAlbums = isShowingAlbums()
        val previousAlbumId = currentAlbumId
        val previousShowAll = showAllMedia
        changeLocation()
        val locationChanged = currentAlbumId != previousAlbumId ||
            showAllMedia != previousShowAll ||
            isShowingAlbums() != wasShowingAlbums
        if (!showingVaultContent || !locationChanged) {
            renderContents()
        } else {
            screenTransition.play(isClosing, getProperBackgroundColor()) {
                // avoid running a list layout animation concurrently with the screen transition
                renderContents(isNewList = false)
            }
        }
    }

    private fun renderContents(isNewList: Boolean = false) {
        // a search or a dialog may still report changes while the lock screen is up
        if (!showingVaultContent) {
            return
        }

        // leave an album that has nothing left to show
        if (currentAlbumId !in visibleAlbumIds()) {
            currentAlbumId = null
        }

        // a new adapter replaces the current one below, so close any open selection mode first
        finishSelectionMode()

        updateMenuState()
        val filter = config.filterMedia
        val query = searchQuery.trim().lowercase()
        val animateList = isNewList || binding.vaultGrid.adapter == null

        // only the media grid has spacing, and it is added again with every render
        gridSpacing?.let { binding.vaultGrid.removeItemDecoration(it) }
        gridSpacing = null

        if (isShowingAlbums()) {
            renderAlbums(filter, query)
        } else {
            renderMedia(filter, query)
        }

        // as outside of the vault, a list falls into place when it is new
        if (animateList && currentViewType() == VIEW_TYPE_LIST && areSystemAnimationsEnabled) {
            binding.vaultGrid.scheduleLayoutAnimation()
        }
    }

    private fun renderAlbums(filter: Int, query: String) {
        val groupSubfolders = isGroupingDirectSubfolders()
        val itemsByAlbum = contents.items.groupBy { it.albumId }
        val visibleIds = visibleAlbumIds()

        val ownCache = HashMap<String?, List<VaultItem>>()
        fun ownItems(albumId: String?): List<VaultItem> = ownCache.getOrPut(albumId) {
            itemsByAlbum[albumId].orEmpty().filter { it.type and filter != 0 }
        }

        val subtreeCache = HashMap<String, List<VaultItem>>()
        fun subtreeItems(albumId: String): List<VaultItem> = subtreeCache.getOrPut(albumId) {
            ownItems(albumId) + albumsListedIn(albumId, visibleIds).flatMap { subtreeItems(it.id) }
        }

        val visibleAlbums = albumsListedIn(currentAlbumId, visibleIds)
            .filter { query.isEmpty() || it.name.lowercase().contains(query) }

        val thumbnails = HashMap<String, VaultImageRef>()
        val directories = ArrayList<Directory>()
        for (album in visibleAlbums) {
            val own = ownItems(album.id)
            val subtree = subtreeItems(album.id)
            val shownItems = own.ifEmpty { subtree }
            val cover = album.coverItemId?.let { id -> contents.items.firstOrNull { it.id == id } }
                ?: albumCover(album.id, filter, own, visibleIds)
                ?: shownItems.maxByOrNull { it.modified }
            val albumMedia = shownItems.mapTo(ArrayList()) { it.toMedium("$VAULT_PATH_PREFIX${it.id}") }
            val size = shownItems.sumOf { it.size }
            val dirPath = "$VAULT_PATH_PREFIX${album.id}"
            val coverKey = cover?.let { "$VAULT_PATH_PREFIX${it.id}" } ?: ""
            if (cover != null) {
                thumbnails[coverKey] = cover.toThumbnailRef()
            }
            directories.add(
                Directory(
                    id = null,
                    path = dirPath,
                    tmb = coverKey,
                    name = album.name,
                    mediaCnt = own.size,
                    modified = shownItems.maxOfOrNull { it.modified } ?: 0L,
                    taken = shownItems.maxOfOrNull { it.taken } ?: 0L,
                    size = size,
                    location = LOCATION_INTERNAL,
                    types = shownItems.fold(0) { acc, item -> acc or item.type },
                    // vault paths are random ids, so the name stands in for the path
                    sortValue = getDirectorySortingValue(albumMedia, album.name, album.name, size, albumMedia.size),
                    subfoldersCount = albumsListedIn(album.id, visibleIds).size,
                    subfoldersMediaCount = subtree.size
                )
            )
        }

        val looseItems = if (isPickDestinationMode()) {
            emptyList()
        } else {
            ownItems(currentAlbumId).filter {
                canBeListed(it) && (query.isEmpty() || it.name.lowercase().contains(query))
            }
        }
        val sortedLoose = sortItems(looseItems, VAULT_ROOT_PREF_KEY)
        val looseMedia = ArrayList<Medium>()
        for (item in sortedLoose) {
            val itemPath = "$VAULT_PATH_PREFIX${item.id}"
            thumbnails[itemPath] = item.toThumbnailRef()
            looseMedia.add(item.toMedium(itemPath))
        }

        val pinnedPaths = visibleAlbums.filter { it.isPinned }.mapTo(HashSet()) { "$VAULT_PATH_PREFIX${it.id}" }

        // albums that the custom order does not know about stay sorted by name
        directories.sortBy { it.name.lowercase() }
        val hasCustomOrder = visibleAlbums.any { it.sortOrder >= 0 }
        val orderedDirectories = when {
            hasCustomOrder -> {
                val orderById = visibleAlbums.associate { it.id to if (it.sortOrder >= 0) it.sortOrder else Int.MAX_VALUE }
                ArrayList(directories.sortedWith(compareBy({ orderById[it.path.removePrefix(VAULT_PATH_PREFIX)] ?: Int.MAX_VALUE }, { it.name.lowercase() })))
            }
            config.directorySorting and SORT_BY_CUSTOM != 0 -> directories
            else -> getSortedDirectories(directories)
        }
        val sortedDirectories = movePinnedDirectoriesToFront(orderedDirectories, pinnedPaths)

        val viewType = currentViewType()
        val spanCount = if (viewType == VIEW_TYPE_LIST) 1 else config.dirColumnCnt.coerceAtLeast(1)
        binding.vaultGrid.layoutManager = MyGridLayoutManager(this, spanCount)

        binding.vaultEmptyPlaceholder.setText(if (currentAlbumId != null) org.fossify.commons.R.string.no_items_found else R.string.vault_empty)
        binding.vaultEmptyPlaceholder.beVisibleIf(directories.isEmpty() && looseMedia.isEmpty())
        val inPickMode = isInPickMode()
        val adapter = DirectoryAdapter(
            activity = this,
            dirs = sortedDirectories,
            listener = null,
            recyclerView = binding.vaultGrid,
            isPickIntent = inPickMode,
            swipeRefreshLayout = binding.vaultRefreshLayout,
            spaceMedia = looseMedia,
            groupDirectSubfolders = groupSubfolders,
            isVaultMode = true,
            vaultThumbnails = thumbnails,
            vaultActionCallback = { actionId, dirPaths, mediaPaths ->
                handleVaultSelectionAction(
                    actionId = actionId,
                    albumIds = dirPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet(),
                    itemIds = mediaPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet()
                )
            },
            vaultSelectionActionCallback = { action, dirPaths, mediaPaths ->
                handleVaultBottomSelectionAction(
                    action = action,
                    albumIds = dirPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet(),
                    itemIds = mediaPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet()
                )
            },
            onSelectionActionStateChanged = { state ->
                selectionActionBarHelper?.updateState(state)
            },
            vaultReorderCallback = { reorderedPaths ->
                val orderedIds = reorderedPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }
                saveAlbumOrder(orderedIds)
            },
            vaultPinnedPaths = pinnedPaths
        ) { clicked ->
            when (clicked) {
                is Directory -> {
                    val clickedAlbumId = clicked.path.removePrefix(VAULT_PATH_PREFIX)
                    if (isPickDestinationMode() && (clicked.subfoldersCount == 0 || !groupSubfolders)) {
                        confirmPickDestination(clickedAlbumId)
                    } else {
                        navigate(isClosing = false) {
                            currentAlbumId = clickedAlbumId
                        }
                    }
                }
                is Medium -> {
                    val itemId = clicked.path.removePrefix(VAULT_PATH_PREFIX)
                    when {
                        isPickSourceMode() -> togglePickedSourceItem(itemId)
                        isPickCoverMode() -> confirmPickCover(itemId)
                        isPickDestinationMode() -> Unit
                        else -> openViewer(itemId, sortedLoose.map { it.id })
                    }
                }
            }
        }
        if (isPickSourceMode()) {
            adapter.isPickSourceMode = true
            adapter.updatePickedSourcePaths(pickedSourceItemIds.mapTo(HashSet()) { "$VAULT_PATH_PREFIX$it" })
        }
        binding.vaultGrid.adapter = adapter
        updatePickUi(showEmptyAlbumAdd = false)
    }

    /**
     * The first item shown when the album is opened, following its sorting. Null if there is no such item:
     * a random order, or an album that only lists subalbums.
     */
    private fun albumCover(albumId: String, filter: Int, own: List<VaultItem>, visibleIds: Set<String>): VaultItem? {
        val includesSubfolders = isIncludeSubfoldersEnabled(albumId)
        // next to its subalbums, the loose media of an album follow the sorting of the vault root
        val listsSubalbums = !includesSubfolders && albumsListedIn(albumId, visibleIds).isNotEmpty()
        val prefKey = if (listsSubalbums) VAULT_ROOT_PREF_KEY else "$VAULT_PATH_PREFIX$albumId"
        if (config.getFolderSorting(prefKey) and SORT_BY_RANDOM != 0) {
            return null
        }

        val items = if (includesSubfolders) {
            val subtreeIds = contents.albums.subtreesOf(setOf(albumId)).keys
            contents.items.filter { it.albumId in subtreeIds && it.type and filter != 0 }
        } else {
            own
        }

        val sorted = sortItems(items, prefKey)
        if (listsSubalbums) {
            return sorted.firstOrNull()
        }

        // grouping changes which item comes first
        val media = sorted.mapTo(ArrayList(sorted.size)) { it.toMedium("$VAULT_PATH_PREFIX${it.id}") }
        val first = MediaFetcher(applicationContext).groupMedia(media, prefKey).filterIsInstance<Medium>().firstOrNull()
        return first?.let { medium -> sorted.firstOrNull { "$VAULT_PATH_PREFIX${it.id}" == medium.path } }
    }

    private fun renderMedia(filter: Int, query: String) {
        val albumId = currentAlbumId
        val sourceItems = when {
            showAllMedia -> contents.items
            albumId != null && isIncludeSubfoldersEnabled(albumId) -> {
                val subtreeIds = contents.albums.subtreesOf(setOf(albumId)).keys
                contents.items.filter { it.albumId in subtreeIds }
            }
            else -> contents.items.filter { it.albumId == albumId }
        }

        val filtered = sourceItems.filter { item ->
            canBeListed(item) && item.type and filter != 0 && (query.isEmpty() || item.name.lowercase().contains(query))
        }
        val prefKey = currentPrefKey()
        val sorted = sortItems(filtered, prefKey)
        val albumById = contents.albums.associateBy { it.id }
        val thumbnails = HashMap<String, VaultImageRef>(sorted.size)
        val media = ArrayList<Medium>(sorted.size)
        for (item in sorted) {
            val path = "$VAULT_PATH_PREFIX${item.id}"
            thumbnails[path] = item.toThumbnailRef()
            val medium = item.toMedium(path)
            // group by folder shows the folder the item came from, as outside of the vault
            medium.parentPath = albumById[item.albumId]?.sourcePath ?: item.sourcePath.getParentPath()
            media.add(medium)
        }

        val mediaList = MediaFetcher(applicationContext).groupMedia(media, prefKey)
        // the viewer has to swipe in the order shown on screen
        val orderedIds = mediaList.filterIsInstance<Medium>().map { it.path.removePrefix(VAULT_PATH_PREFIX) }

        val viewType = currentViewType()
        val spanCount = if (viewType == VIEW_TYPE_LIST) 1 else config.mediaColumnCnt.coerceAtLeast(1)
        val layoutManager = MyGridLayoutManager(this, spanCount)
        binding.vaultGrid.layoutManager = layoutManager

        if (viewType == VIEW_TYPE_GRID) {
            addGridSpacing(spanCount, mediaList)
        }

        val inPickMode = isInPickMode()
        val showEmptyAlbumAdd = !inPickMode && !showAllMedia && albumId != null &&
            mediaList.isEmpty() && query.isEmpty() && config.filterMedia > 0
        binding.vaultEmptyPlaceholder.setText(if (albumId != null) org.fossify.commons.R.string.no_items_found else R.string.vault_empty)
        binding.vaultEmptyPlaceholder.beVisibleIf(mediaList.isEmpty())
        val adapter = MediaAdapter(
            activity = this,
            media = mediaList,
            listener = null,
            isAGetIntent = inPickMode,
            allowMultiplePicks = false,
            path = prefKey,
            recyclerView = binding.vaultGrid,
            isPickSourceMode = isPickSourceMode(),
            isVaultMode = true,
            vaultThumbnails = thumbnails,
            vaultActionCallback = { actionId, selectedPaths ->
                handleVaultSelectionAction(
                    actionId = actionId,
                    albumIds = emptySet(),
                    itemIds = selectedPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet()
                )
            },
            vaultSelectionActionCallback = { action, selectedPaths ->
                handleVaultBottomSelectionAction(
                    action = action,
                    albumIds = emptySet(),
                    itemIds = selectedPaths.map { it.removePrefix(VAULT_PATH_PREFIX) }.toSet()
                )
            },
            onSelectionActionStateChanged = { state ->
                selectionActionBarHelper?.updateState(state)
            }
        ) { clicked ->
            val medium = clicked as? Medium ?: return@MediaAdapter
            val itemId = medium.path.removePrefix(VAULT_PATH_PREFIX)
            when {
                isPickSourceMode() -> togglePickedSourceItem(itemId)
                isPickCoverMode() -> confirmPickCover(itemId)
                isPickDestinationMode() -> Unit
                else -> openViewer(itemId, orderedIds)
            }
        }
        if (isPickSourceMode()) {
            adapter.updatePickedSourcePaths(pickedSourceItemIds.mapTo(HashSet()) { "$VAULT_PATH_PREFIX$it" })
        }
        layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            // the column count can change while this adapter stays
            override fun getSpanSize(position: Int): Int {
                return if (adapter.isASectionTitle(position)) layoutManager.spanCount else 1
            }
        }
        binding.vaultGrid.adapter = adapter
        updatePickUi(showEmptyAlbumAdd = showEmptyAlbumAdd)
    }

    // a failed restore can leave an item listed that is not stored, which cannot be used as a cover
    private fun canBeListed(item: VaultItem) = !isPickCoverMode() || item.state == VaultItemState.STORED

    private fun VaultItem.toThumbnailRef() = VaultImageRef(
        id = id,
        isThumbnail = true,
        modified = modified,
        isGif = type == TYPE_GIFS
    )

    private fun openViewer(itemId: String, orderedIds: List<String>) {
        MediaThumbnailBoundsRegistry.register(this, binding.vaultGrid)
        reloadOnResume = true
        vault.dragSuppression.clear()
        sessionGuard.suppressNextLock()
        startActivity(
            Intent(this, VaultViewerActivity::class.java).apply {
                putStringArrayListExtra(VaultViewerActivity.EXTRA_ITEM_IDS, ArrayList(orderedIds))
                putExtra(VaultViewerActivity.EXTRA_INITIAL_ID, itemId)
            }
        )
    }

    private fun handleVaultBottomSelectionAction(action: SelectionAction, albumIds: Set<String>, itemIds: Set<String>) {
        val selection = VaultSelection(albumIds, itemIds)
        val count = albumIds.size + itemIds.size
        when (action) {
            SelectionAction.SHARE -> {
                if (albumIds.isEmpty()) {
                    shareItems(itemIds)
                }
            }
            SelectionAction.COPY -> startPickDestination(selection, isCopyOperation = true)
            SelectionAction.MOVE -> startPickDestination(selection, isCopyOperation = false)
            SelectionAction.DELETE -> {
                VaultDialogs.showDeleteConfirmationDialog(this, count) {
                    val busy = if (albumIds.isNotEmpty() || itemIds.size >= BULK_VAULT_DELETE) {
                        BusyOverlay(this, R.string.busy_deleting).apply { show() }
                    } else {
                        null
                    }
                    ensureBackgroundThread {
                        val deleted = vault.engine.delete(selection)
                        runOnUiThread {
                            busy?.dismiss()
                            if (deleted) {
                                finishSelectionMode()
                                loadContents()
                            } else {
                                toast(R.string.vault_locked_toast)
                            }
                        }
                    }
                }
            }
            SelectionAction.ADD_TO_SPACE, SelectionAction.REMOVE_FROM_SPACE -> Unit
        }
    }

    private fun handleVaultSelectionAction(actionId: Int, albumIds: Set<String>, itemIds: Set<String>) {
        val selection = VaultSelection(albumIds, itemIds)
        when (actionId) {
            R.id.cab_vault_retrieve -> startRetrieve(selection)
            R.id.cab_pin -> setAlbumsPinned(albumIds, isPinned = true)
            R.id.cab_unpin -> setAlbumsPinned(albumIds, isPinned = false)
            R.id.cab_select_photo -> {
                val albumId = albumIds.firstOrNull() ?: return
                startPickCoverForAlbum(albumId)
            }
            R.id.cab_use_default -> {
                val albumId = albumIds.firstOrNull() ?: return
                setAlbumCover(albumId, coverItemId = null)
            }
            R.id.cab_rename -> {
                val albumId = albumIds.firstOrNull()
                if (albumId != null && itemIds.isEmpty()) {
                    val album = contents.albums.firstOrNull { it.id == albumId } ?: return
                    askNewAlbumName(album)
                } else {
                    val firstId = itemIds.firstOrNull() ?: return
                    val item = contents.items.firstOrNull { it.id == firstId } ?: return
                    askNewName(item)
                }
            }
            R.id.cab_edit -> {
                val firstId = itemIds.firstOrNull() ?: return
                val item = contents.items.firstOrNull { it.id == firstId } ?: return
                if (item.type != TYPE_SVGS && item.type != TYPE_VIDEOS) {
                    openVaultEditor(item)
                }
            }
            R.id.cab_open_with -> {
                val firstId = itemIds.firstOrNull() ?: return
                val item = contents.items.firstOrNull { it.id == firstId } ?: return
                openWith(item)
            }
            R.id.cab_set_as -> {
                val firstId = itemIds.firstOrNull() ?: return
                val item = contents.items.firstOrNull { it.id == firstId } ?: return
                if (item.type != TYPE_VIDEOS) {
                    setAsItem(item)
                }
            }
            R.id.cab_properties -> {
                val albumId = albumIds.firstOrNull()
                if (albumId != null && itemIds.isEmpty()) {
                    val album = contents.albums.firstOrNull { it.id == albumId } ?: return
                    val subtreeIds = contents.albums.subtreesOf(setOf(album.id)).keys
                    val albumItems = contents.items.filter { it.albumId in subtreeIds }
                    VaultDialogs.showAlbumPropertiesDialog(this, album, albumItems)
                } else {
                    val firstId = itemIds.firstOrNull() ?: return
                    val item = contents.items.firstOrNull { it.id == firstId } ?: return
                    VaultDialogs.showItemPropertiesDialog(this, item)
                }
            }
        }
    }

    private fun finishSelectionMode() {
        (binding.vaultGrid.adapter as? MyRecyclerViewAdapter)?.finishActMode()
    }

    private fun shareItems(itemIds: Set<String>) {
        val selectedItems = contents.items.filter { it.id in itemIds }
        if (selectedItems.isEmpty()) {
            return
        }

        // more than this would revoke the first ones before the other app gets to read them
        if (selectedItems.size > VaultShares.MAX_SHARES) {
            val limit = VaultShares.MAX_SHARES
            toast(resources.getQuantityString(R.plurals.vault_share_limit, limit, limit))
            return
        }

        val uris = selectedItems.mapNotNull { item ->
            VaultShares.create(this, item)?.let { item to it }
        }
        if (uris.isEmpty()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val send = if (uris.size == 1) {
            val (item, uri) = uris.first()
            Intent(Intent.ACTION_SEND).apply {
                type = contentResolver.getType(uri) ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(item.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            val mimeTypes = uris.mapNotNull { contentResolver.getType(it.second) }.toSet()
            val mimeType = if (mimeTypes.size == 1) mimeTypes.first() else "*/*"
            val clipData = ClipData.newRawUri(uris.first().first.name, uris.first().second).apply {
                for (i in 1 until uris.size) {
                    addItem(ClipData.Item(uris[i].second))
                }
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris.map { it.second }))
                this.clipData = clipData
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        // the vault locks as soon as another app covers it, each share keeps its own access to the file
        startSharing(Intent.createChooser(send, null))
    }

    private fun startSharing(chooser: Intent) {
        startActivity(chooser)
        // only once the launch has worked. onStop, which locks the vault, cannot run before this method returns
        isSharing = true
    }

    private fun askNewName(item: VaultItem) {
        VaultDialogs.showNameDialog(this, org.fossify.commons.R.string.rename, item.name) { entered ->
            // keep the extension if it was left out, the file would be unusable without it outside the vault
            val extension = item.name.substringAfterLast('.', "")
            val newName = if (extension.isEmpty() || entered.endsWith(".$extension", ignoreCase = true)) {
                entered
            } else {
                "$entered.$extension"
            }
            if (newName != item.name) {
                renameItem(item.id, newName)
            }
        }
    }

    private fun renameItem(itemId: String, newName: String) {
        ensureBackgroundThread {
            val result = vault.engine.rename(itemId, newName)
            runOnUiThread {
                when (result) {
                    is VaultRenameResult.Renamed -> {
                        finishSelectionMode()
                        loadContents()
                    }
                    VaultRenameResult.NameTaken -> toast(R.string.vault_name_taken)
                    null -> toast(org.fossify.commons.R.string.unknown_error_occurred)
                }
            }
        }
    }

    private fun askNewAlbumName(album: VaultAlbum) {
        VaultDialogs.showNameDialog(this, org.fossify.commons.R.string.rename, album.name) { entered ->
            if (entered != album.name) {
                renameAlbum(album.id, entered)
            }
        }
    }

    private fun renameAlbum(albumId: String, newName: String) {
        ensureBackgroundThread {
            val result = vault.engine.renameAlbum(albumId, newName)
            runOnUiThread {
                when (result) {
                    is VaultAlbumRenameResult.Renamed -> {
                        finishSelectionMode()
                        loadContents()
                    }
                    VaultAlbumRenameResult.NameTaken -> toast(R.string.vault_name_taken)
                    null -> toast(org.fossify.commons.R.string.unknown_error_occurred)
                }
            }
        }
    }

    private fun saveAlbumOrder(orderedIds: List<String>) {
        if (orderedIds.isEmpty()) {
            return
        }
        val orderById = orderedIds.withIndex().associate { (index, id) -> id to index }
        val updatedAlbums = contents.albums.map { album ->
            orderById[album.id]?.let { album.copy(sortOrder = it) } ?: album
        }
        contents = VaultContents(updatedAlbums, contents.items)
        ensureBackgroundThread {
            vault.engine.reorderAlbums(orderedIds)
        }
    }

    private fun setAlbumsPinned(albumIds: Set<String>, isPinned: Boolean) {
        val updatedAlbums = contents.albums.map { album ->
            if (album.id in albumIds) album.copy(isPinned = isPinned) else album
        }
        contents = VaultContents(updatedAlbums, contents.items)
        ensureBackgroundThread {
            vault.engine.setAlbumsPinned(albumIds, isPinned)
        }

        // as outside of the vault, the selection closes and the list stays where it was scrolled to
        val scrollState = binding.vaultGrid.layoutManager?.onSaveInstanceState()
        renderContents()
        binding.vaultGrid.layoutManager?.onRestoreInstanceState(scrollState)
    }

    private fun openVaultEditor(item: VaultItem) {
        reloadOnResume = true
        sessionGuard.suppressNextLock()
        startActivity(
            Intent(this, VaultEditActivity::class.java).setData(vaultContentUri(this, item.id, item.name))
        )
    }

    private fun openWith(item: VaultItem) {
        val uri = VaultShares.create(this, item)
        if (uri == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val mimeType = contentResolver.getType(uri) ?: "*/*"
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            clipData = ClipData.newRawUri(item.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startSharing(Intent.createChooser(viewIntent, null))
        } catch (ignored: ActivityNotFoundException) {
            toast(org.fossify.commons.R.string.no_app_found)
        }
    }

    private fun setAsItem(item: VaultItem) {
        val uri = VaultShares.create(this, item)
        if (uri == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val mimeType = contentResolver.getType(uri) ?: "image/*"
        val attachIntent = Intent(Intent.ACTION_ATTACH_DATA).apply {
            setDataAndType(uri, mimeType)
            putExtra("mimeType", mimeType)
            clipData = ClipData.newRawUri(item.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startSharing(Intent.createChooser(attachIntent, getString(org.fossify.commons.R.string.set_as)))
        } catch (ignored: ActivityNotFoundException) {
            toast(org.fossify.commons.R.string.no_app_found)
        }
    }

    private fun startRetrieve(selection: VaultSelection) {
        FilePickerDialog(
            activity = this,
            currPath = internalStoragePath,
            pickFile = false,
            showHidden = false,
            showFAB = true,
            canAddShowHiddenButton = false
        ) { destinationPath ->
            val destination = File(destinationPath)
            val looseItems = contents.items.filter { it.id in selection.itemIds }
            val busy = retrieveOverlay(selection.albumIds.isNotEmpty(), looseItems)
            val resolver = vaultConflictResolver(conflictWaits, busy)

            if (busy == null) {
                toast(R.string.vault_retrieving)
            } else {
                busy.show()
            }
            ensureBackgroundThread {
                val report = vault.engine.retrieve(selection, destination, resolver)
                runOnUiThread {
                    busy?.dismiss()
                    if (report == null) {
                        toast(R.string.vault_locked_toast)
                        return@runOnUiThread
                    }
                    if (report.failures.isNotEmpty()) {
                        toast(getString(R.string.vault_retrieve_partial, report.moved, report.failures.size))
                    } else if (report.moved > 0 || report.notSynced == 0) {
                        toast(resources.getQuantityString(R.plurals.vault_retrieved_count, report.moved, report.moved))
                    }
                    if (report.notSynced > 0) {
                        val count = report.notSynced
                        val message = resources.getQuantityString(R.plurals.vault_retrieved_not_synced, count, count)
                        toast(message, Toast.LENGTH_LONG)
                    }
                    loadContents()
                }
            }
        }
    }

    private fun showSortingDialog() {
        val isDirectorySorting = isShowingAlbums()
        ChangeSortingDialog(this, isDirectorySorting, showFolderCheckbox = false, path = currentPrefKey()) {
            if (isDirectorySorting) {
                val currentLevelIds = albumsListedIn(currentAlbumId, visibleAlbumIds()).map { it.id }
                if (currentLevelIds.isNotEmpty()) {
                    val idSet = currentLevelIds.toSet()
                    val updatedAlbums = contents.albums.map { album ->
                        if (album.id in idSet) album.copy(sortOrder = -1) else album
                    }
                    contents = VaultContents(updatedAlbums, contents.items)
                    ensureBackgroundThread {
                        vault.engine.clearAlbumOrder(currentLevelIds)
                    }
                }
            }
            renderContents(isNewList = true)
        }
    }

    private fun showFilterDialog() {
        FilterMediaDialog(this) {
            renderContents(isNewList = true)
        }
    }

    private fun showGroupingDialog() {
        val allowGroupByFolder = showAllMedia || (currentAlbumId?.let(::isIncludeSubfoldersEnabled) == true)
        ChangeGroupingDialog(this, currentPrefKey(), allowGroupByFolder = allowGroupByFolder) {
            renderContents(isNewList = true)
        }
    }

    private fun showViewTypeDialog() {
        val albumId = currentAlbumId
        val showingFoldersView = isShowingAlbums()
        val wasIncludeSubfolders = albumId != null && isIncludeSubfoldersEnabled(albumId)
        val dialogPath = when {
            showAllMedia -> SHOW_ALL
            albumId == null -> VAULT_ROOT_PREF_KEY
            else -> "$VAULT_PATH_PREFIX$albumId"
        }
        val hasSubfolders = albumId != null && hasVisibleSubalbums(albumId)
        ChangeViewTypeDialog(
            activity = this,
            fromFoldersView = showingFoldersView,
            path = dialogPath,
            allowIncludeSubfolders = !showAllMedia && albumId != null && !isInPickMode(),
            customGroupDirectSubfolders = isGroupingDirectSubfolders(),
            customShowGroupDirectSubfolders = albumId == null && showingFoldersView,
            customHasSubdirectories = hasSubfolders,
            onCustomGroupDirectSubfolders = { setGroupingDirectSubfolders(it) }
        ) {
            val isIncludeSubfolders = albumId != null && isIncludeSubfoldersEnabled(albumId)
            val willShowFolders = isShowingAlbums()
            if (albumId != null && wasIncludeSubfolders != isIncludeSubfolders && showingFoldersView != willShowFolders) {
                screenTransition.play(isClosing = false, getProperBackgroundColor()) {
                    renderContents(isNewList = true)
                }
            } else {
                renderContents(isNewList = true)
            }
        }
    }

    private fun setupPickUi() {
        updatePickOverlayColors()
        pickConfirmStartPadding = binding.vaultPickConfirmFab.paddingStart
        pickConfirmEndPadding = binding.vaultPickConfirmFab.paddingEnd
        val baseMargin = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        ViewCompat.setOnApplyWindowInsetsListener(binding.vaultPickFabHolder) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
            if (lp != null) {
                lp.bottomMargin = baseMargin + bars.bottom
                lp.marginEnd = baseMargin + bars.right
                view.layoutParams = lp
            }
            insets
        }
        binding.vaultPickCancelFab.apply {
            setText(org.fossify.commons.R.string.cancel)
            setIconResource(org.fossify.commons.R.drawable.ic_cross_vector)
            setOnClickListener { cancelPickMode() }
        }
        binding.vaultPickConfirmFab.setOnClickListener {
            when {
                isPickSourceMode() -> confirmPickSource()
                isPickDestinationMode() -> confirmPickDestination()
                currentAlbumId != null -> startPickSourceForAlbum(currentAlbumId!!)
            }
        }
    }

    private fun updatePickOverlayColors() {
        val primaryColor = getProperPrimaryColor()
        val contrastColor = primaryColor.getContrastColor()
        val textColor = getProperTextColor()
        val backgroundColor = getProperBackgroundColor()
        val bannerSurfaceColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.08f)
        val bannerStrokeColor = ColorUtils.blendARGB(backgroundColor, primaryColor, 0.24f)
        val dockSurfaceColor = ColorUtils.blendARGB(backgroundColor, textColor, 0.08f)
        val cancelSurfaceColor = ColorUtils.blendARGB(dockSurfaceColor, textColor, 0.07f)
        binding.vaultPickHeaderHolder.setCardBackgroundColor(bannerSurfaceColor)
        binding.vaultPickHeaderHolder.strokeColor = bannerStrokeColor
        binding.vaultPickIcon.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(primaryColor.adjustAlpha(0.16f))
        }
        binding.vaultPickIcon.imageTintList = ColorStateList.valueOf(primaryColor)
        binding.vaultPickTitle.setTextColor(textColor)
        binding.vaultPickTargetPath.setTextColor(textColor)
        binding.vaultPickFabHolder.setCardBackgroundColor(dockSurfaceColor)
        binding.vaultPickFabHolder.strokeColor = textColor.adjustAlpha(0.14f)
        binding.vaultPickCancelFab.backgroundTintList = ColorStateList.valueOf(cancelSurfaceColor)
        binding.vaultPickCancelFab.setTextColor(textColor)
        binding.vaultPickCancelFab.iconTint = ColorStateList.valueOf(textColor)
        binding.vaultPickCancelFab.rippleColor = ColorStateList.valueOf(textColor.adjustAlpha(0.16f))
        binding.vaultPickConfirmFab.backgroundTintList = ColorStateList.valueOf(primaryColor)
        binding.vaultPickConfirmFab.setTextColor(contrastColor)
        binding.vaultPickConfirmFab.iconTint = ColorStateList.valueOf(contrastColor)
        binding.vaultPickConfirmFab.rippleColor = ColorStateList.valueOf(contrastColor.adjustAlpha(0.20f))
    }

    private fun updatePickUi(showEmptyAlbumAdd: Boolean) {
        when {
            isPickSourceMode() -> {
                val targetName = contents.albums.firstOrNull { it.id == pickSourceTargetAlbumId }?.name.orEmpty()
                binding.vaultPickIcon.setImageResource(R.drawable.ic_plus_vector)
                binding.vaultPickTitle.setText(R.string.pick_source_title)
                binding.vaultPickTargetPath.text = getString(R.string.pick_source_into_folder, targetName)
                binding.vaultPickHeaderHolder.beVisible()
                showPickConfirmAsOk()
                updatePickSourceConfirm()
                binding.vaultPickFabHolder.beVisible()
                ViewCompat.requestApplyInsets(binding.vaultPickFabHolder)
            }

            isPickCoverMode() -> {
                val targetName = contents.albums.firstOrNull { it.id == pickCoverTargetAlbumId }?.name.orEmpty()
                binding.vaultPickIcon.setImageResource(R.drawable.ic_files_vector)
                binding.vaultPickTitle.setText(org.fossify.commons.R.string.select_photo)
                binding.vaultPickTargetPath.text = targetName
                binding.vaultPickHeaderHolder.beVisible()
                binding.vaultPickCancelFab.beVisible()
                binding.vaultPickConfirmFab.beGone()
                binding.vaultPickFabHolder.beVisible()
                ViewCompat.requestApplyInsets(binding.vaultPickFabHolder)
            }

            isPickDestinationMode() -> {
                val isCopy = pickDestinationIsCopy
                binding.vaultPickIcon.setImageResource(
                    if (isCopy) org.fossify.commons.R.drawable.ic_copy_vector else org.fossify.commons.R.drawable.ic_move_vector
                )
                binding.vaultPickTitle.setText(
                    if (isCopy) R.string.copy_to_destination else R.string.move_to_destination
                )
                val currentAlbumName = currentAlbumId?.let { id ->
                    contents.albums.firstOrNull { it.id == id }?.name
                }
                binding.vaultPickTargetPath.text = currentAlbumName ?: getString(R.string.vault)
                binding.vaultPickHeaderHolder.beVisible()
                binding.vaultPickCancelFab.beVisible()
                binding.vaultPickConfirmFab.apply {
                    (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                        lp.marginStart = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
                        layoutParams = lp
                    }
                    setPaddingRelative(pickConfirmStartPadding, paddingTop, pickConfirmEndPadding, paddingBottom)
                    setText(if (isCopy) R.string.copy_here else R.string.move_here)
                    iconPadding = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
                    setIconResource(org.fossify.commons.R.drawable.ic_check_vector)
                    contentDescription = null
                    isEnabled = true
                    alpha = 1f
                    beVisible()
                }
                binding.vaultPickFabHolder.beVisible()
                ViewCompat.requestApplyInsets(binding.vaultPickFabHolder)
            }

            showEmptyAlbumAdd -> {
                binding.vaultPickHeaderHolder.beGone()
                binding.vaultPickCancelFab.beGone()
                binding.vaultPickConfirmFab.apply {
                    (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                        lp.marginStart = 0
                        layoutParams = lp
                    }
                    val pad = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.normal_margin)
                    setPaddingRelative(pad, paddingTop, pad, paddingBottom)
                    text = ""
                    iconPadding = 0
                    setIconResource(R.drawable.ic_plus_vector)
                    contentDescription = getString(R.string.pick_source_add_media)
                    isEnabled = true
                    alpha = 1f
                    beVisible()
                }
                binding.vaultPickFabHolder.beVisible()
                ViewCompat.requestApplyInsets(binding.vaultPickFabHolder)
            }

            else -> {
                binding.vaultPickHeaderHolder.beGone()
                binding.vaultPickFabHolder.beGone()
            }
        }
    }

    private fun showPickConfirmAsOk() {
        binding.vaultPickCancelFab.beVisible()
        binding.vaultPickConfirmFab.apply {
            (layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
                lp.marginStart = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
                layoutParams = lp
            }
            setPaddingRelative(pickConfirmStartPadding, paddingTop, pickConfirmEndPadding, paddingBottom)
            iconPadding = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
            setIconResource(org.fossify.commons.R.drawable.ic_check_vector)
            contentDescription = null
            beVisible()
        }
    }

    private fun updatePickSourceConfirm() {
        if (!isPickSourceMode()) {
            return
        }
        val count = pickedSourceItemIds.size
        binding.vaultPickConfirmFab.apply {
            text = if (count > 0) {
                "${getString(org.fossify.commons.R.string.ok)} ($count)"
            } else {
                getString(org.fossify.commons.R.string.ok)
            }
            isEnabled = count > 0
            alpha = if (isEnabled) 1f else 0.5f
        }
    }

    private fun togglePickedSourceItem(itemId: String) {
        if (!pickedSourceItemIds.remove(itemId)) {
            pickedSourceItemIds.add(itemId)
        }
        val paths = pickedSourceItemIds.mapTo(HashSet()) { "$VAULT_PATH_PREFIX$it" }
        when (val adapter = binding.vaultGrid.adapter) {
            is MediaAdapter -> adapter.updatePickedSourcePaths(paths)
            is DirectoryAdapter -> adapter.updatePickedSourcePaths(paths)
        }
        updatePickSourceConfirm()
    }

    private fun toggleSelectAllForPickSource() {
        if (!isPickSourceMode()) {
            return
        }
        val adapter = binding.vaultGrid.adapter as? MediaAdapter ?: return
        val itemIds = adapter.media.filterIsInstance<Medium>()
            .map { it.path.removePrefix(VAULT_PATH_PREFIX) }
        if (itemIds.isEmpty()) {
            return
        }
        val allSelected = itemIds.all { it in pickedSourceItemIds }
        if (allSelected) {
            pickedSourceItemIds.removeAll(itemIds.toSet())
        } else {
            pickedSourceItemIds.addAll(itemIds)
        }
        adapter.updatePickedSourcePaths(pickedSourceItemIds.mapTo(HashSet()) { "$VAULT_PATH_PREFIX$it" })
        updatePickSourceConfirm()
    }

    private fun startPickSourceForAlbum(targetAlbumId: String) {
        finishSelectionMode()
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        pickModeSavedAlbumId = currentAlbumId
        pickModeSavedShowAll = showAllMedia
        pickSourceTargetAlbumId = targetAlbumId
        pickCoverTargetAlbumId = null
        pickDestinationSelection = null
        pickedSourceItemIds.clear()
        navigate(isClosing = false) {
            showAllMedia = false
            currentAlbumId = null
        }
    }

    private fun startPickCoverForAlbum(targetAlbumId: String) {
        finishSelectionMode()
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        pickModeSavedAlbumId = currentAlbumId
        pickModeSavedShowAll = showAllMedia
        pickSourceTargetAlbumId = null
        pickCoverTargetAlbumId = targetAlbumId
        pickDestinationSelection = null
        pickedSourceItemIds.clear()
        navigate(isClosing = false) {
            showAllMedia = false
            currentAlbumId = targetAlbumId
        }
    }

    private fun startPickDestination(selection: VaultSelection, isCopyOperation: Boolean) {
        finishSelectionMode()
        if (binding.vaultMenu.isSearchOpen) {
            binding.vaultMenu.closeSearch()
        }
        pickModeSavedAlbumId = currentAlbumId
        pickModeSavedShowAll = showAllMedia
        pickSourceTargetAlbumId = null
        pickCoverTargetAlbumId = null
        pickDestinationSelection = selection
        pickDestinationIsCopy = isCopyOperation
        pickedSourceItemIds.clear()
        navigate(isClosing = false) {
            showAllMedia = false
            currentAlbumId = null
        }
    }

    private fun cancelPickMode() {
        val savedAlbumId = pickModeSavedAlbumId
        val savedShowAll = pickModeSavedShowAll
        resetPickMode()
        navigate(isClosing = true) {
            showAllMedia = savedShowAll
            currentAlbumId = savedAlbumId
        }
    }

    private fun resetPickMode() {
        pickSourceTargetAlbumId = null
        pickCoverTargetAlbumId = null
        pickDestinationSelection = null
        pickDestinationIsCopy = false
        pickModeSavedAlbumId = null
        pickModeSavedShowAll = false
        pickedSourceItemIds.clear()
    }

    private fun confirmPickCover(itemId: String) {
        val targetAlbumId = pickCoverTargetAlbumId ?: return
        val savedAlbumId = pickModeSavedAlbumId
        val savedShowAll = pickModeSavedShowAll
        resetPickMode()
        navigate(isClosing = true) {
            showAllMedia = savedShowAll
            currentAlbumId = savedAlbumId
        }
        ensureBackgroundThread {
            val isCoverSet = vault.engine.setAlbumCover(targetAlbumId, itemId)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (!isCoverSet) {
                        toast(R.string.vault_cover_failed, Toast.LENGTH_LONG)
                    }
                    loadContents()
                }
            }
        }
    }

    private fun setAlbumCover(albumId: String, coverItemId: String?) {
        finishSelectionMode()
        ensureBackgroundThread {
            vault.engine.setAlbumCover(albumId, coverItemId)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    loadContents()
                }
            }
        }
    }

    private fun confirmPickSource() {
        val targetAlbumId = pickSourceTargetAlbumId ?: return
        val pickedIds = ArrayList(pickedSourceItemIds)
        if (pickedIds.isEmpty()) {
            return
        }
        val itemsToTransfer = pickedIds.filter { id ->
            contents.items.firstOrNull { it.id == id }?.albumId != targetAlbumId
        }
        val savedAlbumId = pickModeSavedAlbumId
        val savedShowAll = pickModeSavedShowAll
        resetPickMode()
        navigate(isClosing = true) {
            showAllMedia = savedShowAll
            currentAlbumId = savedAlbumId
        }
        if (itemsToTransfer.isEmpty()) {
            toast(org.fossify.commons.R.string.source_and_destination_same)
            return
        }
        PickSourceActionDialog(
            activity = this,
            itemCount = itemsToTransfer.size,
            secure = true,
            onAction = { isCopyOperation ->
                executeInternalCopyMove(
                    selection = VaultSelection(itemIds = itemsToTransfer.toSet()),
                    destinationAlbumId = targetAlbumId,
                    isCopyOperation = isCopyOperation
                )
            },
            onCancel = {}
        )
    }

    private fun confirmPickDestination(destinationAlbumId: String? = currentAlbumId) {
        val selection = pickDestinationSelection ?: return
        val isCopy = pickDestinationIsCopy
        if (destinationAlbumId != null && selection.albumIds.isNotEmpty()) {
            val byId = contents.albums.associateBy { it.id }
            val ancestors = generateSequence(byId[destinationAlbumId]) { byId[it.parentId] }.mapTo(HashSet()) { it.id }
            if (selection.albumIds.any { it in ancestors }) {
                toast(org.fossify.commons.R.string.source_and_destination_same)
                return
            }
        }
        val anyAlbumTransfer = selection.albumIds.any { id ->
            val album = contents.albums.firstOrNull { it.id == id } ?: return@any false
            isCopy || album.parentId != destinationAlbumId
        }
        val anyItemTransfer = selection.itemIds.any { id ->
            val item = contents.items.firstOrNull { it.id == id } ?: return@any false
            item.albumId != destinationAlbumId
        }
        if (!anyAlbumTransfer && !anyItemTransfer) {
            toast(org.fossify.commons.R.string.source_and_destination_same)
            return
        }
        val savedAlbumId = pickModeSavedAlbumId
        val savedShowAll = pickModeSavedShowAll
        resetPickMode()
        navigate(isClosing = true) {
            showAllMedia = savedShowAll
            currentAlbumId = savedAlbumId
        }
        executeInternalCopyMove(selection, destinationAlbumId, isCopy)
    }

    private fun executeInternalCopyMove(
        selection: VaultSelection,
        destinationAlbumId: String?,
        isCopyOperation: Boolean
    ) {
        val selectedSizes = contents.items.filter { it.id in selection.itemIds }.map { it.size }
        val showBusy = selection.albumIds.isNotEmpty() || isBulkOperation(selectedSizes)
        val busy = if (showBusy) {
            BusyOverlay(this, if (isCopyOperation) R.string.busy_copying else R.string.busy_moving).apply { show() }
        } else {
            null
        }
        val resolver = vaultConflictResolver(conflictWaits, busy)
        ensureBackgroundThread {
            var report: VaultInternalTransferReport? = null
            var failed = false
            try {
                report = vault.engine.copyOrMove(selection, destinationAlbumId, isCopyOperation, resolver)
            } catch (_: Exception) {
                failed = true
            } finally {
                runOnUiThread {
                    busy?.dismiss()
                }
            }
            runOnUiThread {
                if (failed) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    loadContents()
                    return@runOnUiThread
                }
                if (report == null) {
                    toast(R.string.vault_locked_toast)
                    return@runOnUiThread
                }
                when {
                    report.transferred == 0 && report.skipped == 0 && report.failed == 0 && report.sameLocation > 0 ->
                        toast(org.fossify.commons.R.string.source_and_destination_same)
                    report.failed > 0 ->
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    report.transferred > 0 ->
                        toast(if (isCopyOperation) org.fossify.commons.R.string.copying_success else org.fossify.commons.R.string.moving_success)
                }
                loadContents()
            }
        }
    }

    private fun createNewAlbum() {
        val parentId = currentAlbumId
        VaultDialogs.showNameDialog(this, org.fossify.commons.R.string.create_new_folder, "") { entered ->
            ensureBackgroundThread {
                val result = vault.engine.createAlbum(parentId, entered)
                runOnUiThread {
                    when (result) {
                        is VaultAlbumCreateResult.Created -> loadContents()
                        VaultAlbumCreateResult.NameTaken -> toast(R.string.vault_name_taken)
                        null -> toast(org.fossify.commons.R.string.unknown_error_occurred)
                    }
                }
            }
        }
    }

    private fun toggleFilenameVisibility() {
        config.displayFileNames = !config.displayFileNames
        (binding.vaultGrid.adapter as? MediaAdapter)?.updateDisplayFilenames(config.displayFileNames)
    }

    private fun cycleColumnCount() {
        val showingAlbums = isShowingAlbums()
        if (showingAlbums) {
            val next = if (config.dirColumnCnt >= 5) 2 else config.dirColumnCnt + 1
            config.dirColumnCnt = next
        } else {
            val next = if (config.mediaColumnCnt >= 6) 2 else config.mediaColumnCnt + 1
            config.mediaColumnCnt = next
        }

        // same as outside of the vault: the adapter stays, so the thumbnails move into place
        val spanCount = if (showingAlbums) config.dirColumnCnt else config.mediaColumnCnt
        (binding.vaultGrid.layoutManager as MyGridLayoutManager).spanCount = spanCount
        val adapter = binding.vaultGrid.adapter ?: return
        if (adapter is MediaAdapter) {
            gridSpacing?.let { binding.vaultGrid.removeItemDecoration(it) }
            addGridSpacing(spanCount, adapter.media)
        }
        adapter.notifyItemRangeChanged(0, adapter.itemCount)
    }

    private fun addGridSpacing(spanCount: Int, items: ArrayList<ThumbnailItem>) {
        gridSpacing = GridSpacingItemDecoration(
            spanCount = spanCount,
            spacing = config.thumbnailSpacing,
            // the vault only scrolls vertically
            isScrollingHorizontally = false,
            addSideSpacing = config.fileRoundedCorners,
            items = items,
            useGridPosition = items.firstOrNull() is ThumbnailSection
        ).also { binding.vaultGrid.addItemDecoration(it) }
    }

    private fun sortItems(items: List<VaultItem>, prefKey: String): List<VaultItem> {
        var sorting = config.getFolderSorting(prefKey)
        // vault paths are random ids, so sorting by path goes by name instead
        if (sorting and SORT_BY_PATH != 0) {
            sorting = sorting or SORT_BY_NAME
        }

        val itemById = items.associateBy { it.id }
        val media = items.mapTo(ArrayList()) { it.toMedium(it.id) }
        MediaFetcher(applicationContext).sortMedia(media, sorting)
        return media.map { itemById.getValue(it.path) }
    }

    private fun VaultItem.toMedium(vaultPath: String): Medium {
        return Medium(
            id = null,
            name = name,
            path = vaultPath,
            parentPath = albumId?.let { "$VAULT_PATH_PREFIX$it" } ?: VAULT_ROOT_PREF_KEY,
            modified = modified,
            taken = taken,
            size = size,
            type = type,
            videoDuration = videoDuration,
            isFavorite = false,
            deletedTS = 0L,
            mediaStoreId = 0L
        )
    }
}
