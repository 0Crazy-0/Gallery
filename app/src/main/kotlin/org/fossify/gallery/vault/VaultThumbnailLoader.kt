package org.fossify.gallery.vault

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.MultiTransformation
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.FitCenter
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import org.fossify.gallery.R
import org.fossify.gallery.helpers.ROUNDED_CORNERS_BIG
import org.fossify.gallery.helpers.ROUNDED_CORNERS_NONE
import org.fossify.gallery.helpers.ROUNDED_CORNERS_SMALL

/** Loads encrypted vault thumbnails via Glide with disk caching strictly disabled. */
internal object VaultThumbnailLoader {

    fun load(
        context: Context,
        ref: VaultImageRef,
        target: ImageView,
        cropThumbnails: Boolean,
        roundCorners: Int,
        animateGifs: Boolean,
        onError: (() -> Unit)? = null
    ) {
        val scaleTransform = if (cropThumbnails) CenterCrop() else FitCenter()
        val radius = when (roundCorners) {
            ROUNDED_CORNERS_SMALL -> context.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.rounded_corner_radius_small)
            ROUNDED_CORNERS_BIG -> context.resources.getDimensionPixelSize(org.fossify.commons.R.dimen.rounded_corner_radius_big)
            else -> 0
        }

        // as outside of the vault, only thumbnails without rounded corners are animated
        val animate = animateGifs && ref.isGif && roundCorners == ROUNDED_CORNERS_NONE
        // the stored thumbnail is a still picture, the animation is only in the file itself
        val model = if (animate) ref.copy(isThumbnail = false) else ref

        val options = RequestOptions()
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            // the screen transition draws the thumbnails in software
            .disallowHardwareConfig()
            .let { base ->
                if (radius > 0) {
                    base.transform(MultiTransformation(scaleTransform, RoundedCorners(radius)))
                } else {
                    base.transform(scaleTransform)
                }
            }
            .let { base ->
                // without asking for a Drawable, Glide picks a still bitmap decoder for GIFs too
                if (animate) base.decode(Drawable::class.java) else base
            }

        Glide.with(context)
            .load(model)
            .apply(options)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    if (onError != null) {
                        onError()
                        return true
                    }
                    return false
                }

                override fun onResourceReady(
                    resource: Drawable,
                    model: Any,
                    target: Target<Drawable>?,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean = false
            })
            .into(target)
    }
}
