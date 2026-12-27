package org.fossify.gallery.vault

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import org.fossify.commons.extensions.getDuration
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isRawFast
import org.fossify.commons.extensions.isSvg
import org.fossify.commons.extensions.isVideoFast
import org.fossify.gallery.helpers.TYPE_GIFS
import org.fossify.gallery.helpers.TYPE_IMAGES
import org.fossify.gallery.helpers.TYPE_RAWS
import org.fossify.gallery.helpers.TYPE_SVGS
import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.math.roundToInt

private const val THUMBNAIL_SIZE_PX = 512
private const val THUMBNAIL_QUALITY = 85
private const val THUMBNAIL_TIMEOUT_SECONDS = 30L
private const val PATH_SELECTION = "${MediaStore.Images.Media.DATA} = ?"

internal class AndroidVaultPlatform(private val context: Context) : VaultPlatform {
    private val traces = VaultTraceCleaner(context)
    private val mediaStoreFiles get() = MediaStore.Files.getContentUri("external")

    @Suppress("DEPRECATION")
    override val storageRoot: File get() = Environment.getExternalStorageDirectory()

    override fun canModifyStorage(): Boolean {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
            return false
        }

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
            context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    override fun mediaType(file: File): Int? {
        val name = file.name
        return when {
            name.isImageFast() -> TYPE_IMAGES
            name.isVideoFast() -> TYPE_VIDEOS
            name.isGif() -> TYPE_GIFS
            name.isRawFast() -> TYPE_RAWS
            name.isSvg() -> TYPE_SVGS
            else -> null
        }
    }

    override fun dateTaken(file: File): Long {
        val projection = arrayOf(MediaStore.Images.Media.DATE_TAKEN)
        return try {
            context.contentResolver
                .query(mediaStoreFiles, projection, PATH_SELECTION, arrayOf(file.absolutePath), null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
        } catch (ignored: IllegalArgumentException) {
            0L
        } catch (ignored: SecurityException) {
            0L
        }
    }

    override fun videoDuration(file: File): Int = context.getDuration(file.absolutePath) ?: 0

    override fun videoDuration(content: SeekableByteChannel): Int {
        // reads through the decrypting channel, so no plain copy of the video is ever written
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(ChannelDataSource(content))
            val millis = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (millis / 1000.0).roundToInt()
        } catch (ignored: IOException) {
            0
        } catch (ignored: RuntimeException) {
            // what the retriever throws for content it cannot parse
            0
        } finally {
            retriever.release()
        }
    }

    override fun createThumbnail(file: File): ByteArray? {
        // caching either on disk or in memory would keep a plain copy around
        val target = Glide.with(context)
            .asBitmap()
            .load(file)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .skipMemoryCache(true)
            .fitCenter()
            .submit(THUMBNAIL_SIZE_PX, THUMBNAIL_SIZE_PX)

        return try {
            val bitmap = target.get(THUMBNAIL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            val output = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_QUALITY, output)
            output.toByteArray()
        } catch (ignored: ExecutionException) {
            null
        } catch (ignored: TimeoutException) {
            null
        } catch (ignored: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } finally {
            Glide.with(context).clear(target)
        }
    }

    override fun onRemoved(path: String) {
        try {
            // deleting the row deletes the file too, which by now could be a new one that was never copied
            if (File(path).exists()) {
                scan(path)
            } else {
                context.contentResolver.delete(mediaStoreFiles, PATH_SELECTION, arrayOf(path))
            }
        } catch (ignored: IllegalArgumentException) {
            scan(path)
        } catch (ignored: SecurityException) {
            scan(path)
        }
        traces.forgetFile(path)
    }

    override fun onRestored(path: String) = scan(path)

    override fun onFolderEmptied(path: String) = traces.forgetFolder(path)

    override fun onImportFinished() = traces.dropCachedPictures()

    // scanning a path that no longer exists drops its entry
    private fun scan(path: String) = MediaScannerConnection.scanFile(context, arrayOf(path), null, null)
}

private class ChannelDataSource(private val channel: SeekableByteChannel) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (position >= channel.size()) {
            return -1
        }

        channel.position(position)
        return channel.read(ByteBuffer.wrap(buffer, offset, size))
    }

    override fun getSize(): Long = channel.size()

    // the channel belongs to whoever opened it
    override fun close() = Unit
}
