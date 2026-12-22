package org.fossify.gallery.vault

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.gallery.activities.VaultViewerActivity
import org.fossify.gallery.databinding.ItemVaultVideoBinding
import kotlin.math.min

internal class VaultVideoPage(
    private val activity: VaultViewerActivity,
    override val item: VaultItem,
    container: ViewGroup
) : VaultViewerPage {
    private val binding = ItemVaultVideoBinding.inflate(LayoutInflater.from(activity), container, false)
    override val view: View get() = binding.root
    private var player: ExoPlayer? = null

    init {
        Glide.with(activity)
            .load(VaultImageRef(item.id, isThumbnail = true, modified = item.modified))
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .into(binding.vaultVideoPreview)

        binding.vaultVideoPlayButton.setOnClickListener { play() }
        binding.vaultVideoSurface.setOnClickListener {
            val current = player
            if (current != null) {
                current.playWhenReady = !current.playWhenReady
            } else {
                activity.toggleFullScreen()
            }
        }
        binding.root.setOnClickListener { activity.toggleFullScreen() }
    }

    override fun activate() = Unit

    override fun deactivate() = stop()

    override fun onConfigurationChanged() {
        binding.root.post { player?.videoSize?.let(::fitSurface) }
    }

    override fun release() = stop()

    fun stop() {
        player?.release()
        player = null
        binding.vaultVideoPreview.beVisible()
        binding.vaultVideoPlayButton.beVisible()
    }

    @OptIn(UnstableApi::class)
    private fun play() {
        stop()
        val mediaSourceFactory = DefaultMediaSourceFactory(VaultVideoDataSource.Factory(activity))
        player = ExoPlayer.Builder(activity)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) = fitSurface(videoSize)
                })
                setVideoTextureView(binding.vaultVideoSurface)
                setMediaItem(MediaItem.fromUri(vaultMediaUri(item.id)))
                prepare()
                playWhenReady = true
            }
        binding.vaultVideoPreview.beGone()
        binding.vaultVideoPlayButton.beGone()
    }

    // a TextureView stretches the video unless it is given the right proportions
    private fun fitSurface(videoSize: VideoSize) {
        val width = videoSize.width * videoSize.pixelWidthHeightRatio
        val height = videoSize.height.toFloat()
        if (width <= 0 || height <= 0) {
            return
        }

        val scale = min(binding.root.width / width, binding.root.height / height)
        binding.vaultVideoSurface.layoutParams =
            FrameLayout.LayoutParams((width * scale).toInt(), (height * scale).toInt(), Gravity.CENTER)
    }
}
