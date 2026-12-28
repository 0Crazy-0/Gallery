package org.fossify.gallery.vault

import android.content.Context
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.signature.ObjectKey
import java.io.IOException
import java.io.InputStream

/** Decrypts vault thumbnails and images on the fly for Glide without touching the disk cache. */
internal class VaultGlideModelLoader(
    private val context: Context
) : ModelLoader<VaultImageRef, InputStream> {

    override fun buildLoadData(
        model: VaultImageRef,
        width: Int,
        height: Int,
        options: Options
    ): ModelLoader.LoadData<InputStream> {
        val key = ObjectKey("vault-${model.id}-${model.isThumbnail}-${model.modified}")
        return ModelLoader.LoadData(key, VaultDataFetcher(context.applicationContext, model))
    }

    override fun handles(model: VaultImageRef): Boolean = model.id.isNotEmpty()

    class Factory(private val context: Context) : ModelLoaderFactory<VaultImageRef, InputStream> {
        override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<VaultImageRef, InputStream> {
            return VaultGlideModelLoader(context.applicationContext)
        }

        override fun teardown() = Unit
    }

    private class VaultDataFetcher(
        private val context: Context,
        private val ref: VaultImageRef
    ) : DataFetcher<InputStream> {
        private var stream: InputStream? = null

        override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
            val opened = try {
                Vault.getInstance(context).withBlobs { blobs ->
                    if (ref.isThumbnail) {
                        blobs.openThumbnail(ref.id)
                    } else {
                        blobs.openBlob(ref.id)
                    }
                }
            } catch (error: IOException) {
                callback.onLoadFailed(error)
                return
            }

            if (opened == null) {
                callback.onLoadFailed(IOException("Vault is locked"))
                return
            }

            stream = opened
            callback.onDataReady(opened)
        }

        override fun cleanup() {
            try {
                stream?.close()
            } catch (ignored: IOException) {
                // ignore close errors
            }
            stream = null
        }

        override fun cancel() {
            cleanup()
        }

        override fun getDataClass(): Class<InputStream> = InputStream::class.java

        override fun getDataSource(): DataSource = DataSource.LOCAL
    }
}
