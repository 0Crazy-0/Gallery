package org.fossify.gallery.vault

import android.annotation.SuppressLint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.RelativeLayout
import android.widget.SeekBar
import androidx.annotation.OptIn
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type
import androidx.core.view.updateLayoutParams
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.fadeOut
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.setDrawablesRelativeWithIntrinsicBounds
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.DEFAULT_ANIMATION_DURATION
import org.fossify.gallery.R
import org.fossify.gallery.activities.VaultViewerActivity
import org.fossify.gallery.databinding.ItemVaultVideoBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getBottomActionsHeight
import org.fossify.gallery.extensions.getFormattedDuration
import org.fossify.gallery.fragments.PlaybackSpeedFragment
import org.fossify.gallery.helpers.FAST_FORWARD_VIDEO_MS
import org.fossify.gallery.helpers.MediaDragDismissTarget
import org.fossify.gallery.helpers.computeCenteredFitBounds
import org.fossify.gallery.helpers.containsRawPoint
import org.fossify.gallery.interfaces.PlaybackSpeedListener
import java.text.DecimalFormat
import kotlin.math.min

private const val UPDATE_INTERVAL_MS = 250L

internal class VaultVideoPage(
    private val activity: VaultViewerActivity,
    override val item: VaultItem,
    container: ViewGroup
) : VaultViewerPage, SeekBar.OnSeekBarChangeListener, PlaybackSpeedListener, MediaDragDismissTarget {
    private val binding = ItemVaultVideoBinding.inflate(LayoutInflater.from(activity), container, false)
    private val timeHolder = binding.bottomVideoTimeHolder
    private val config get() = activity.config
    private val timerHandler = Handler(Looper.getMainLooper())

    override val view: View get() = binding.root

    private var player: ExoPlayer? = null
    private var isFullScreen = activity.isFullScreen
    private var isPlaying = false
    private var isPrepared = false
    private var isDragged = false
    private var wasStarted = false
    private var hasAudio = true
    private var durationMs = (item.videoDuration * 1000L).coerceAtLeast(0L)
    private var positionAtPause = 0L
    private var pendingSeekMs = 0L
    private var savedTimeHolderAlpha = 1f

    private val timerRunnable = object : Runnable {
        override fun run() {
            val current = player
            if (current != null && !isDragged && isPlaying) {
                val position = current.currentPosition
                timeHolder.videoSeekbar.progress = position.toInt()
                timeHolder.videoCurrTime.text = position.getFormattedDuration()
            }
            timerHandler.postDelayed(this, UPDATE_INTERVAL_MS)
        }
    }

    init {
        Glide.with(activity)
            .load(VaultImageRef(item.id, isThumbnail = true, modified = item.modified))
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .into(binding.vaultVideoPreview)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val system = insets.getInsetsIgnoringVisibility(Type.systemBars())
            binding.bottomActionsDummy.updateLayoutParams<ViewGroup.LayoutParams> {
                height = activity.resources.getBottomActionsHeight() + system.bottom
            }
            insets
        }

        binding.vaultVideoPlayButton.setOnClickListener { play() }
        binding.vaultVideoSurface.setOnClickListener { activity.toggleFullScreen() }
        binding.vaultVideoPreview.setOnClickListener { activity.toggleFullScreen() }
        binding.root.setOnClickListener { activity.toggleFullScreen() }

        timeHolder.videoCurrTime.setOnClickListener { skip(forward = false) }
        timeHolder.videoDuration.setOnClickListener { skip(forward = true) }
        timeHolder.videoTogglePlayPause.setOnClickListener { togglePlayPause() }
        timeHolder.videoPlaybackSpeed.setOnClickListener { showPlaybackSpeedPicker() }
        timeHolder.videoToggleMute.setOnClickListener {
            config.muteVideos = !config.muteVideos
            updatePlayerMuteState(showToast = true)
        }
        timeHolder.videoSeekbar.setOnSeekBarChangeListener(if (isFullScreen) null else this)
        // consume clicks so tapping the seekbar does not toggle fullscreen
        timeHolder.videoSeekbar.setOnClickListener { }

        initTimeHolder()
        setupTimeHolder()
        setPosition(0L)
        updateControlsClickable()
    }

    override fun activate() {
        onFullScreenChanged(activity.isFullScreen)
        if (config.autoplayVideos && player == null) {
            binding.root.post {
                if (binding.root.isAttachedToWindow && player == null) {
                    play()
                }
            }
        }
    }

    override fun deactivate() = stop()

    override fun onConfigurationChanged() {
        binding.root.post { player?.videoSize?.let(::fitSurface) }
    }

    override fun onFullScreenChanged(isFullScreen: Boolean) {
        if (this.isFullScreen == isFullScreen) {
            return
        }
        this.isFullScreen = isFullScreen

        timeHolder.videoSeekbar.setOnSeekBarChangeListener(if (isFullScreen) null else this)
        updateControlsClickable()

        if (isFullScreen) {
            timeHolder.videoTimeHolder.fadeOut(DEFAULT_ANIMATION_DURATION)
            binding.bottomActionsDummy.fadeOut(DEFAULT_ANIMATION_DURATION)
        } else {
            binding.bottomActionsDummy.beVisible()
            timeHolder.videoTimeHolder.fadeIn(DEFAULT_ANIMATION_DURATION)
        }
    }

    override fun release() = stop()

    fun stop() {
        timerHandler.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        isPlaying = false
        isPrepared = false
        isDragged = false
        wasStarted = false
        hasAudio = true
        positionAtPause = 0L
        pendingSeekMs = 0L

        activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.vaultVideoPreview.beVisible()
        binding.vaultVideoPlayButton.beVisible()
        timeHolder.videoTogglePlayPause.visibility = View.INVISIBLE
        timeHolder.videoPlaybackSpeed.beGone()
        timeHolder.videoToggleMute.beGone()
        timeHolder.videoSeekbar.progress = 0
        timeHolder.videoCurrTime.text = 0L.getFormattedDuration()
    }

    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        if (!fromUser) {
            return
        }

        val newPosition = progress.toLong()
        if (player != null) {
            if (!isPrepared) {
                pendingSeekMs = newPosition
            }
            setPosition(newPosition)
        } else {
            pendingSeekMs = newPosition
            play()
        }
    }

    override fun onStartTrackingTouch(seekBar: SeekBar) {
        val current = player ?: return
        current.playWhenReady = false
        isDragged = true
    }

    override fun onStopTrackingTouch(seekBar: SeekBar) {
        val current = player ?: return
        if (isPlaying) {
            current.playWhenReady = true
        }
        isDragged = false
    }

    @SuppressLint("SetTextI18n")
    override fun updatePlaybackSpeed(speed: Float) {
        val isSlow = speed < 1f
        if (isSlow != timeHolder.videoPlaybackSpeed.tag as? Boolean) {
            timeHolder.videoPlaybackSpeed.tag = isSlow
            val drawableId =
                if (isSlow) R.drawable.ic_playback_speed_slow_vector else R.drawable.ic_playback_speed_vector
            timeHolder.videoPlaybackSpeed.setDrawablesRelativeWithIntrinsicBounds(
                AppCompatResources.getDrawable(activity, drawableId)
            )
        }

        timeHolder.videoPlaybackSpeed.text = "${DecimalFormat("#.##").format(speed)}x"
        player?.setPlaybackSpeed(speed)
    }

    @OptIn(UnstableApi::class)
    private fun initPlayer() {
        val mediaSourceFactory = DefaultMediaSourceFactory(VaultVideoDataSource.Factory(activity))
        player = ExoPlayer.Builder(activity)
            .setMediaSourceFactory(mediaSourceFactory)
            .setSeekParameters(SeekParameters.EXACT)
            .build()
            .apply {
                if (config.loopVideos) {
                    repeatMode = Player.REPEAT_MODE_ONE
                }
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    false
                )
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) = fitSurface(videoSize)

                    override fun onPositionDiscontinuity(
                        oldPosition: Player.PositionInfo,
                        newPosition: Player.PositionInfo,
                        @Player.DiscontinuityReason reason: Int
                    ) {
                        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                            timeHolder.videoSeekbar.progress = 0
                            timeHolder.videoCurrTime.text = 0L.getFormattedDuration()
                        }
                    }

                    override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
                        when (playbackState) {
                            Player.STATE_READY -> onPrepared()
                            Player.STATE_ENDED -> onEnded()
                            Player.STATE_BUFFERING, Player.STATE_IDLE -> Unit
                        }
                    }

                    override fun onTracksChanged(tracks: Tracks) {
                        hasAudio = tracks.containsType(C.TRACK_TYPE_AUDIO)
                        updatePlayerMuteState()
                    }
                })
                setVideoTextureView(binding.vaultVideoSurface)
                setMediaItem(MediaItem.fromUri(vaultMediaUri(item.id)))
                setPlaybackSpeed(config.playbackSpeed)
                prepare()
            }
        updatePlayerMuteState()
    }

    private fun play() {
        if (player == null) {
            initPlayer()
        }

        val current = player ?: return
        val wasEnded = videoEnded()
        if (wasEnded) {
            setPosition(0L)
        }

        if (!wasEnded || !config.loopVideos) {
            timeHolder.videoTogglePlayPause.setImageResource(org.fossify.commons.R.drawable.ic_pause_outline_vector)
        }

        if (!wasStarted) {
            binding.vaultVideoPreview.beGone()
            binding.vaultVideoPlayButton.beGone()
            timeHolder.videoTogglePlayPause.beVisible()
            timeHolder.videoToggleMute.beVisible()
            timeHolder.videoPlaybackSpeed.beVisible()
            updatePlaybackSpeed(config.playbackSpeed)
        }

        wasStarted = true
        if (isPrepared) {
            isPlaying = true
        }
        current.playWhenReady = true
        activity.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        restartTimer()
    }

    private fun pause() {
        val current = player ?: return
        isPlaying = false
        if (!videoEnded()) {
            current.playWhenReady = false
        }
        timeHolder.videoTogglePlayPause.setImageResource(org.fossify.commons.R.drawable.ic_play_outline_vector)
        activity.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        positionAtPause = current.currentPosition
    }

    private fun togglePlayPause() {
        if (isPlaying) pause() else play()
    }

    private fun onPrepared() {
        val current = player ?: return
        if (durationMs == 0L && current.duration > 0L) {
            durationMs = current.duration
            setupTimeHolder()
        }

        if (pendingSeekMs != 0L && !isPrepared) {
            setPosition(pendingSeekMs)
            pendingSeekMs = 0L
        } else if (positionAtPause != 0L && !isPrepared) {
            setPosition(positionAtPause)
            positionAtPause = 0L
        }

        isPrepared = true
        if (current.playWhenReady) {
            isPlaying = true
            restartTimer()
        }
    }

    private fun onEnded() {
        val current = player ?: return
        if (config.loopVideos) {
            play()
        } else {
            val end = maxOf(durationMs, current.duration.coerceAtLeast(0L))
            timeHolder.videoSeekbar.progress = timeHolder.videoSeekbar.max
            timeHolder.videoCurrTime.text = end.getFormattedDuration()
            pause()
        }
    }

    private fun skip(forward: Boolean) {
        val current = player
        if (current == null) {
            play()
            return
        }

        positionAtPause = 0L
        val target = current.currentPosition + if (forward) FAST_FORWARD_VIDEO_MS else -FAST_FORWARD_VIDEO_MS
        setPosition(target.coerceIn(0L, maxOf(current.duration, 0L)))
    }

    private fun setPosition(milliseconds: Long) {
        player?.seekTo(milliseconds)
        timeHolder.videoSeekbar.progress = milliseconds.toInt()
        timeHolder.videoCurrTime.text = milliseconds.getFormattedDuration()
        if (!isPlaying) {
            positionAtPause = milliseconds
        }
    }

    private fun videoEnded(): Boolean {
        val current = player ?: return false
        val position = current.currentPosition
        val duration = current.duration
        return position != 0L && duration > 0L && position >= duration
    }

    private fun initTimeHolder() {
        timeHolder.videoTimeHolder.beGoneIf(isFullScreen)
        timeHolder.videoTimeHolder.alpha = if (isFullScreen) 0f else 1f
        binding.bottomActionsDummy.beGoneIf(isFullScreen)
        binding.bottomActionsDummy.alpha = if (isFullScreen) 0f else 1f
        activity.applyProperHorizontalInsets(timeHolder.videoTimeHolder)
    }

    private fun setupTimeHolder() {
        timeHolder.videoSeekbar.max = durationMs.toInt()
        timeHolder.videoDuration.text = durationMs.getFormattedDuration()
    }

    private fun restartTimer() {
        timerHandler.removeCallbacks(timerRunnable)
        timerHandler.post(timerRunnable)
    }

    private fun updateControlsClickable() {
        val clickable = !isFullScreen
        arrayOf(
            timeHolder.videoCurrTime,
            timeHolder.videoDuration,
            timeHolder.videoTogglePlayPause,
            timeHolder.videoPlaybackSpeed,
            timeHolder.videoToggleMute
        ).forEach {
            it.isClickable = clickable
        }
    }

    private fun showPlaybackSpeedPicker() {
        val tag = PlaybackSpeedFragment::class.java.simpleName
        if (activity.supportFragmentManager.findFragmentByTag(tag) != null) {
            return
        }
        val fragment = PlaybackSpeedFragment()
        fragment.setListener(this)
        fragment.show(activity.supportFragmentManager, tag)
    }

    private fun updatePlayerMuteState(showToast: Boolean = false) {
        val isMuted = config.muteVideos
        if (hasAudio) {
            if (isMuted) player?.mute() else player?.unmute()
        } else if (showToast && wasStarted) {
            activity.toast(R.string.video_no_sound)
        }

        val drawableId = when {
            !hasAudio -> R.drawable.ic_vector_no_sound
            isMuted -> R.drawable.ic_vector_speaker_off
            else -> R.drawable.ic_vector_speaker_on
        }
        timeHolder.videoToggleMute.setImageResource(drawableId)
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
            RelativeLayout.LayoutParams((width * scale).toInt(), (height * scale).toInt()).apply {
                addRule(RelativeLayout.CENTER_IN_PARENT)
            }
    }

    override fun isZoomedOutForDrag(): Boolean = !isDragged

    override fun shouldIgnoreVerticalDrag(rawX: Float, rawY: Float): Boolean {
        return !isFullScreen &&
            timeHolder.videoTimeHolder.alpha > 0f &&
            timeHolder.videoTimeHolder.containsRawPoint(rawX, rawY)
    }

    override fun getDisplayedMediaBoundsIn(container: View): RectF? {
        val preview = binding.vaultVideoPreview.drawable
        if (binding.vaultVideoPreview.isVisible() && preview != null && preview.intrinsicWidth > 0 && preview.intrinsicHeight > 0) {
            return computeCenteredFitBounds(container, preview.intrinsicWidth, preview.intrinsicHeight)
        }
        val surface = binding.vaultVideoSurface
        if (surface.width > 0 && surface.height > 0) {
            return computeCenteredFitBounds(container, surface.width, surface.height)
        }
        return null
    }

    override fun onVerticalDragStarted() {
        savedTimeHolderAlpha = timeHolder.videoTimeHolder.alpha
    }

    override fun onVerticalDragChanged(
        translationX: Float,
        translationY: Float,
        scale: Float,
        chromeAlpha: Float,
        mediaAlpha: Float
    ) {
        applyMediaTransform(binding.vaultVideoPreview, translationX, translationY, scale, mediaAlpha)
        applyMediaTransform(binding.vaultVideoSurface, translationX, translationY, scale, mediaAlpha)
        applyMediaTransform(binding.vaultVideoPlayButton, translationX, translationY, scale, mediaAlpha)
        timeHolder.videoTimeHolder.alpha = savedTimeHolderAlpha * chromeAlpha
    }

    override fun onVerticalDragEnded() {
        applyMediaTransform(binding.vaultVideoPreview, 0f, 0f, 1f, 1f)
        applyMediaTransform(binding.vaultVideoSurface, 0f, 0f, 1f, 1f)
        applyMediaTransform(binding.vaultVideoPlayButton, 0f, 0f, 1f, 1f)
        timeHolder.videoTimeHolder.alpha = savedTimeHolderAlpha
    }

    private fun applyMediaTransform(view: View, tx: Float, ty: Float, scale: Float, alpha: Float) {
        view.translationX = tx
        view.translationY = ty
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = alpha
    }
}
