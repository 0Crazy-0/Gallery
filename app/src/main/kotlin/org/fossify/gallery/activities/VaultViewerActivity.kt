package org.fossify.gallery.activities

import android.content.ClipData
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.children
import androidx.viewpager.widget.PagerAdapter
import androidx.viewpager.widget.ViewPager
import com.google.android.material.appbar.AppBarLayout
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateBrightness
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityMediumBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.hideSystemUI
import org.fossify.gallery.extensions.showSystemUI
import org.fossify.gallery.extensions.finishWithoutTransition
import org.fossify.gallery.helpers.BOTTOM_ACTION_CHANGE_ORIENTATION
import org.fossify.gallery.helpers.BOTTOM_ACTION_DELETE
import org.fossify.gallery.helpers.BOTTOM_ACTION_EDIT
import org.fossify.gallery.helpers.BOTTOM_ACTION_PROPERTIES
import org.fossify.gallery.helpers.BOTTOM_ACTION_ROTATE
import org.fossify.gallery.helpers.BOTTOM_ACTION_SHARE
import org.fossify.gallery.helpers.ColorModeHelper
import org.fossify.gallery.helpers.HIDE_SYSTEM_UI_DELAY
import org.fossify.gallery.helpers.MediaDragDismissHelper
import org.fossify.gallery.helpers.MediaDragDismissTarget
import org.fossify.gallery.helpers.MediaThumbnailBoundsRegistry
import org.fossify.gallery.helpers.OverflowPopupHelper
import org.fossify.gallery.helpers.ROTATE_BY_DEVICE_ROTATION
import org.fossify.gallery.helpers.ROTATE_BY_SYSTEM_SETTING
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.vault.Vault
import org.fossify.gallery.vault.VaultConflictWaits
import org.fossify.gallery.vault.VaultDialogs
import org.fossify.gallery.vault.VaultItem
import org.fossify.gallery.vault.VaultPhotoPage
import org.fossify.gallery.vault.VaultRenameResult
import org.fossify.gallery.vault.VaultSelection
import org.fossify.gallery.vault.VaultSessionGuard
import org.fossify.gallery.vault.VaultShares
import org.fossify.gallery.vault.VaultVideoPage
import org.fossify.gallery.vault.VaultViewerPage
import org.fossify.gallery.vault.retrieveOverlay
import org.fossify.gallery.vault.vaultConflictResolver
import org.fossify.gallery.vault.vaultContentUri
import java.io.File

/** The counterpart of ViewPagerActivity for vault items, built on the same layouts. */
class VaultViewerActivity : BaseViewerActivity() {
    companion object {
        const val EXTRA_ITEM_IDS = "vault_item_ids"
        const val EXTRA_INITIAL_ID = "vault_initial_id"
    }

    private val binding by viewBinding(ActivityMediumBinding::inflate)

    override val contentHolder: View
        get() = binding.fragmentHolder

    override val appBarLayout: AppBarLayout
        get() = binding.mediumViewerAppbar

    private lateinit var vault: Vault
    private lateinit var sessionGuard: VaultSessionGuard

    private val items = ArrayList<VaultItem>()
    private val orderedIds = ArrayList<String>()
    private val pages = HashSet<VaultViewerPage>()
    private var activePage: VaultViewerPage? = null
    var isFullScreen = false
        private set
    private var isOrientationLocked = false
    private var originalBrightness: Float? = null
    private var editedId: String? = null
    private var isSharing = false
    private var overflowPopupHelper: OverflowPopupHelper? = null
    private var dragDismissHelper: MediaDragDismissHelper? = null
    private var isFinishingByDrag = false
    private val conflictWaits = VaultConflictWaits()

