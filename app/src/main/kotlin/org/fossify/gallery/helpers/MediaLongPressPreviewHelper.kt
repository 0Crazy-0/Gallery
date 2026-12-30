package org.fossify.gallery.helpers

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.PictureDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.Priority
import com.bumptech.glide.integration.webp.decoder.WebpDownsampler
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.adapters.MyRecyclerViewAdapter
import org.fossify.commons.extensions.getOTGPublicPath
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isWebP
import org.fossify.commons.views.MyRecyclerView
import org.fossify.gallery.R
import org.fossify.gallery.extensions.config
import org.fossify.gallery.models.Medium
import org.fossify.gallery.svg.SvgSoftwareLayerSetter
import org.fossify.gallery.vault.Vault
import org.fossify.gallery.vault.VaultImageRef
import org.fossify.gallery.vault.VaultVideoDataSource
import org.fossify.gallery.vault.vaultMediaUri
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where the preview has to land: the pixels the grid thumbnail actually shows, in host coordinates. */
private class ThumbnailCell(
    val content: RectF,
    val clip: RectF,
    val cornerRadiusPx: Float
)

/** One animation state of the preview card. [clip] is in host coordinates. */
private class CardFrame(
    val scale: Float,
    val translationX: Float,
    val translationY: Float,
    val clip: RectF,
    val cornerRadiusPx: Float,
    val elevationPx: Float,
    val backgroundAlpha: Float
) {
    fun lerpTo(to: CardFrame, fraction: Float): CardFrame {
        fun mix(start: Float, end: Float) = start + (end - start) * fraction
        return CardFrame(
            scale = mix(scale, to.scale),
            translationX = mix(translationX, to.translationX),
            translationY = mix(translationY, to.translationY),
            clip = RectF(
                mix(clip.left, to.clip.left),
                mix(clip.top, to.clip.top),
                mix(clip.right, to.clip.right),
                mix(clip.bottom, to.clip.bottom)
            ),
            cornerRadiusPx = mix(cornerRadiusPx, to.cornerRadiusPx),
            elevationPx = mix(elevationPx, to.elevationPx),
            backgroundAlpha = mix(backgroundAlpha, to.backgroundAlpha)
        )
    }
}

/**
 * Displays a temporary zoom preview overlay while the user holds down a media thumbnail
 * in selection mode, animating from and back to the item's on-screen bounds.
 */
