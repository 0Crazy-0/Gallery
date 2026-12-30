package org.fossify.gallery.vault

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.drawable.toBitmapOrNull
import androidx.core.graphics.drawable.toDrawable
import androidx.exifinterface.media.ExifInterface
import com.alexvasilkov.gestures.GestureController
import com.alexvasilkov.gestures.State
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.Rotate
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.davemorrissey.labs.subscaleview.DecoderFactory
import com.davemorrissey.labs.subscaleview.ImageDecoder
import com.davemorrissey.labs.subscaleview.ImageRegionDecoder
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.portrait
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.activities.VaultViewerActivity
import org.fossify.gallery.databinding.PagerPhotoItemBinding
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.getRealDisplaySize
import org.fossify.gallery.extensions.sendFakeClick
import org.fossify.gallery.helpers.ColorModeHelper
import org.fossify.gallery.helpers.HIGH_TILE_DPI
import org.fossify.gallery.helpers.LOW_TILE_DPI
import org.fossify.gallery.helpers.MAX_ZOOM_EQUALITY_TOLERANCE
import org.fossify.gallery.helpers.MediaDragDismissTarget
import org.fossify.gallery.helpers.computeCenteredFitBounds
import org.fossify.gallery.helpers.NORMAL_TILE_DPI
import org.fossify.gallery.helpers.PicassoRegionDecoder
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.WEIRD_TILE_DPI
import org.fossify.gallery.helpers.containsRawPoint
import org.fossify.gallery.svg.SvgSoftwareLayerSetter
import java.io.IOException
import kotlin.math.abs

private const val DEFAULT_DOUBLE_TAP_ZOOM = 2f
private const val ZOOM_VIEW_LOAD_DELAY = 100L
private const val SAME_ASPECT_RATIO_THRESHOLD = 0.01

