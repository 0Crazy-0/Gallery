package org.fossify.gallery.activities

import android.app.WallpaperManager
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.scale
import com.canhub.cropper.CropImageView
import org.fossify.commons.dialogs.RadioGroupDialog
import org.fossify.commons.extensions.checkAppSideloading
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.RadioItem
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ActivitySetWallpaperBinding
import org.fossify.gallery.helpers.OverflowPopupHelper

class SetWallpaperActivity : BaseCropActivity() {
    companion object {
        private const val RATIO_PORTRAIT = 0
        private const val RATIO_LANDSCAPE = 1
        private const val RATIO_SQUARE = 2
    }

    private var aspectRatio = RATIO_PORTRAIT
    private var wallpaperFlag = -1
    private var overflowPopupHelper: OverflowPopupHelper? = null

    lateinit var uri: Uri
    lateinit var wallpaperManager: WallpaperManager

    private val binding by viewBinding(ActivitySetWallpaperBinding::inflate)
    private val pickImageLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            handleImage(result.data!!)
        } else {
            finish()
        }
    }

    override val cropImageView: CropImageView
        get() = binding.cropImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(
            padBottomSystem = listOf(binding.activitySetWallpaperHolder)
        )
        setupBottomActions()

        if (checkAppSideloading()) {
            return
        }

        setupOptionsMenu()
        if (intent.data == null) {
            val pickIntent = Intent(applicationContext, MainActivity::class.java)
            pickIntent.action = Intent.ACTION_PICK
            pickIntent.type = "image/*"
            pickImageLauncher.launch(pickIntent)
            return
        }

        handleImage(intent)
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.setWallpaperAppbar, NavigationIcon.Arrow)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overflowPopupHelper?.hideImmediately()
    }

    private fun setupOptionsMenu() {
        overflowPopupHelper = OverflowPopupHelper(this).also {
            it.attachToToolbar(binding.setWallpaperToolbar)
        }
        binding.setWallpaperToolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.save -> confirmWallpaper()
                R.id.allow_changing_aspect_ratio -> binding.cropImageView.clearAspectRatio()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun handleImage(intent: Intent) {
        uri = intent.data!!
        if (uri.scheme != "file" && uri.scheme != "content") {
            toast(R.string.unknown_file_location)
            finish()
            return
        }

        wallpaperManager = WallpaperManager.getInstance(applicationContext)
        binding.cropImageView.apply {
            setImageUriAsync(uri)
        }

        setupAspectRatio()
    }

    private fun setupBottomActions() {
        binding.bottomSetWallpaperActions.bottomSetWallpaperAspectRatio.setOnClickListener {
            changeAspectRatio()
        }

        binding.bottomSetWallpaperActions.bottomSetWallpaperRotate.setOnClickListener {
            binding.cropImageView.rotateImage(90)
        }
    }

    private fun setupAspectRatio() {
        var widthToUse = wallpaperManager.desiredMinimumWidth
        val heightToUse = wallpaperManager.desiredMinimumHeight
        if (widthToUse == heightToUse) {
            widthToUse /= 2
        }

        when (aspectRatio) {
            RATIO_PORTRAIT -> binding.cropImageView.setAspectRatio(heightToUse, widthToUse)
            RATIO_LANDSCAPE -> binding.cropImageView.setAspectRatio(widthToUse, heightToUse)
            else -> binding.cropImageView.setAspectRatio(widthToUse, widthToUse)
        }
    }

    private fun changeAspectRatio() {
        aspectRatio = ++aspectRatio % (RATIO_SQUARE + 1)
        setupAspectRatio()
    }

    private fun confirmWallpaper() {
        val items = arrayListOf(
            RadioItem(WallpaperManager.FLAG_SYSTEM, getString(R.string.home_screen)),
            RadioItem(WallpaperManager.FLAG_LOCK, getString(R.string.lock_screen)),
            RadioItem(WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK, getString(R.string.home_and_lock_screen))
        )

        RadioGroupDialog(this, items) {
            wallpaperFlag = it as Int
            cropImage()
        }
    }

    override fun onImageCropped(bitmap: Bitmap?, error: Exception?) {
        if (isFinishing || isDestroyed) return
        if (error != null || bitmap == null) {
            toast("${getString(R.string.image_editing_failed)}: ${error?.message}")
            return
        }

        toast(R.string.setting_wallpaper)
        ensureBackgroundThread {
            val wantedHeight = wallpaperManager.desiredMinimumHeight
            val ratio = wantedHeight / bitmap.height.toFloat()
            val wantedWidth = (bitmap.width * ratio).toInt()
            try {
                val scaledBitmap = bitmap.scale(wantedWidth, wantedHeight)
                wallpaperManager.setBitmap(scaledBitmap, null, true, wallpaperFlag)
                setResult(RESULT_OK)
            } catch (ignored: OutOfMemoryError) {
                toast(org.fossify.commons.R.string.out_of_memory_error)
                setResult(RESULT_CANCELED)
            }
            finish()
        }
    }
}