class MediaLongPressPreviewHelper(
    private val activity: BaseSimpleActivity
) {
    private val openInterpolator = PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f)
    private val closeInterpolator = PathInterpolator(0.3f, 0.0f, 0.2f, 1.0f)

    private var overlayContainer: FrameLayout? = null
    private var scrimView: View? = null
    private var previewCard: FrameLayout? = null
    private var previewImage: ImageView? = null
    private var previewTextureView: TextureView? = null
    private var videoPlayer: ExoPlayer? = null
    private var activeVideoTextureView: TextureView? = null
    private var activeVideoCacheKey: String? = null
    private var lastVideoSize: VideoSize? = null
    private var backgroundContentView: View? = null
    private var savedBgLayerType: Int? = null
    private var sourceView: View? = null
    private var sourceThumbnailView: ImageView? = null
    private var hiddenSourceView: View? = null
    private var hiddenSourceAlpha = 1f
    private var sourceFileTypeView: View? = null
    private var activeAnimator: ValueAnimator? = null
    private var attachListener: View.OnAttachStateChangeListener? = null
    private var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null
    private var pendingLoadRunnable: Runnable? = null
    private var isDismissing = false
    private val aspectRatioCache = LruCache<String, Float>(ASPECT_RATIO_CACHE_SIZE)

    private var safeCenterX = 0f
    private var safeCenterY = 0f
    private var maxPreviewWidth = 0f
    private var maxPreviewHeight = 0f
    private var currentCardWidth = 0f
    private var currentCardHeight = 0f
    private var targetCornerRadiusPx = 0f
    private var thumbnailCornerRadiusPx = 0f
    private var sourceCell: ThumbnailCell? = null
    private var currentFrame: CardFrame? = null
    private val cardBounds = RectF()
    private val cardClip = Rect()
    private var cardClipRadiusPx = 0f
    private var maxElevationPx = 0f
    private val mainHandler = Handler(Looper.getMainLooper())
    private var metadataExecutor: ExecutorService? = null
    private var pendingPreviewRunnable: Runnable? = null
    private var pendingAspectTimeoutRunnable: Runnable? = null
    private var pendingRequestId = 0
    private var pendingSourceView: View? = null
    private var lastTouchRawX = 0f
    private var lastTouchRawY = 0f
    private var previewAnchorRawX = 0f
    private var previewAnchorRawY = 0f
    private var previewAdapterPos = RecyclerView.NO_POSITION
    private val touchSlopPx: Float by lazy {
        ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
    }

    val isShowing: Boolean
        get() = overlayContainer != null && !isDismissing

    fun isShowingFor(view: View): Boolean = isShowing && sourceView === view

    @SuppressLint("ClickableViewAccessibility")
    fun attachItemListeners(
        holder: MyRecyclerViewAdapter.ViewHolder,
        recyclerView: MyRecyclerView,
        allowLongPress: Boolean,
        isPreviewAllowed: () -> Boolean,
        mediumAt: (Int) -> Medium?,
        hasOTGConnected: Boolean,
        isVaultMode: Boolean,
        isListViewType: Boolean,
        vaultThumbnails: () -> Map<String, VaultImageRef>,
        animateGifs: () -> Boolean,
        skipMemoryCache: (String) -> Boolean = { false }
    ) {
        val itemView = holder.itemView
        if (!allowLongPress) {
            itemView.setOnTouchListener(null)
            return
        }

        itemView.setOnLongClickListener {
            val adapterPos = holder.bindingAdapterPosition
            if (adapterPos == RecyclerView.NO_POSITION) {
                return@setOnLongClickListener false
            }

            if (!isPreviewAllowed()) {
                holder.viewLongClicked()
                return@setOnLongClickListener true
            }

            val medium = mediumAt(adapterPos) ?: return@setOnLongClickListener false
            if (itemView.findViewById<ImageView>(R.id.medium_thumbnail) == null) {
                return@setOnLongClickListener false
            }

            var resolvedPath = medium.path
            if (hasOTGConnected && itemView.context.isPathOnOTG(resolvedPath)) {
                resolvedPath = resolvedPath.getOTGPublicPath(itemView.context)
            }

            cancelPendingPreview()
            val requestId = ++pendingRequestId
            val vaultRef = if (isVaultMode) vaultThumbnails()[resolvedPath] else null
            val cacheKey = buildAspectCacheKey(medium, resolvedPath, isVaultMode, vaultRef)
            val cachedAspect = cacheKey?.let { aspectRatioCache.get(it) }

            previewAnchorRawX = lastTouchRawX
            previewAnchorRawY = lastTouchRawY
            previewAdapterPos = adapterPos
            pendingSourceView = itemView
            itemView.parent?.requestDisallowInterceptTouchEvent(true)
            recyclerView.requestDisallowInterceptTouchEvent(true)

            var resolvedAspect: Float? = cachedAspect
            var aspectDone = cachedAspect != null
            var delayElapsed = false
            var launched = false

            fun launchPreview() {
                if (launched || requestId != pendingRequestId) {
                    return
                }
                launched = true
                pendingPreviewRunnable = null
                pendingAspectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
                pendingAspectTimeoutRunnable = null
                pendingSourceView = null

                if (activity.isFinishing || activity.isDestroyed || !isPreviewAllowed()) {
                    itemView.parent?.requestDisallowInterceptTouchEvent(false)
                    recyclerView.requestDisallowInterceptTouchEvent(false)
                    return
                }

                val currentItemView = recyclerView.findViewHolderForAdapterPosition(adapterPos)?.itemView
                    ?: itemView
                val thumbnailView = currentItemView.findViewById<ImageView>(R.id.medium_thumbnail)
                if (!currentItemView.isAttachedToWindow || thumbnailView == null || !thumbnailView.isAttachedToWindow) {
                    itemView.parent?.requestDisallowInterceptTouchEvent(false)
                    recyclerView.requestDisallowInterceptTouchEvent(false)
                    return
                }

                currentItemView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                showPreview(
                    itemView = currentItemView,
                    thumbnailView = thumbnailView,
                    medium = medium,
                    resolvedPath = resolvedPath,
                    isVaultMode = isVaultMode,
                    isListViewType = isListViewType,
                    vaultRef = vaultRef,
                    animateGifs = animateGifs(),
                    skipMemoryCache = skipMemoryCache(resolvedPath),
                    preResolvedAspect = resolvedAspect
                )
            }

            // Resolve the real aspect ratio in the background during the 200ms long-press delay so
            // the card zooms straight to its final proportions without blocking the UI thread.
            if (!aspectDone) {
                val appContext = activity.applicationContext
                getMetadataExecutor().execute {
                    val ratio = resolveAspectRatioInBackground(
                        context = appContext,
                        medium = medium,
                        resolvedPath = resolvedPath,
                        isVaultMode = isVaultMode,
                        vaultRef = vaultRef
                    )
                    mainHandler.post {
                        if (requestId != pendingRequestId) {
                            return@post
                        }
                        if (ratio != null) {
                            cacheKey?.let { aspectRatioCache.put(it, ratio) }
                            resolvedAspect = ratio
                        }
                        aspectDone = true
                        if (delayElapsed) {
                            launchPreview()
                        }
                    }
                }
            }

            val delayedShow = Runnable {
                if (requestId != pendingRequestId) {
                    return@Runnable
                }
                delayElapsed = true
                if (aspectDone) {
                    launchPreview()
                } else {
                    val timeoutRunnable = Runnable {
                        pendingAspectTimeoutRunnable = null
                        launchPreview()
                    }
                    pendingAspectTimeoutRunnable = timeoutRunnable
                    mainHandler.postDelayed(timeoutRunnable, ASPECT_WAIT_TIMEOUT_MS)
                }
            }
            pendingPreviewRunnable = delayedShow
            mainHandler.postDelayed(delayedShow, PREVIEW_DELAY_MS)
            true
        }

        itemView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastTouchRawX = event.rawX
                    lastTouchRawY = event.rawY
                }

                MotionEvent.ACTION_MOVE -> {
                    if (pendingPreviewRunnable != null && pendingSourceView === view) {
                        val dragDistance = hypot(
                            event.rawX - previewAnchorRawX,
                            event.rawY - previewAnchorRawY
                        )
                        if (dragDistance >= touchSlopPx) {
                            val dragPos = holder.bindingAdapterPosition.takeIf { it != RecyclerView.NO_POSITION }
                                ?: previewAdapterPos
                            cancelPendingPreview()
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            recyclerView.requestDisallowInterceptTouchEvent(false)
                            view.isPressed = false
                            if (dragPos != RecyclerView.NO_POSITION) {
                                recyclerView.setDragSelectActive(dragPos)
                            }
                        }
                    } else if (!isShowingFor(view)) {
                        lastTouchRawX = event.rawX
                        lastTouchRawY = event.rawY
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (pendingPreviewRunnable != null && pendingSourceView === view) {
                        cancelPendingPreview()
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        recyclerView.requestDisallowInterceptTouchEvent(false)
                        view.isPressed = false
                    } else if (isShowingFor(view)) {
                        dismissPreview()
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        recyclerView.requestDisallowInterceptTouchEvent(false)
                        view.isPressed = false
                    }
                }
            }
            false
        }
    }

    fun showPreview(
        itemView: View,
        thumbnailView: ImageView,
        medium: Medium,
        resolvedPath: String,
        isVaultMode: Boolean,
        isListViewType: Boolean,
        vaultRef: VaultImageRef?,
        animateGifs: Boolean,
        skipMemoryCache: Boolean,
        preResolvedAspect: Float? = null
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            return
        }

        val host = activity.window?.decorView as? ViewGroup ?: return
        removeOverlayImmediately(cancelPending = false)

        val density = activity.resources.displayMetrics.density
        val thumbW = thumbnailView.width
        val thumbH = thumbnailView.height
        if (thumbW <= 0 || thumbH <= 0) {
            return
        }

        val insets = ViewCompat.getRootWindowInsets(host)
            ?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        val padLeft = (insets?.left ?: 0) + (HORIZONTAL_MARGIN_DP * density)
        val padRight = (insets?.right ?: 0) + (HORIZONTAL_MARGIN_DP * density)
        val padTop = (insets?.top ?: 0) + (VERTICAL_MARGIN_DP * density)
        val padBottom = (insets?.bottom ?: 0) + (VERTICAL_MARGIN_DP * density)

        val safeW = max(1f, host.width - padLeft - padRight)
        val safeH = max(1f, host.height - padTop - padBottom)
        maxPreviewWidth = safeW * MAX_WIDTH_FRACTION
        maxPreviewHeight = safeH * MAX_HEIGHT_FRACTION
        safeCenterX = padLeft + safeW / 2f
        safeCenterY = padTop + safeH / 2f

        val initialDrawable = thumbnailView.drawable
        val previewPlaceholder = createPreviewPlaceholder(initialDrawable)
        val fallbackAspect = computeAspectRatio(initialDrawable, thumbW.toFloat() / thumbH.toFloat())
        val aspectCacheKey = buildAspectCacheKey(medium, resolvedPath, isVaultMode, vaultRef)
        val cachedAspect = preResolvedAspect ?: aspectCacheKey?.let { aspectRatioCache.get(it) }
        val targetAspect = (cachedAspect ?: fallbackAspect).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        val hasExactAspect = cachedAspect != null
        val (targetW, targetH) = fitDimensions(
            aspect = targetAspect,
            maxW = maxPreviewWidth,
            maxH = maxPreviewHeight,
            minW = thumbW.toFloat(),
            minH = thumbH.toFloat()
        )
        currentCardWidth = targetW
        currentCardHeight = targetH

        val container = FrameLayout(activity).apply {
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        val scrim = View(activity).apply {
            setBackgroundColor(Color.BLACK)
            alpha = 0f
        }
        container.addView(
            scrim,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        targetCornerRadiusPx = CARD_CORNER_RADIUS_DP * density
        maxElevationPx = CARD_ELEVATION_DP * density
        thumbnailCornerRadiusPx = when {
            isListViewType ->
                activity.resources.getDimension(org.fossify.commons.R.dimen.rounded_corner_radius_small)

            activity.config.fileRoundedCorners ->
                activity.resources.getDimension(org.fossify.commons.R.dimen.rounded_corner_radius_big)

            else -> 0f
        }

        val card = FrameLayout(activity).apply {
            setBackgroundColor(PREVIEW_CARD_BACKGROUND)
            elevation = maxElevationPx
            clipToOutline = true
            // The outline may reach past the card while it morphs into a square tile, so the
            // center-cropped media has to be able to draw its full extent there.
            clipChildren = false
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(cardClip, cardClipRadiusPx)
                }
            }
        }

        val imageView = ImageView(activity).apply {
            scaleType = if (medium.isSVG()) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
            setImageDrawable(previewPlaceholder)
        }
        card.addView(
            imageView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val textureView = if (medium.isVideo()) {
            TextureView(activity).apply {
                alpha = 0f
                isOpaque = false
            }.also { view ->
                card.addView(
                    view,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
            }
        } else {
            null
        }

        val cardParams = FrameLayout.LayoutParams(targetW.roundToInt(), targetH.roundToInt()).apply {
            gravity = Gravity.TOP or Gravity.START
            leftMargin = (safeCenterX - targetW / 2f).roundToInt()
            topMargin = (safeCenterY - targetH / 2f).roundToInt()
        }
        container.clipChildren = false
        container.addView(card, cardParams)
        cardBounds.set(
            cardParams.leftMargin.toFloat(),
            cardParams.topMargin.toFloat(),
            (cardParams.leftMargin + cardParams.width).toFloat(),
            (cardParams.topMargin + cardParams.height).toFloat()
        )
        cardClip.set(0, 0, cardParams.width, cardParams.height)
        cardClipRadiusPx = targetCornerRadiusPx
        host.addView(
            container,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val bgContent = activity.findViewById<View>(android.R.id.content)
        if (bgContent != null && bgContent.width > 0 && bgContent.height > 0) {
            bgContent.pivotX = bgContent.width / 2f
            bgContent.pivotY = bgContent.height / 2f
        }

        overlayContainer = container
        scrimView = scrim
        previewCard = card
        previewImage = imageView
        previewTextureView = textureView
        backgroundContentView = bgContent
        sourceView = itemView
        sourceThumbnailView = thumbnailView
        val cell = captureThumbnailCell(thumbnailView, itemView, host, bgContent)
        sourceCell = cell
        // Same as drag to dismiss: grid tiles disappear as a whole, list rows only lose the thumbnail.
        val viewToHide: View = if (isListViewType) thumbnailView else itemView
        sourceFileTypeView = itemView.findViewById(R.id.file_type)
        isDismissing = false

        val listener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                if (v === sourceView) {
                    dismissPreview(immediate = true)
                }
            }
        }
        attachListener = listener
        itemView.addOnAttachStateChangeListener(listener)

        if (areAnimationsEnabled()) {
            val onPreDraw = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (container.viewTreeObserver.isAlive) {
                        container.viewTreeObserver.removeOnPreDrawListener(this)
                    }
                    if (preDrawListener === this) {
                        preDrawListener = null
                    }
                    if (overlayContainer !== container || isDismissing || activity.isFinishing || activity.isDestroyed) {
                        return true
                    }

                    if (bgContent != null && bgContent.width > 0 && bgContent.height > 0) {
                        bgContent.pivotX = bgContent.width / 2f
                        bgContent.pivotY = bgContent.height / 2f
                    }
                    // Start exactly on top of the tile; the media is only measurable after layout.
                    applyFrame(cellFrame(cell))
                    // Hide the source tile once and cache the background hierarchy in a hardware layer
                    // so scaling it every frame doesn't re-draw the entire RecyclerView.
                    hideSource(viewToHide)
                    enableBackgroundHardwareLayer(bgContent)

                    activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = SHOW_DURATION_MS
                        interpolator = openInterpolator
                        addUpdateListener { animator ->
                            val eased = animator.animatedValue as Float

                            scrim.alpha = MAX_SCRIM_ALPHA * eased
                            val bgScale = 1f - (1f - BACKGROUND_DIM_SCALE) * eased
                            bgContent?.scaleX = bgScale
                            bgContent?.scaleY = bgScale

                            applyFrame(cellFrame(cell).lerpTo(expandedFrame(), eased))
                        }
                        addListener(object : AnimatorListenerAdapter() {
                            private var cancelled = false

                            override fun onAnimationCancel(animation: Animator) {
                                cancelled = true
                                restoreBackgroundLayer()
                            }

                            override fun onAnimationEnd(animation: Animator) {
                                restoreBackgroundLayer()
                                if (cancelled || overlayContainer !== container) {
                                    return
                                }
                                scrim.alpha = MAX_SCRIM_ALPHA
                                bgContent?.scaleX = BACKGROUND_DIM_SCALE
                                bgContent?.scaleY = BACKGROUND_DIM_SCALE
                                applyFrame(expandedFrame())

                                // Defer ExoPlayer prepare until the zoom settles so playback initialization
                                // never competes with the opening animation frames (and is skipped on quick release).
                                if (textureView != null && !isDismissing && !activity.isFinishing && !activity.isDestroyed) {
                                    startVideoPlayback(
                                        textureView = textureView,
                                        resolvedPath = resolvedPath,
                                        isVaultMode = isVaultMode,
                                        vaultRef = vaultRef,
                                        cacheKey = aspectCacheKey
                                    )
                                }
                            }
                        })
                        start()
                    }

                    // Videos already display the cached grid thumbnail until ExoPlayer renders frame 1;
                    // only images need a high-res Glide load (avoids decrypting full video blobs in Vault).
                    if (!medium.isVideo()) {
                        val loadRunnable = Runnable {
                            pendingLoadRunnable = null
                            if (overlayContainer === container && !isDismissing && !activity.isFinishing && !activity.isDestroyed) {
                                loadHighResImage(
                                    imageView = imageView,
                                    placeholder = previewPlaceholder,
                                    medium = medium,
                                    resolvedPath = resolvedPath,
                                    isVaultMode = isVaultMode,
                                    vaultRef = vaultRef,
                                    skipMemoryCache = skipMemoryCache,
                                    switchToFitCenterOnReady = !hasExactAspect && !medium.isSVG()
                                )
                            }
                        }
                        pendingLoadRunnable = loadRunnable
                        container.postOnAnimation(loadRunnable)
                    }
                    return true
                }
            }
            preDrawListener = onPreDraw
            container.viewTreeObserver.addOnPreDrawListener(onPreDraw)
        } else {
            scrim.alpha = MAX_SCRIM_ALPHA
            bgContent?.scaleX = BACKGROUND_DIM_SCALE
            bgContent?.scaleY = BACKGROUND_DIM_SCALE
            applyFrame(expandedFrame())
            hideSource(viewToHide)
            if (textureView != null) {
                startVideoPlayback(
                    textureView = textureView,
                    resolvedPath = resolvedPath,
                    isVaultMode = isVaultMode,
                    vaultRef = vaultRef,
                    cacheKey = aspectCacheKey
                )
            } else {
                loadHighResImage(
                    imageView = imageView,
                    placeholder = previewPlaceholder,
                    medium = medium,
                    resolvedPath = resolvedPath,
                    isVaultMode = isVaultMode,
                    vaultRef = vaultRef,
                    skipMemoryCache = skipMemoryCache,
                    switchToFitCenterOnReady = !hasExactAspect && !medium.isSVG()
                )
            }
        }
    }

    fun dismissPreview(immediate: Boolean = false) {
        val container = overlayContainer ?: return
        if (isDismissing && !immediate) {
            return
        }

        // Nothing has been drawn yet, so there is nothing to animate back.
        val isAwaitingFirstFrame = preDrawListener != null
        detachPreDrawListener()
        pendingLoadRunnable?.let { container.removeCallbacks(it) }
        pendingLoadRunnable = null
        activeAnimator?.cancel()
        activeAnimator = null
        previewTextureView?.animate()?.cancel()
        previewImage?.animate()?.cancel()
        videoPlayer?.let { player ->
            player.volume = 0f
            player.playWhenReady = false
        }

        val scrim = scrimView
        val card = previewCard
        val srcThumb = sourceThumbnailView
        val srcItem = sourceView
        val bgContent = backgroundContentView
        val host = container.parent as? ViewGroup
        val fromFrame = currentFrame
        val openedCell = sourceCell

        if (immediate || isAwaitingFirstFrame || !areAnimationsEnabled() || scrim == null || card == null ||
            host == null || fromFrame == null || openedCell == null
        ) {
            removeOverlayImmediately()
            return
        }

        isDismissing = true
        detachSourceListener()

        val endCell = if (srcThumb != null && srcItem != null && srcThumb.isAttachedToWindow &&
            srcThumb.width > 0 && srcThumb.height > 0
        ) {
            captureThumbnailCell(srcThumb, srcItem, host, bgContent)
        } else {
            openedCell
        }

        val fromScrimAlpha = scrim.alpha
        val fromBgScale = bgContent?.scaleX ?: 1f

        // The source tile stays hidden until the card has landed on it, so the media is never
        // on screen twice; the hardware layer lets the background scale without re-drawing.
        enableBackgroundHardwareLayer(bgContent)

        activeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = HIDE_DURATION_MS
            interpolator = closeInterpolator
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                scrim.alpha = fromScrimAlpha * (1f - fraction)
                val bgScale = fromBgScale + (1f - fromBgScale) * fraction
                bgContent?.scaleX = bgScale
                bgContent?.scaleY = bgScale
                applyFrame(fromFrame.lerpTo(cellFrame(endCell), fraction))
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                    restoreBackgroundLayer()
                }

                override fun onAnimationEnd(animation: Animator) {
                    restoreBackgroundLayer()
                    if (cancelled || overlayContainer !== container) {
                        return
                    }

                    // Bring the tile back underneath the card first and drop the overlay on the
                    // next frame, so the hand-off has no blank frame and no cross-fade.
                    restoreSource()
                    val removeOverlay = Runnable {
                        if (overlayContainer === container) {
                            removeOverlayImmediately(cancelPending = false)
                        }
                    }
                    if (container.isAttachedToWindow) {
                        container.postOnAnimation(removeOverlay)
                    } else {
                        removeOverlay.run()
                    }
                }
            })
            start()
        }
    }

    private fun captureThumbnailCell(
        thumbnail: ImageView,
        itemView: View,
        host: View,
        bgContent: View?
    ): ThumbnailCell {
        // Measure the tile as it will look once the background depth scale is gone.
        val savedScaleX = bgContent?.scaleX ?: 1f
        val savedScaleY = bgContent?.scaleY ?: 1f
        bgContent?.scaleX = 1f
        bgContent?.scaleY = 1f

        val location = IntArray(2)
        val hostLocation = IntArray(2)
        thumbnail.getLocationInWindow(location)
        host.getLocationInWindow(hostLocation)
        val visibleBounds = Rect()
        val hasVisibleBounds = (itemView.parent as? View)?.getGlobalVisibleRect(visibleBounds) == true

        bgContent?.scaleX = savedScaleX
        bgContent?.scaleY = savedScaleY

        val left = (location[0] - hostLocation[0]).toFloat()
        val top = (location[1] - hostLocation[1]).toFloat()
        val tile = RectF(left, top, left + thumbnail.width, top + thumbnail.height)

        // Cropped thumbnails fill the tile while uncropped ones are letterboxed inside it.
        // The CENTER scale type is only used for the error icon, which isn't the media itself.
        val content = RectF(tile)
        val drawable = thumbnail.drawable
        if (drawable != null && drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0 &&
            thumbnail.scaleType != ImageView.ScaleType.CENTER
        ) {
            val drawn = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
            thumbnail.imageMatrix.mapRect(drawn)
            drawn.offset(left + thumbnail.paddingLeft, top + thumbnail.paddingTop)
            if (drawn.intersect(tile)) {
                content.set(drawn)
            }
        }

        // Don't let the landing card cover toolbars when the tile is only partially scrolled in.
        val clip = RectF(content)
        if (hasVisibleBounds) {
            val visible = RectF(visibleBounds)
            visible.offset(-hostLocation[0].toFloat(), -hostLocation[1].toFloat())
            if (!clip.intersect(visible)) {
                clip.set(content)
            }
        }

        return ThumbnailCell(content, clip, thumbnailCornerRadiusPx)
    }

    /** Bounds of the media as currently drawn, in card coordinates. May exceed the card when cropped. */
    private fun cardMediaBounds(): RectF {
        val full = RectF(0f, 0f, cardBounds.width(), cardBounds.height())
        val texture = previewTextureView
        if (texture != null && texture.alpha > 0.5f) {
            return full.also { texture.getTransform(Matrix()).mapRect(it) }
        }

        val image = previewImage ?: return full
        val drawable = image.drawable ?: return full
        if (drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
            return full
        }

        val bounds = RectF(0f, 0f, drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        image.imageMatrix.mapRect(bounds)
        return bounds
    }

    private fun expandedFrame() = CardFrame(
        scale = 1f,
        translationX = 0f,
        translationY = 0f,
        clip = RectF(cardBounds),
        cornerRadiusPx = targetCornerRadiusPx,
        elevationPx = maxElevationPx,
        backgroundAlpha = 1f
    )

    // Recomputed on every frame because the high-res image can replace the thumbnail mid-flight.
    private fun cellFrame(cell: ThumbnailCell): CardFrame {
        val media = cardMediaBounds()
        val scale = max(
            cell.content.width() / max(1f, media.width()),
            cell.content.height() / max(1f, media.height())
        )
        return CardFrame(
            scale = scale,
            translationX = cell.content.centerX() - cardBounds.centerX() -
                (media.centerX() - cardBounds.width() / 2f) * scale,
            translationY = cell.content.centerY() - cardBounds.centerY() -
                (media.centerY() - cardBounds.height() / 2f) * scale,
            clip = cell.clip,
            cornerRadiusPx = cell.cornerRadiusPx,
            elevationPx = 0f,
            backgroundAlpha = 0f
        )
    }

    private fun applyFrame(frame: CardFrame) {
        val card = previewCard ?: return
        val scale = max(0.01f, frame.scale)
        card.pivotX = cardBounds.width() / 2f
        card.pivotY = cardBounds.height() / 2f
        card.scaleX = scale
        card.scaleY = scale
        card.translationX = frame.translationX
        card.translationY = frame.translationY
        card.elevation = frame.elevationPx
        card.background?.mutate()?.alpha = (frame.backgroundAlpha * 255f).roundToInt().coerceIn(0, 255)

        val centerX = cardBounds.centerX() + frame.translationX
        val centerY = cardBounds.centerY() + frame.translationY
        val halfW = cardBounds.width() / 2f
        val halfH = cardBounds.height() / 2f
        cardClip.set(
            ((frame.clip.left - centerX) / scale + halfW).roundToInt(),
            ((frame.clip.top - centerY) / scale + halfH).roundToInt(),
            ((frame.clip.right - centerX) / scale + halfW).roundToInt(),
            ((frame.clip.bottom - centerY) / scale + halfH).roundToInt()
        )
        cardClipRadiusPx = frame.cornerRadiusPx / scale
        card.invalidateOutline()
        currentFrame = frame
    }

    private fun hideSource(view: View) {
        restoreSource()
        hiddenSourceView = view
        hiddenSourceAlpha = view.alpha
        view.alpha = 0f
        // In list rows the badge isn't part of the thumbnail, so it has to be hidden on its own.
        sourceFileTypeView?.alpha = 0f
    }

    private fun restoreSource() {
        val view = hiddenSourceView ?: return
        hiddenSourceView = null
        view.alpha = hiddenSourceAlpha
        sourceFileTypeView?.alpha = 1f
    }

    fun release() {
        removeOverlayImmediately(releasePlayer = true)
    }

    private fun loadHighResImage(
        imageView: ImageView,
        placeholder: Drawable?,
        medium: Medium,
        resolvedPath: String,
        isVaultMode: Boolean,
        vaultRef: VaultImageRef?,
        skipMemoryCache: Boolean,
        switchToFitCenterOnReady: Boolean
    ) {
        val overrideW = maxPreviewWidth.roundToInt().coerceAtLeast(1)
        val overrideH = maxPreviewHeight.roundToInt().coerceAtLeast(1)
        val requestListener = object : RequestListener<Drawable> {
            override fun onLoadFailed(
                e: GlideException?,
                model: Any?,
                target: Target<Drawable>,
                isFirstResource: Boolean
            ): Boolean = false

            override fun onResourceReady(
                resource: Drawable,
                model: Any,
                target: Target<Drawable>?,
                dataSource: DataSource,
                isFirstResource: Boolean
            ): Boolean {
                if (imageView === previewImage && !isDismissing) {
                    if (switchToFitCenterOnReady) {
                        imageView.scaleType = ImageView.ScaleType.FIT_CENTER
                    }
                    if (resource is Animatable && !resource.isRunning) {
                        resource.start()
                    }
                }
                return false
            }
        }

        if (isVaultMode) {
            if (vaultRef == null) {
                return
            }
            val animate = vaultRef.isGif
            val model = vaultRef.copy(isThumbnail = false)
            val options = RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .disallowHardwareConfig()
                .override(overrideW, overrideH)
                .fitCenter()
                .priority(Priority.IMMEDIATE)
                .placeholder(placeholder)
                .let { base ->
                    if (animate) base.decode(Drawable::class.java) else base.dontAnimate()
                }

            Glide.with(activity)
                .load(model)
                .apply(options)
                .listener(requestListener)
                .into(imageView)
            return
        }

        if (medium.isSVG()) {
            val svgSetter = SvgSoftwareLayerSetter()
            val options = RequestOptions()
                .signature(medium.getKey())
                .override(overrideW, overrideH)
                .fitCenter()
                .priority(Priority.IMMEDIATE)
                .placeholder(placeholder)

            Glide.with(activity)
                .`as`(PictureDrawable::class.java)
                .listener(svgSetter)
                .load(resolvedPath)
                .apply(options)
                .into(imageView)
            return
        }

        val animate = medium.isGIF() || resolvedPath.isGif() || resolvedPath.isWebP()
        val options = RequestOptions()
            .signature(medium.getKey())
            .skipMemoryCache(skipMemoryCache)
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .override(overrideW, overrideH)
            .fitCenter()
            .priority(Priority.IMMEDIATE)
            .placeholder(placeholder)
            .let { base ->
                if (animate) base.decode(Drawable::class.java) else base.dontAnimate()
            }

        Glide.with(activity)
            .load(resolvedPath)
            .apply(options)
            .set(WebpDownsampler.CVE_2023_4863_WORKAROUND, true)
            .listener(requestListener)
            .into(imageView)
    }

    @OptIn(UnstableApi::class)
    private fun getOrCreateVideoPlayer(): ExoPlayer {
        videoPlayer?.let { return it }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                PREVIEW_MIN_BUFFER_MS,
                PREVIEW_MAX_BUFFER_MS,
                PREVIEW_BUFFER_FOR_PLAYBACK_MS,
                PREVIEW_BUFFER_FOR_REBUFFER_MS
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        return ExoPlayer.Builder(activity)
            .setLoadControl(loadControl)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    false
                )
                addListener(object : Player.Listener {
                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        val textureView = activeVideoTextureView ?: return
                        if (textureView !== previewTextureView || isDismissing) {
                            return
                        }
                        if (videoSize.width <= 0 || videoSize.height <= 0) {
                            return
                        }
                        lastVideoSize = videoSize
                        val videoAspect = ((videoSize.width * videoSize.pixelWidthHeightRatio) / videoSize.height.toFloat())
                            .coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
                        activeVideoCacheKey?.let { key ->
                            aspectRatioCache.put(key, videoAspect)
                        }
                        applyVideoTransform(textureView, videoSize)
                    }

                    override fun onRenderedFirstFrame() {
                        val textureView = activeVideoTextureView ?: return
                        val imageView = previewImage ?: return
                        if (textureView !== previewTextureView || isDismissing) {
                            return
                        }
                        lastVideoSize?.let { applyVideoTransform(textureView, it) }
                        textureView.animate()
                            .alpha(1f)
                            .setDuration(VIDEO_FADE_IN_MS)
                            .start()
                        imageView.animate()
                            .alpha(0f)
                            .setDuration(VIDEO_FADE_IN_MS)
                            .start()
                    }
                })
            }.also { videoPlayer = it }
    }

    @OptIn(UnstableApi::class)
    private fun startVideoPlayback(
        textureView: TextureView,
        resolvedPath: String,
        isVaultMode: Boolean,
        vaultRef: VaultImageRef?,
        cacheKey: String?
    ) {
        if (isVaultMode && vaultRef == null) {
            return
        }

        stopVideoPlayback()

        try {
            val mediaSourceFactory = if (isVaultMode) {
                DefaultMediaSourceFactory(VaultVideoDataSource.Factory(activity))
            } else {
                DefaultMediaSourceFactory(activity)
            }
            val uri = when {
                isVaultMode -> vaultMediaUri(vaultRef!!.id)
                resolvedPath.startsWith("content://") -> resolvedPath.toUri()
                else -> Uri.fromFile(File(resolvedPath))
            }
            val muteVideos = activity.config.muteVideos
            val player = getOrCreateVideoPlayer()

            activeVideoTextureView = textureView
            activeVideoCacheKey = cacheKey
            lastVideoSize = null

            player.volume = if (muteVideos) 0f else 1f
            // Disable the audio track when muted so ExoPlayer skips initializing/decoding audio.
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, muteVideos)
                .build()
            player.setVideoTextureView(textureView)
            player.setMediaSource(mediaSourceFactory.createMediaSource(MediaItem.fromUri(uri)))
            player.playWhenReady = true
            player.prepare()
        } catch (_: Throwable) {
            stopVideoPlayback()
        }
    }

    private fun applyVideoTransform(textureView: TextureView, videoSize: VideoSize) {
        val videoW = videoSize.width * videoSize.pixelWidthHeightRatio
        val videoH = videoSize.height.toFloat()
        val viewW = currentCardWidth.takeIf { it > 0f } ?: textureView.width.toFloat()
        val viewH = currentCardHeight.takeIf { it > 0f } ?: textureView.height.toFloat()
        if (videoW <= 0f || videoH <= 0f || viewW <= 0f || viewH <= 0f) {
            return
        }

        val videoAspect = videoW / videoH
        val viewAspect = viewW / viewH
        val scaleX: Float
        val scaleY: Float
        if (abs(videoAspect - viewAspect) < 0.02f) {
            scaleX = 1f
            scaleY = 1f
        } else if (videoAspect > viewAspect) {
            scaleX = 1f
            scaleY = viewAspect / videoAspect
        } else {
            scaleX = videoAspect / viewAspect
            scaleY = 1f
        }

        val matrix = Matrix().apply {
            setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        }
        textureView.setTransform(matrix)
    }

    private fun stopVideoPlayback() {
        val player = videoPlayer
        val oldTextureView = activeVideoTextureView
        activeVideoTextureView = null
        activeVideoCacheKey = null
        lastVideoSize = null
        if (player != null) {
            player.volume = 0f
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
            if (oldTextureView != null) {
                player.clearVideoTextureView(oldTextureView)
            } else {
                player.clearVideoSurface()
            }
        }
    }

    private fun releaseVideoPlayer() {
        val player = videoPlayer ?: return
        stopVideoPlayback()
        videoPlayer = null
        player.release()
    }

    private fun buildAspectCacheKey(
        medium: Medium,
        resolvedPath: String,
        isVaultMode: Boolean,
        vaultRef: VaultImageRef?
    ): String? {
        return if (isVaultMode) {
            vaultRef?.let { "vault:${it.id}:${it.modified}" }
        } else {
            "$resolvedPath:${medium.modified}"
        }
    }

    private fun getMetadataExecutor(): ExecutorService {
        val current = metadataExecutor
        if (current != null && !current.isShutdown) {
            return current
        }
        return Executors.newSingleThreadExecutor().also { metadataExecutor = it }
    }

    private fun resolveAspectRatioInBackground(
        context: Context,
        medium: Medium,
        resolvedPath: String,
        isVaultMode: Boolean,
        vaultRef: VaultImageRef?
    ): Float? {
        return try {
            when {
                isVaultMode -> {
                    // Vault thumbnails are generated with fitCenter(), so decoding only the tiny
                    // encrypted JPEG header gives the exact upright aspect ratio without opening the video blob.
                    val ref = vaultRef ?: return null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    Vault.getInstance(context).withBlobs { blobs ->
                        blobs.openThumbnail(ref.id).use { input ->
                            BitmapFactory.decodeStream(input, null, bounds)
                        }
                    }
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                        null
                    } else {
                        (bounds.outWidth.toFloat() / bounds.outHeight.toFloat())
                            .coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
                    }
                }

                medium.isVideo() -> {
                    queryMediaStoreVideoAspectRatio(context, medium, resolvedPath)
                        ?: retrieveVideoAspectRatio(context, resolvedPath)
                }

                medium.isSVG() || resolvedPath.startsWith("content://") -> null

                else -> {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(resolvedPath, bounds)
                    var width = bounds.outWidth
                    var height = bounds.outHeight
                    if (width <= 0 || height <= 0) {
                        return null
                    }

                    val orientation = try {
                        ExifInterface(resolvedPath).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                    } catch (_: Throwable) {
                        ExifInterface.ORIENTATION_NORMAL
                    }
                    if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
                        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
                        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
                        orientation == ExifInterface.ORIENTATION_TRANSVERSE
                    ) {
                        val tmp = width
                        width = height
                        height = tmp
                    }

                    (width.toFloat() / height.toFloat()).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun queryMediaStoreVideoAspectRatio(
        context: Context,
        medium: Medium,
        resolvedPath: String
    ): Float? {
        val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.ORIENTATION
            )
        } else {
            arrayOf(
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT
            )
        }

        val uri: Uri
        val selection: String?
        val selectionArgs: Array<String>?
        when {
            medium.mediaStoreId > 0L -> {
                uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, medium.mediaStoreId)
                selection = null
                selectionArgs = null
            }

            resolvedPath.startsWith("content://") -> {
                uri = resolvedPath.toUri()
                selection = null
                selectionArgs = null
            }

            else -> {
                uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                selection = "${MediaStore.Video.Media.DATA} = ?"
                selectionArgs = arrayOf(resolvedPath)
            }
        }

        return try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    return null
                }
                var width = cursor.getInt(0)
                var height = cursor.getInt(1)
                if (width <= 0 || height <= 0) {
                    return null
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val rotation = cursor.getInt(2)
                    if (rotation == 90 || rotation == 270) {
                        val tmp = width
                        width = height
                        height = tmp
                    }
                }
                (width.toFloat() / height.toFloat()).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun retrieveVideoAspectRatio(context: Context, resolvedPath: String): Float? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (resolvedPath.startsWith("content://")) {
                retriever.setDataSource(context, resolvedPath.toUri())
            } else {
                retriever.setDataSource(resolvedPath)
            }

            var width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            var height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (width <= 0 || height <= 0) {
                return null
            }

            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) {
                val tmp = width
                width = height
                height = tmp
            }

            (width.toFloat() / height.toFloat()).coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        } catch (_: Throwable) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun enableBackgroundHardwareLayer(view: View?) {
        if (view == null || savedBgLayerType != null) {
            return
        }
        savedBgLayerType = view.layerType
        if (view.layerType != View.LAYER_TYPE_HARDWARE) {
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
    }

    private fun restoreBackgroundLayer() {
        val saved = savedBgLayerType ?: return
        savedBgLayerType = null
        backgroundContentView?.let { content ->
            if (content.layerType != saved) {
                content.setLayerType(saved, null)
            }
        }
    }

    private fun removeOverlayImmediately(cancelPending: Boolean = true, releasePlayer: Boolean = false) {
        if (cancelPending) {
            cancelPendingPreview()
        }
        detachPreDrawListener()
        overlayContainer?.let { container ->
            pendingLoadRunnable?.let { container.removeCallbacks(it) }
        }
        pendingLoadRunnable = null
        activeAnimator?.cancel()
        activeAnimator = null
        restoreBackgroundLayer()
        detachSourceListener()

        if (releasePlayer || activity.isFinishing || activity.isDestroyed) {
            releaseVideoPlayer()
            metadataExecutor?.shutdownNow()
            metadataExecutor = null
        } else {
            stopVideoPlayback()
        }
        previewTextureView?.animate()?.cancel()
        val sourceDrawable = sourceThumbnailView?.drawable
        previewImage?.let { image ->
            image.animate().cancel()
            val drawable = image.drawable
            if (drawable !== sourceDrawable) {
                (drawable as? Animatable)?.stop()
            }
            if (!activity.isDestroyed) {
                Glide.with(activity).clear(image)
            }
            image.setImageDrawable(null)
        }
        restoreSource()
        backgroundContentView?.let { content ->
            content.scaleX = 1f
            content.scaleY = 1f
        }
        overlayContainer?.let { container ->
            (container.parent as? ViewGroup)?.removeView(container)
        }

        overlayContainer = null
        scrimView = null
        previewCard = null
        previewImage = null
        previewTextureView = null
        backgroundContentView = null
        sourceView = null
        sourceThumbnailView = null
        sourceFileTypeView = null
        sourceCell = null
        currentFrame = null
        isDismissing = false
    }

    private fun cancelPendingPreview() {
        pendingRequestId++
        pendingPreviewRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingPreviewRunnable = null
        pendingAspectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAspectTimeoutRunnable = null
        pendingSourceView = null
    }

    private fun detachPreDrawListener() {
        val listener = preDrawListener
        val container = overlayContainer
        if (listener != null && container != null && container.viewTreeObserver.isAlive) {
            container.viewTreeObserver.removeOnPreDrawListener(listener)
        }
        preDrawListener = null
    }

    private fun detachSourceListener() {
        val listener = attachListener
        val view = sourceView
        if (listener != null && view != null) {
            view.removeOnAttachStateChangeListener(listener)
        }
        attachListener = null
    }

    private fun createPreviewPlaceholder(source: Drawable?): Drawable? {
        if (source == null) {
            return null
        }
        // Glide wraps animated drawables in a TransitionDrawable (a LayerDrawable, not Animatable)
        // when cross-fading. Unwrap to the newest layer and snapshot it so the preview ImageView
        // never steals the thumbnail drawable's callback or calls setVisible(false) on it.
        var target: Drawable = source
        while (target is LayerDrawable && target.numberOfLayers > 0) {
            target = target.getDrawable(target.numberOfLayers - 1) ?: return null
        }
        if (target !is Animatable && source !is LayerDrawable) {
            return source
        }
        val rawW = target.intrinsicWidth.takeIf { it > 0 }
            ?: target.bounds.width().takeIf { it > 0 }
            ?: source.intrinsicWidth.takeIf { it > 0 }
            ?: source.bounds.width().takeIf { it > 0 }
            ?: return null
        val rawH = target.intrinsicHeight.takeIf { it > 0 }
            ?: target.bounds.height().takeIf { it > 0 }
            ?: source.intrinsicHeight.takeIf { it > 0 }
            ?: source.bounds.height().takeIf { it > 0 }
            ?: return null
        val maxW = maxPreviewWidth.roundToInt().coerceAtLeast(1)
        val maxH = maxPreviewHeight.roundToInt().coerceAtLeast(1)
        val scale = min(1f, min(maxW.toFloat() / rawW, maxH.toFloat() / rawH))
        val width = (rawW * scale).roundToInt().coerceAtLeast(1)
        val height = (rawH * scale).roundToInt().coerceAtLeast(1)
        val bitmap = try {
            target.toBitmap(width = width, height = height)
        } catch (_: Throwable) {
            return null
        }
        return bitmap.toDrawable(activity.resources)
    }

    private fun computeAspectRatio(drawable: Drawable?, fallback: Float): Float {
        if (drawable != null && drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0) {
            return (drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight.toFloat())
                .coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
        }
        return fallback.coerceIn(MIN_ASPECT_RATIO, MAX_ASPECT_RATIO)
    }

    private fun fitDimensions(
        aspect: Float,
        maxW: Float,
        maxH: Float,
        minW: Float,
        minH: Float
    ): Pair<Float, Float> {
        var width = maxW
        var height = width / aspect
        if (height > maxH) {
            height = maxH
            width = height * aspect
        }
        if (width < minW || height < minH) {
            val scaleUp = max(minW / max(1f, width), minH / max(1f, height))
            val maxScale = min(maxW / max(1f, width), maxH / max(1f, height))
            val scale = min(scaleUp, maxScale)
            width *= scale
            height *= scale
        }
        return max(1f, width) to max(1f, height)
    }

    // Match Android/VaultScreenTransition default (1f) because commons' areSystemAnimationsEnabled defaults to 0f when unset.
    private fun areAnimationsEnabled(): Boolean {
        return Settings.Global.getFloat(
            activity.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        ) > 0f
    }

    companion object {
        private const val HORIZONTAL_MARGIN_DP = 10f
        private const val VERTICAL_MARGIN_DP = 14f
        private const val MAX_WIDTH_FRACTION = 0.98f
        private const val MAX_HEIGHT_FRACTION = 0.92f
        private const val CARD_CORNER_RADIUS_DP = 14f
        private const val CARD_ELEVATION_DP = 24f
        private const val PREVIEW_CARD_BACKGROUND = 0xFF141414.toInt()
        private const val MAX_SCRIM_ALPHA = 0.78f
        private const val BACKGROUND_DIM_SCALE = 0.945f
        private const val PREVIEW_DELAY_MS = 200L
        private const val ASPECT_WAIT_TIMEOUT_MS = 150L
        private const val SHOW_DURATION_MS = 260L
        private const val HIDE_DURATION_MS = 220L
        private const val VIDEO_FADE_IN_MS = 120L
        private const val MIN_ASPECT_RATIO = 0.1f
        private const val MAX_ASPECT_RATIO = 10f
        private const val ASPECT_RATIO_CACHE_SIZE = 64
        private const val PREVIEW_MIN_BUFFER_MS = 1500
        private const val PREVIEW_MAX_BUFFER_MS = 4000
        private const val PREVIEW_BUFFER_FOR_PLAYBACK_MS = 400
        private const val PREVIEW_BUFFER_FOR_REBUFFER_MS = 800
    }
}