    private val editLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val savedId = result.data?.getStringExtra(VaultEditActivity.EXTRA_SAVED_ID)
        if (result.resultCode == RESULT_OK && savedId != null) {
            if (savedId !in orderedIds) {
                orderedIds.add(orderedIds.indexOf(editedId) + 1, savedId)
            }
            loadItems(savedId)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = Vault.getInstance(this)
        sessionGuard = VaultSessionGuard(this, lockOnFinish = false) {
            if (isSharing) {
                vault.lockedBySharing = true
            }
            releasePages()
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }
        sessionGuard.attach()
        if (!vault.session.isUnlocked) {
            finish()
            return
        }

        setContentView(binding.root)
        setupEdgeToEdge(padBottomSystem = listOf(binding.bottomActions.bottomActionsWrapper))
        window.decorView.setBackgroundColor(getProperBackgroundColor())
        setupDragDismiss()

        setupToolbar()
        binding.viewPager.addOnPageChangeListener(object : ViewPager.SimpleOnPageChangeListener() {
            override fun onPageSelected(position: Int) = updateChrome()
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = closeViewer()
        })

        orderedIds.addAll(intent.getStringArrayListExtra(EXTRA_ITEM_IDS).orEmpty())
        loadItems(intent.getStringExtra(EXTRA_INITIAL_ID))

        if (config.hideSystemUI) {
            binding.viewPager.onGlobalLayout {
                Handler(Looper.getMainLooper()).postDelayed({ toggleFullScreen() }, HIDE_SYSTEM_UI_DELAY)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        sessionGuard.onStart()
        if (!vault.session.isUnlocked) {
            releasePages()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        // if the share sheet was dismissed we never left the vault
        isSharing = false
        if (!isFinishing && !isDestroyed && vault.session.isUnlocked) {
            vault.dragSuppression.onViewerResumed(this)
        }
        dragDismissHelper?.updateBackdropColor(getBackdropColor())
        originalBrightness = window.updateBrightness(config.maxBrightness, originalBrightness)
        if (!isOrientationLocked) {
            if (config.screenRotation == ROTATE_BY_DEVICE_ROTATION) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR
            } else if (config.screenRotation == ROTATE_BY_SYSTEM_SETTING) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        updateChrome()
    }

    override fun onPause() {
        vault.dragSuppression.onViewerPaused(this)
        super.onPause()
    }

    override fun onStop() {
        (activePage as? VaultVideoPage)?.stop()
        super.onStop()
        sessionGuard.onStop()
    }

    override fun onDestroy() {
        vault.dragSuppression.onViewerDestroyed(this)
        dragDismissHelper?.cancelAnimations()
        dragDismissHelper = null
        binding.viewPagerDragContainer.dragDismissHelper = null
        conflictWaits.close()
        releasePages()
        sessionGuard.onDestroy()
        ColorModeHelper.resetColorMode(this)
        super.onDestroy()
    }

    override fun finish() {
        vault.dragSuppression.onViewerPaused(this)
        if (!isFinishingByDrag) {
            dragDismissHelper?.disableWindowTranslucency()
        }
        super.finish()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dragDismissHelper?.cancelAnimations()
        overflowPopupHelper?.hideImmediately()
        pages.forEach { it.onConfigurationChanged() }
    }

    private fun getBackdropColor(): Int {
        return if (config.blackBackground) Color.BLACK else getProperBackgroundColor()
    }

    private fun setupDragDismiss() {
        val helper = MediaDragDismissHelper(
            activity = this,
            rootContainer = binding.fragmentHolder,
            dragContainer = binding.viewPagerDragContainer,
            viewPager = binding.viewPager,
            chromeViews = listOf(binding.mediumViewerAppbar, binding.topShadow, binding.bottomActions.root),
            targetProvider = { activePage as? MediaDragDismissTarget },
            dismissTargetProvider = {
                currentItem()?.let { item ->
                    MediaThumbnailBoundsRegistry.getTargetIn(
                        container = binding.viewPagerDragContainer,
                        excludedActivity = this,
                        mediaKey = "vault/${item.id}"
                    )
                }
            },
            allowDownDrag = { config.allowDownGesture },
            allowUpShare = { currentItem() != null },
            onDismiss = {
                sessionGuard.suppressNextLock()
                isFinishingByDrag = true
                finishWithoutTransition()
            },
            onShare = {
                currentItem()?.let(::shareItem)
            },
            onTranslucencyChanged = { translucent ->
                vault.dragSuppression.onTranslucencyChanged(this, translucent)
            }
        )
        helper.updateBackdropColor(getBackdropColor())
        dragDismissHelper = helper
        binding.viewPagerDragContainer.dragDismissHelper = helper
    }

    fun toggleFullScreen() {
        if (isFinishing || isDestroyed) {
            return
        }

        isFullScreen = !isFullScreen
        if (isFullScreen) hideSystemUI() else showSystemUI()
        pages.forEach { it.onFullScreenChanged(isFullScreen) }

        val alpha = if (isFullScreen) 0f else 1f
        binding.topShadow.animate().alpha(alpha).start()
        binding.bottomActions.root.animate().alpha(alpha).withStartAction {
            binding.bottomActions.root.beVisibleIf(config.bottomActions)
        }.withEndAction {
            binding.bottomActions.root.beVisibleIf(config.bottomActions && !isFullScreen)
        }.start()
        binding.mediumViewerAppbar.animate().alpha(alpha).withStartAction {
            binding.mediumViewerAppbar.beVisible()
        }.withEndAction {
            binding.mediumViewerAppbar.beVisibleIf(!isFullScreen)
        }.start()
    }

    fun goToItem(offset: Int) {
        binding.viewPager.setCurrentItem(binding.viewPager.currentItem + offset, false)
    }

    fun closeViewer() {
        // going back to the vault must not lock it
        sessionGuard.suppressNextLock()
        finish()
    }

    private fun setupToolbar() {
        binding.mediumViewerToolbar.apply {
            menu.clear()
            inflateMenu(R.menu.menu_vault_viewer)
            setTitleTextColor(Color.WHITE)
            overflowIcon = resources.getColoredDrawableWithColor(
                org.fossify.commons.R.drawable.ic_three_dots_vector,
                Color.WHITE
            )
            navigationIcon = resources.getColoredDrawableWithColor(
                org.fossify.commons.R.drawable.ic_arrow_left_vector,
                Color.WHITE
            )
            setNavigationOnClickListener { closeViewer() }
            setOnMenuItemClickListener { menuItem ->
                val item = currentItem() ?: return@setOnMenuItemClickListener true
                when (menuItem.itemId) {
                    R.id.menu_vault_share -> shareItem(item)
                    R.id.menu_vault_edit -> openVaultEditor(item)
                    R.id.menu_vault_rename -> askNewName(item)
                    R.id.menu_vault_rotate -> activePage?.rotate(90)
                    R.id.menu_vault_retrieve -> retrieveCurrentItem(item)
                    R.id.menu_vault_delete -> deleteCurrentItem(item)
                    R.id.menu_vault_properties -> VaultDialogs.showItemPropertiesDialog(this@VaultViewerActivity, item)
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
        }
        overflowPopupHelper = OverflowPopupHelper(this).also {
            it.attachToToolbar(binding.mediumViewerToolbar, forceDarkSurface = true)
        }
        updateMenuItemColors(binding.mediumViewerToolbar.menu, forceWhiteIcons = true)
    }

    /** Title, bottom actions and menu for the item on screen. An action shown at the bottom leaves the menu. */
    private fun updateChrome() {
        val item = currentItem() ?: return
        binding.mediumViewerToolbar.title = item.name

        val actions = if (config.bottomActions) config.visibleBottomActions else 0
        val canEdit = item.type != TYPE_SVGS && item.type != TYPE_VIDEOS
        val canRotate = item.type == TYPE_IMAGES

        binding.bottomActions.apply {
            root.beVisibleIf(config.bottomActions && !isFullScreen)
            bottomActionsWrapper.children.forEach { it.beGone() }
            bottomShare.beVisibleIf(actions and BOTTOM_ACTION_SHARE != 0)
            bottomEdit.beVisibleIf(canEdit && actions and BOTTOM_ACTION_EDIT != 0)
            bottomDelete.beVisibleIf(actions and BOTTOM_ACTION_DELETE != 0)
            bottomRotate.beVisibleIf(canRotate && actions and BOTTOM_ACTION_ROTATE != 0)
            bottomProperties.beVisibleIf(actions and BOTTOM_ACTION_PROPERTIES != 0)
            bottomChangeOrientation.beVisibleIf(actions and BOTTOM_ACTION_CHANGE_ORIENTATION != 0)
            bottomChangeOrientation.setImageResource(orientationIcon())

            bottomShare.setOnClickListener { currentItem()?.let(::shareItem) }
            bottomEdit.setOnClickListener { currentItem()?.let(::openVaultEditor) }
            bottomDelete.setOnClickListener { currentItem()?.let(::deleteCurrentItem) }
            bottomRotate.setOnClickListener { activePage?.rotate(90) }
            bottomProperties.setOnClickListener {
                currentItem()?.let { VaultDialogs.showItemPropertiesDialog(this@VaultViewerActivity, it) }
            }
            bottomChangeOrientation.setOnClickListener { cycleOrientation() }
        }

        binding.mediumViewerToolbar.menu.apply {
            findItem(R.id.menu_vault_share).isVisible = actions and BOTTOM_ACTION_SHARE == 0
            findItem(R.id.menu_vault_edit).isVisible = canEdit && actions and BOTTOM_ACTION_EDIT == 0
            findItem(R.id.menu_vault_rotate).isVisible = canRotate && actions and BOTTOM_ACTION_ROTATE == 0
            findItem(R.id.menu_vault_delete).isVisible = actions and BOTTOM_ACTION_DELETE == 0
            findItem(R.id.menu_vault_properties).isVisible = actions and BOTTOM_ACTION_PROPERTIES == 0
        }
    }

    private fun cycleOrientation() {
        requestedOrientation = when (requestedOrientation) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            else -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        isOrientationLocked = requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        updateChrome()
    }

    private fun orientationIcon() = when {
        !isOrientationLocked -> org.fossify.commons.R.drawable.ic_orientation_auto_vector
        requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT ->
            org.fossify.commons.R.drawable.ic_orientation_portrait_vector

        else -> org.fossify.commons.R.drawable.ic_orientation_landscape_vector
    }

    private fun shareItem(item: VaultItem) {
        val uri = VaultShares.create(this, item)
        if (uri == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        val send = Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(item.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // the vault locks as soon as another app covers it, the share keeps its own access to the file
        isSharing = true
        startActivity(Intent.createChooser(send, null))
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
                        val index = items.indexOfFirst { it.id == itemId }
                        if (index != -1) {
                            items[index] = result.item
                            binding.viewPager.adapter?.notifyDataSetChanged()
                            updateChrome()
                        }
                    }

                    VaultRenameResult.NameTaken -> toast(R.string.vault_name_taken)
                    null -> toast(org.fossify.commons.R.string.unknown_error_occurred)
                }
            }
        }
    }

    private fun openVaultEditor(item: VaultItem) {
        if (item.type == TYPE_VIDEOS || item.type == TYPE_SVGS) {
            return
        }
        editedId = item.id
        sessionGuard.suppressNextLock()
        editLauncher.launch(
            Intent(this, VaultEditActivity::class.java).setData(vaultContentUri(this, item.id, item.name))
        )
    }

    private fun loadItems(targetId: String?) {
        ensureBackgroundThread {
            val loaded = vault.engine.contents()
            runOnUiThread {
                if (isDestroyed) {
                    return@runOnUiThread
                }

                if (loaded == null) {
                    finish()
                    return@runOnUiThread
                }

                if (orderedIds.isEmpty()) {
                    loaded.items.mapTo(orderedIds) { it.id }
                }
                val byId = loaded.items.associateBy { it.id }
                items.clear()
                orderedIds.mapNotNullTo(items) { byId[it] }
                if (items.isEmpty()) {
                    closeViewer()
                    return@runOnUiThread
                }

                binding.viewPager.adapter = VaultPagerAdapter()
                binding.viewPager.setCurrentItem(items.indexOfFirst { it.id == targetId }.coerceAtLeast(0), false)
                updateChrome()
            }
        }
    }

    private fun currentItem(): VaultItem? = items.getOrNull(binding.viewPager.currentItem)

    private fun releasePages() {
        pages.forEach { it.release() }
        pages.clear()
        activePage = null
    }

    private fun retrieveCurrentItem(item: VaultItem) {
        FilePickerDialog(
            activity = this,
            currPath = internalStoragePath,
            pickFile = false,
            showHidden = false,
            showFAB = true,
            canAddShowHiddenButton = false
        ) { destinationPath ->
            val destination = File(destinationPath)
            val busy = retrieveOverlay(includesAlbums = false, looseItems = listOf(item))
            val resolver = vaultConflictResolver(conflictWaits, busy)

            if (busy == null) {
                toast(R.string.vault_retrieving)
            } else {
                busy.show()
            }
            ensureBackgroundThread {
                val report = vault.engine.retrieve(VaultSelection(itemIds = setOf(item.id)), destination, resolver)
                runOnUiThread {
                    busy?.dismiss()
                    if (report == null) {
                        toast(R.string.vault_locked_toast)
                        finish()
                        return@runOnUiThread
                    }
                    if (report.moved > 0) {
                        toast(resources.getQuantityString(R.plurals.vault_retrieved_count, report.moved, report.moved))
                        removeItem(item.id)
                    } else if (report.failures.isNotEmpty()) {
                        toast(getString(R.string.vault_retrieve_partial, report.moved, report.failures.size))
                    } else if (report.notSynced > 0) {
                        val count = report.notSynced
                        val message = resources.getQuantityString(R.plurals.vault_retrieved_not_synced, count, count)
                        toast(message, Toast.LENGTH_LONG)
                    }
                }
            }
        }
    }

    private fun deleteCurrentItem(item: VaultItem) {
        VaultDialogs.showDeleteConfirmationDialog(this, count = 1) {
            ensureBackgroundThread {
                val deleted = vault.engine.delete(VaultSelection(itemIds = setOf(item.id)))
                runOnUiThread {
                    if (!deleted) {
                        toast(R.string.vault_locked_toast)
                        finish()
                        return@runOnUiThread
                    }
                    removeItem(item.id)
                }
            }
        }
    }

    private fun removeItem(itemId: String) {
        val index = items.indexOfFirst { it.id == itemId }
        if (index == -1) {
            return
        }
        items.removeAt(index)
        orderedIds.remove(itemId)
        if (items.isEmpty()) {
            closeViewer()
            return
        }
        binding.viewPager.adapter?.notifyDataSetChanged()
        updateChrome()
    }

    private inner class VaultPagerAdapter : PagerAdapter() {
        override fun getCount() = items.size

        override fun instantiateItem(container: ViewGroup, position: Int): Any {
            val item = items[position]
            val page = if (item.type == TYPE_VIDEOS) {
                VaultVideoPage(this@VaultViewerActivity, item, container)
            } else {
                VaultPhotoPage(this@VaultViewerActivity, item, container)
            }
            pages.add(page)
            container.addView(page.view)
            return page
        }

        override fun destroyItem(container: ViewGroup, position: Int, `object`: Any) {
            val page = `object` as VaultViewerPage
            if (activePage === page) {
                activePage = null
            }
            page.release()
            pages.remove(page)
            container.removeView(page.view)
        }

        override fun setPrimaryItem(container: ViewGroup, position: Int, `object`: Any) {
            val page = `object` as VaultViewerPage
            if (activePage !== page) {
                activePage?.deactivate()
                activePage = page
                page.activate()
            }
        }

        override fun isViewFromObject(view: View, `object`: Any) = view === (`object` as VaultViewerPage).view

        // pages are rebuilt after an item is removed
        override fun getItemPosition(`object`: Any) = POSITION_NONE
    }
}