/** Shows a vault image with the same layout, zoom levels and gestures as the regular viewer. */
internal class VaultPhotoPage(
    private val activity: VaultViewerActivity,
    override val item: VaultItem,
    container: ViewGroup
) : VaultViewerPage, MediaDragDismissTarget {
    private val binding = PagerPhotoItemBinding.inflate(LayoutInflater.from(activity), container, false)
    override val view: View get() = binding.root

    private val config = activity.config
    private val ref = VaultImageRef(item.id, isThumbnail = false, modified = item.modified)
    private val uri = vaultContentUri(activity, item.id, item.name)
    private val handler = Handler(Looper.getMainLooper())
    private val screen = activity.getRealDisplaySize()

    private var isActive = false
    private var isReleased = false
    private var isZoomViewAdded = false
    private var isZoomViewReady = false
    private var exifDegrees = 0
    private var rotationDegrees = 0
    private var hasInitialZoom = false
    private var initialZoom = 1f
    private var currentZoom = 1f
    private var isDraggingVertically = false
    private var savedGesturesVisibility: Int? = null
    private var savedSubsamplingBackground: Drawable? = null
    private var savedPhotoDetailsAlpha = 1f
    private var savedPortraitStripeAlpha = 1f
    private var savedPanoramaAlpha = 1f

    init {
        setupViews(container)
        ensureBackgroundThread {
            val degrees = readExifDegrees()
            activity.runOnUiThread {
                if (!isReleased && !activity.isDestroyed) {
                    exifDegrees = degrees
                    load()
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupViews(container: ViewGroup) = binding.apply {
        gesturesView.setOnClickListener { activity.toggleFullScreen() }
        subsamplingView.setOnClickListener { activity.toggleFullScreen() }
        instantPrevItem.setOnClickListener { activity.goToItem(-1) }
        instantNextItem.setOnClickListener { activity.goToItem(1) }
        instantPrevItem.parentView = container
        instantNextItem.parentView = container
        instantPrevItem.layoutParams.width = screen.x / 7
        instantNextItem.layoutParams.width = screen.x / 7
        instantPrevItem.beVisibleIf(config.allowInstantChange)
        instantNextItem.beVisibleIf(config.allowInstantChange)

        photoBrightnessController.initialize(activity, slideInfo, true, container, singleTap = { x, y ->
            if (subsamplingView.isVisible()) {
                subsamplingView.sendFakeClick(x, y)
            } else {
                gesturesView.sendFakeClick(x, y)
            }
        })
        photoBrightnessController.beVisibleIf(config.allowPhotoGestures)

        gesturesView.controller.addOnStateChangeListener(object : GestureController.OnStateChangeListener {
            override fun onStateChanged(state: State) = onGesturesStateChanged(state)
        })
    }

    private fun load() {
        hasInitialZoom = false
        if (item.type == TYPE_SVGS) {
            Glide.with(activity)
                .`as`(PictureDrawable::class.java)
                .listener(SvgSoftwareLayerSetter())
                .load(ref)
                .diskCacheStrategy(DiskCacheStrategy.NONE)
                .into(binding.gesturesView)
            return
        }

        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .fitCenter()
            .run {
                if (rotationDegrees != 0) transform(Rotate(rotationDegrees)) else this
            }
            .run {
                // without asking for a Drawable, Glide picks a still bitmap decoder and the GIF does not move
                if (item.type == TYPE_GIFS) decode(Drawable::class.java) else this
            }

        Glide.with(activity)
            .load(ref)
            .apply(options)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Drawable>, isFirstResource: Boolean): Boolean {
                    binding.errorMessageHolder.errorMessage.apply {
                        setTextColor(if (config.blackBackground) Color.WHITE else activity.getProperTextColor())
                        fadeIn()
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    applyColorMode(resource)
                    // GIFs and RAWs never get the zoom view on top, so they are zoomed right here
                    binding.gesturesView.controller.settings.isZoomEnabled = item.type == TYPE_GIFS ||
                        item.type == TYPE_RAWS || rotationDegrees != 0 || !config.allowZoomingImages
                    scheduleZoomView()
                    return false
                }
            })
            .into(binding.gesturesView)
    }

    override fun activate() {
        isActive = true
        applyColorMode(binding.gesturesView.drawable)
        scheduleZoomView()
    }

    override fun deactivate() {
        isActive = false
        hideZoomView()
    }

    override fun rotate(degrees: Int) {
        if (isZoomViewAdded) {
            binding.subsamplingView.rotateBy(degrees)
        } else {
            rotationDegrees = (rotationDegrees + degrees) % 360
            handler.removeCallbacksAndMessages(null)
            load()
        }
    }

    override fun onConfigurationChanged() {
        val size = activity.getRealDisplaySize()
        screen.set(size.x, size.y)
        hideZoomView()
        load()
    }

    override fun release() {
        isReleased = true
        handler.removeCallbacksAndMessages(null)
        binding.subsamplingView.recycle()
        if (!activity.isDestroyed) {
            Glide.with(activity).clear(binding.gesturesView)
        }
    }

    private fun scheduleZoomView() {
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            if (isActive && !isReleased && !isZoomViewAdded && config.allowZoomingImages && item.type == TYPE_IMAGES) {
                addZoomView()
            }
        }, ZOOM_VIEW_LOAD_DELAY)
    }

    private fun addZoomView() {
        isZoomViewAdded = true
        isZoomViewReady = false
        val showHighestQuality = config.showHighestQuality
        val minTileDpi = if (showHighestQuality) -1 else getMinTileDpi()
        val rotation = exifDegrees

        binding.subsamplingView.apply {
            setMaxTileSize(if (showHighestQuality) Integer.MAX_VALUE else 4096)
            setMinimumTileDpi(minTileDpi)
            background = Color.TRANSPARENT.toDrawable()
            bitmapDecoderFactory = object : DecoderFactory<ImageDecoder> {
                override fun make(): ImageDecoder = VaultImageDecoder(item.id, item.modified, rotation)
            }
            // without this one the library tries to open the image on its own and ends up showing nothing
            regionDecoderFactory = object : DecoderFactory<ImageRegionDecoder> {
                override fun make() = PicassoRegionDecoder(showHighestQuality, screen.x, screen.y, minTileDpi)
            }
            maxScale = 10f
            beVisible()
            rotationEnabled = config.allowRotatingWithGestures
            isOneToOneZoomEnabled = config.allowOneToOneZoom
            orientation = (rotation + rotationDegrees + 360) % 360
            setImage(this@VaultPhotoPage.uri.toString())

            onImageEventListener = object : SubsamplingScaleImageView.OnImageEventListener {
                override fun onReady() {
                    isZoomViewReady = true
                    val color = if (config.blackBackground) Color.BLACK else activity.getProperBackgroundColor()
                    val backdrop = color.toDrawable()
                    if (isDraggingVertically) {
                        savedSubsamplingBackground = backdrop
                        background = Color.TRANSPARENT.toDrawable()
                        if (savedGesturesVisibility == null) {
                            savedGesturesVisibility = binding.gesturesView.visibility
                        }
                        binding.gesturesView.visibility = View.INVISIBLE
                    } else {
                        background = backdrop
                    }
                    val isSideways = isSideways(rotation + rotationDegrees)
                    doubleTapZoomScale = getDoubleTapZoomScale(
                        width = if (isSideways) sHeight else sWidth,
                        height = if (isSideways) sWidth else sHeight
                    )
                }

                // formats that cannot be tiled keep the zoom of the view underneath
                override fun onImageLoadError(e: Exception) {
                    isZoomViewAdded = false
                    isZoomViewReady = false
                    binding.gesturesView.controller.settings.isZoomEnabled = true
                    background = Color.TRANSPARENT.toDrawable()
                    beGone()
                }

                override fun onImageRotation(degrees: Int) {
                    val isSideways = isSideways(rotation + rotationDegrees + degrees)
                    doubleTapZoomScale = getDoubleTapZoomScale(
                        width = if (isSideways) sHeight else sWidth,
                        height = if (isSideways) sWidth else sHeight
                    )
                    rotationDegrees = (rotationDegrees + degrees) % 360
                    load()
                }

                override fun onUpEvent() = Unit
            }
        }
    }

    private fun isSideways(totalDegrees: Int): Boolean {
        val normalized = ((totalDegrees % 360) + 360) % 360
        return normalized == 90 || normalized == 270
    }

    private fun hideZoomView() {
        handler.removeCallbacksAndMessages(null)
        if (isZoomViewAdded) {
            isZoomViewAdded = false
            isZoomViewReady = false
            binding.subsamplingView.recycle()
            binding.subsamplingView.beGone()
        }
    }

    private fun readExifDegrees(): Int {
        return try {
            activity.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
        } catch (ignored: IOException) {
            0
        }
    }

    private fun applyColorMode(resource: Drawable?) {
        if (isActive) {
            ColorModeHelper.setColorModeForImage(
                activity = activity,
                bitmap = (resource as? BitmapDrawable)?.bitmap ?: resource?.toBitmapOrNull(),
                ultraHdr = config.ultraHdrRendering
            )
        }
    }

    private fun onGesturesStateChanged(state: State) {
        val settings = binding.gesturesView.controller.settings
        if (settings.hasImageSize() && settings.hasViewportSize() && !hasInitialZoom) {
            val fitZoom = maxOf(
                settings.viewportWidth.toFloat() / settings.imageWidth,
                settings.viewportHeight.toFloat() / settings.imageHeight
            )
            initialZoom = state.zoom
            val target = if (abs(fitZoom - initialZoom) < MAX_ZOOM_EQUALITY_TOLERANCE) {
                initialZoom * DEFAULT_DOUBLE_TAP_ZOOM
            } else {
                fitZoom
            }
            settings.doubleTapZoom = target.coerceAtMost(settings.maxZoom)
            hasInitialZoom = true
        }
        currentZoom = state.zoom
    }

    override fun isZoomedOutForDrag(): Boolean {
        return if (isZoomViewAdded && isZoomViewReady) {
            binding.subsamplingView.isZoomedOut()
        } else {
            abs(currentZoom - initialZoom) < MAX_ZOOM_EQUALITY_TOLERANCE
        }
    }

    override fun shouldIgnoreVerticalDrag(rawX: Float, rawY: Float): Boolean {
        return binding.photoBrightnessController.containsRawPoint(rawX, rawY)
    }

    override fun getDisplayedMediaBoundsIn(container: View): RectF? {
        return when {
            isZoomViewAdded && isZoomViewReady -> {
                val sideways = isSideways(exifDegrees + rotationDegrees)
                val w = if (sideways) binding.subsamplingView.sHeight else binding.subsamplingView.sWidth
                val h = if (sideways) binding.subsamplingView.sWidth else binding.subsamplingView.sHeight
                computeCenteredFitBounds(container, w, h)
            }
            binding.gifViewFrame.isVisible() -> {
                binding.gesturesView.drawable?.let {
                    computeCenteredFitBounds(container, it.intrinsicWidth, it.intrinsicHeight)
                }
            }
            else -> {
                binding.gesturesView.drawable?.let {
                    computeCenteredFitBounds(container, it.intrinsicWidth, it.intrinsicHeight)
                }
            }
        }
    }

    override fun onVerticalDragStarted() {
        isDraggingVertically = true
        savedPhotoDetailsAlpha = binding.photoDetails.alpha
        savedPortraitStripeAlpha = binding.photoPortraitStripeWrapper.alpha
        savedPanoramaAlpha = binding.panoramaOutline.alpha

        if (isZoomViewAdded && isZoomViewReady) {
            savedSubsamplingBackground = binding.subsamplingView.background
            binding.subsamplingView.background = Color.TRANSPARENT.toDrawable()
            savedGesturesVisibility = binding.gesturesView.visibility
            binding.gesturesView.visibility = View.INVISIBLE
        }
    }

    override fun onVerticalDragChanged(
        translationX: Float,
        translationY: Float,
        scale: Float,
        chromeAlpha: Float,
        mediaAlpha: Float
    ) {
        applyMediaTransform(binding.gesturesView, translationX, translationY, scale, mediaAlpha)
        applyMediaTransform(binding.gifViewFrame, translationX, translationY, scale, mediaAlpha)
        applyMediaTransform(binding.subsamplingView, translationX, translationY, scale, mediaAlpha)

        binding.photoDetails.alpha = savedPhotoDetailsAlpha * chromeAlpha
        binding.photoPortraitStripeWrapper.alpha = savedPortraitStripeAlpha * chromeAlpha
        binding.panoramaOutline.alpha = savedPanoramaAlpha * chromeAlpha
    }

    override fun onVerticalDragEnded() {
        isDraggingVertically = false
        applyMediaTransform(binding.gesturesView, 0f, 0f, 1f, 1f)
        applyMediaTransform(binding.gifViewFrame, 0f, 0f, 1f, 1f)
        applyMediaTransform(binding.subsamplingView, 0f, 0f, 1f, 1f)

        savedSubsamplingBackground?.let {
            binding.subsamplingView.background = it
        }
        savedSubsamplingBackground = null

        savedGesturesVisibility?.let {
            binding.gesturesView.visibility = it
        }
        savedGesturesVisibility = null

        binding.photoDetails.alpha = savedPhotoDetailsAlpha
        binding.photoPortraitStripeWrapper.alpha = savedPortraitStripeAlpha
        binding.panoramaOutline.alpha = savedPanoramaAlpha
    }

    private fun applyMediaTransform(view: View, tx: Float, ty: Float, scale: Float, alpha: Float) {
        view.translationX = tx
        view.translationY = ty
        view.scaleX = scale
        view.scaleY = scale
        view.alpha = alpha
    }

    private fun getDoubleTapZoomScale(width: Int, height: Int): Float {
        val bitmapAspectRatio = height / width.toFloat()
        val screenAspectRatio = screen.y / screen.x.toFloat()
        return when {
            abs(bitmapAspectRatio - screenAspectRatio) < SAME_ASPECT_RATIO_THRESHOLD -> DEFAULT_DOUBLE_TAP_ZOOM
            activity.portrait && bitmapAspectRatio <= screenAspectRatio -> screen.y / height.toFloat()
            activity.portrait -> screen.x / width.toFloat()
            bitmapAspectRatio >= screenAspectRatio -> screen.x / width.toFloat()
            else -> screen.y / height.toFloat()
        }
    }

    private fun getMinTileDpi(): Int {
        val metrics = activity.resources.displayMetrics
        val averageDpi = (metrics.xdpi + metrics.ydpi) / 2
        val device = "${Build.BRAND} ${Build.MODEL}".lowercase()
        return when {
            device == "motorola xt1685" || device == "google nexus 5x" -> WEIRD_TILE_DPI
            averageDpi > 400 -> HIGH_TILE_DPI
            averageDpi > 300 -> NORMAL_TILE_DPI
            else -> LOW_TILE_DPI
        }
    }
}
