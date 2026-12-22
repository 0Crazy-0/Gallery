package org.fossify.gallery.activities

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.davemorrissey.labs.subscaleview.DecoderFactory
import com.davemorrissey.labs.subscaleview.ImageDecoder
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.getColoredDrawableWithColor
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivityVaultViewerBinding
import org.fossify.gallery.databinding.ItemVaultPhotoBinding
import org.fossify.gallery.databinding.ItemVaultVideoBinding
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import org.fossify.gallery.vault.Vault
import org.fossify.gallery.vault.VaultConflictResolution
import org.fossify.gallery.vault.VaultConflictResolver
import org.fossify.gallery.vault.VaultDialogs
import org.fossify.gallery.vault.VaultImageDecoder
import org.fossify.gallery.vault.VaultImageRef
import org.fossify.gallery.vault.VaultItem
import org.fossify.gallery.vault.VaultSelection
import org.fossify.gallery.vault.VaultSessionGuard
import org.fossify.gallery.vault.VaultVideoDataSource
import org.fossify.gallery.vault.vaultMediaUri
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class VaultViewerActivity : SimpleActivity() {
    companion object {
        const val EXTRA_ITEM_IDS = "vault_item_ids"
        const val EXTRA_INITIAL_ID = "vault_initial_id"
        private const val VIEW_TYPE_PHOTO = 0
        private const val VIEW_TYPE_VIDEO = 1
    }

    private val binding by viewBinding(ActivityVaultViewerBinding::inflate)
    private lateinit var vault: Vault
    private lateinit var sessionGuard: VaultSessionGuard

    private val items = ArrayList<VaultItem>()
    private var activePlayer: ExoPlayer? = null
    private var activeVideoHolder: VideoViewHolder? = null
    private var chromeVisible = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vault = Vault.getInstance(this)
        if (!vault.session.isUnlocked) {
            finish()
            return
        }

        sessionGuard = VaultSessionGuard(this, lockOnFinish = false) {
            releasePlayer()
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }
        sessionGuard.attach()
        setContentView(binding.root)

        setupToolbar()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                sessionGuard.suppressNextLock()
                finish()
            }
        })
        loadItems()
    }

    override fun onStart() {
        super.onStart()
        sessionGuard.onStart()
        if (!vault.session.isUnlocked) {
            releasePlayer()
            finish()
        }
    }

    override fun onStop() {
        releasePlayer()
        super.onStop()
        sessionGuard.onStop()
    }

    override fun onDestroy() {
        releasePlayer()
        sessionGuard.onDestroy()
        super.onDestroy()
    }

    private fun setupToolbar() {
        binding.vaultViewerToolbar.apply {
            setTitleTextColor(Color.WHITE)
            overflowIcon = resources.getColoredDrawableWithColor(
                org.fossify.commons.R.drawable.ic_three_dots_vector,
                Color.WHITE
            )
            navigationIcon = resources.getColoredDrawableWithColor(
                org.fossify.commons.R.drawable.ic_arrow_left_vector,
                Color.WHITE
            )
            setNavigationOnClickListener {
                onBackPressedDispatcher.onBackPressed()
            }
            setOnMenuItemClickListener { menuItem ->
                val item = currentItem() ?: return@setOnMenuItemClickListener true
                when (menuItem.itemId) {
                    R.id.menu_vault_retrieve -> retrieveCurrentItem(item)
                    R.id.menu_vault_delete -> deleteCurrentItem(item)
                    R.id.menu_vault_properties -> VaultDialogs.showItemPropertiesDialog(this@VaultViewerActivity, item)
                    else -> return@setOnMenuItemClickListener false
                }
                true
            }
        }
        updateMenuItemColors(binding.vaultViewerToolbar.menu, forceWhiteIcons = true)
    }

    private fun loadItems() {
        val requestedIds = intent.getStringArrayListExtra(EXTRA_ITEM_IDS).orEmpty()
        val initialId = intent.getStringExtra(EXTRA_INITIAL_ID)

        ensureBackgroundThread {
            val loaded = vault.engine.contents()
            runOnUiThread {
                if (loaded == null) {
                    finish()
                    return@runOnUiThread
                }
                val byId = loaded.items.associateBy { it.id }
                items.clear()
                if (requestedIds.isNotEmpty()) {
                    requestedIds.mapNotNullTo(items) { byId[it] }
                } else {
                    items.addAll(loaded.items)
                }

                if (items.isEmpty()) {
                    finish()
                    return@runOnUiThread
                }

                val adapter = VaultPagerAdapter()
                binding.vaultViewerPager.adapter = adapter
                binding.vaultViewerPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                    override fun onPageSelected(position: Int) {
                        releasePlayer()
                        updateTitle(position)
                    }
                })

                val startIndex = items.indexOfFirst { it.id == initialId }.coerceAtLeast(0)
                binding.vaultViewerPager.setCurrentItem(startIndex, false)
                updateTitle(startIndex)
            }
        }
    }

    private fun currentItem(): VaultItem? = items.getOrNull(binding.vaultViewerPager.currentItem)

    private fun updateTitle(position: Int) {
        binding.vaultViewerToolbar.title = items.getOrNull(position)?.name.orEmpty()
    }

    private fun toggleChrome() {
        chromeVisible = !chromeVisible
        binding.vaultViewerAppbar.animate().alpha(if (chromeVisible) 1f else 0f).setDuration(150).withStartAction {
            if (chromeVisible) {
                binding.vaultViewerAppbar.beVisible()
            }
        }.withEndAction {
            if (!chromeVisible) {
                binding.vaultViewerAppbar.beGone()
            }
        }.start()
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
            val resolver = VaultConflictResolver { existing ->
                val result = AtomicReference(VaultConflictResolution.SKIP)
                val latch = CountDownLatch(1)
                runOnUiThread {
                    VaultDialogs.showConflictDialog(this, existing) { chosen ->
                        result.set(chosen)
                        latch.countDown()
                    }
                }
                latch.await()
                result.get()
            }

            toast(R.string.vault_retrieving)
            ensureBackgroundThread {
                val report = vault.engine.retrieve(VaultSelection(itemIds = setOf(item.id)), destination, resolver)
                runOnUiThread {
                    if (report == null) {
                        toast(R.string.vault_locked_toast)
                        finish()
                        return@runOnUiThread
                    }
                    if (report.moved > 0) {
                        toast(resources.getQuantityString(R.plurals.vault_retrieved_count, report.moved, report.moved))
                        removeCurrentItem(item.id)
                    } else if (report.failures.isNotEmpty()) {
                        toast(getString(R.string.vault_retrieve_partial, report.moved, report.failures.size))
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
                    removeCurrentItem(item.id)
                }
            }
        }
    }

    private fun removeCurrentItem(itemId: String) {
        releasePlayer()
        val index = items.indexOfFirst { it.id == itemId }
        if (index == -1) {
            return
        }
        items.removeAt(index)
        if (items.isEmpty()) {
            sessionGuard.suppressNextLock()
            finish()
            return
        }
        binding.vaultViewerPager.adapter?.notifyItemRemoved(index)
        updateTitle(binding.vaultViewerPager.currentItem.coerceIn(0, items.lastIndex))
    }

    @OptIn(UnstableApi::class)
    private fun playVideo(holder: VideoViewHolder, item: VaultItem) {
        releasePlayer()
        val mediaSourceFactory = DefaultMediaSourceFactory(VaultVideoDataSource.Factory(this))
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
        activePlayer = player
        activeVideoHolder = holder
        holder.binding.vaultVideoPreview.beGone()
        holder.binding.vaultVideoPlayButton.beGone()
        player.setVideoTextureView(holder.binding.vaultVideoSurface)
        player.setMediaItem(MediaItem.fromUri(vaultMediaUri(item.id)))
        player.prepare()
        player.playWhenReady = true
    }

    private fun releasePlayer() {
        activePlayer?.release()
        activePlayer = null
        activeVideoHolder?.binding?.apply {
            vaultVideoPreview.beVisible()
            vaultVideoPlayButton.beVisible()
        }
        activeVideoHolder = null
    }

    private inner class VaultPagerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = items.size

        override fun getItemViewType(position: Int): Int {
            return if (items[position].type == TYPE_VIDEOS) VIEW_TYPE_VIDEO else VIEW_TYPE_PHOTO
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == VIEW_TYPE_VIDEO) {
                VideoViewHolder(ItemVaultVideoBinding.inflate(inflater, parent, false))
            } else {
                PhotoViewHolder(ItemVaultPhotoBinding.inflate(inflater, parent, false))
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            when (holder) {
                is PhotoViewHolder -> holder.bind(item)
                is VideoViewHolder -> holder.bind(item)
            }
        }
    }

    private inner class PhotoViewHolder(val binding: ItemVaultPhotoBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: VaultItem) {
            binding.root.setOnClickListener { toggleChrome() }
            if (item.type == TYPE_GIFS) {
                binding.vaultSubsamplingView.beGone()
                binding.vaultPhotoView.beVisible()
                binding.vaultPhotoView.setOnClickListener { toggleChrome() }
                Glide.with(this@VaultViewerActivity)
                    .load(VaultImageRef(item.id, isThumbnail = false, modified = item.modified))
                    .diskCacheStrategy(DiskCacheStrategy.NONE)
                    .into(binding.vaultPhotoView)
            } else {
                binding.vaultPhotoView.beGone()
                binding.vaultSubsamplingView.beVisible()
                binding.vaultSubsamplingView.setOnClickListener { toggleChrome() }
                binding.vaultSubsamplingView.bitmapDecoderFactory = object : DecoderFactory<ImageDecoder> {
                    override fun make(): ImageDecoder = VaultImageDecoder(item.id, item.modified)
                }
                binding.vaultSubsamplingView.setImage(vaultMediaUri(item.id).toString())
            }
        }
    }

    private inner class VideoViewHolder(val binding: ItemVaultVideoBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: VaultItem) {
            binding.vaultVideoPreview.beVisible()
            binding.vaultVideoPlayButton.beVisible()
            Glide.with(this@VaultViewerActivity)
                .load(VaultImageRef(item.id, isThumbnail = true, modified = item.modified))
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .into(binding.vaultVideoPreview)

            binding.vaultVideoPlayButton.setOnClickListener {
                playVideo(this, item)
            }
            binding.vaultVideoSurface.setOnClickListener {
                val player = activePlayer
                if (activeVideoHolder === this && player != null) {
                    player.playWhenReady = !player.playWhenReady
                } else {
                    toggleChrome()
                }
            }
            binding.root.setOnClickListener { toggleChrome() }
        }
    }
}
