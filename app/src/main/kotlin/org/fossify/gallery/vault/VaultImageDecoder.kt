package org.fossify.gallery.vault

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.davemorrissey.labs.subscaleview.ImageDecoder
import org.fossify.gallery.helpers.RotateTransformation
import java.io.IOException

/** Decodes full-resolution vault images directly from the decrypted stream for zoom viewing. */
internal class VaultImageDecoder(
    private val itemId: String,
    private val modified: Long,
    private val degrees: Int = 0
) : ImageDecoder {

    override fun decode(context: Context, uri: Uri): Bitmap {
        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .skipMemoryCache(true)
            .fitCenter()
            .run {
                // Glide already applied the EXIF rotation, which the zoom view is going to apply on its own
                if (degrees != 0) transform(RotateTransformation(-degrees)) else this
            }

        val ref = VaultImageRef(id = itemId, isThumbnail = false, modified = modified)
        return Glide.with(context)
            .asBitmap()
            .load(ref)
            .apply(options)
            .submit(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
            .get() ?: throw IOException("Could not decode vault image")
    }
}
