package org.fossify.gallery.vault

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

internal const val VAULT_URI_SCHEME = "vault"

/** Builds a Media3 URI for a vault item that never exposes a real filesystem path. */
internal fun vaultMediaUri(itemId: String): Uri = Uri.Builder().scheme(VAULT_URI_SCHEME).authority(itemId).build()

/** Media3 DataSource backed by Tink's seekable decrypting channel for encrypted video playback. */
@OptIn(UnstableApi::class)
internal class VaultVideoDataSource(private val context: Context) : BaseDataSource(/* isNetwork = */ false) {
    private var channel: SeekableByteChannel? = null
    private var uri: Uri? = null
    private var bytesRemaining: Long = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        val itemId = dataSpec.uri.authority
            ?: throw IOException("Missing vault item id")

        transferInitializing(dataSpec)

        val seekable = Vault.getInstance(context).withBlobs { blobs ->
            blobs.openSeekableBlob(itemId)
        } ?: throw IOException("Vault is locked")

        channel = seekable
        try {
            val totalSize = seekable.size()
            if (dataSpec.position > totalSize) {
                throw IOException("Requested position past end of stream")
            }
            seekable.position(dataSpec.position)
            bytesRemaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                dataSpec.length
            } else {
                totalSize - dataSpec.position
            }
        } catch (error: IOException) {
            closeChannel()
            throw error
        }

        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) {
            return 0
        }
        if (bytesRemaining == 0L) {
            return C.RESULT_END_OF_INPUT
        }

        val seekable = channel ?: throw IOException("Vault stream closed")
        val bytesToRead = minOf(length.toLong(), bytesRemaining).toInt()
        val byteBuffer = ByteBuffer.wrap(buffer, offset, bytesToRead)
        val read = seekable.read(byteBuffer)
        if (read <= 0) {
            return C.RESULT_END_OF_INPUT
        }

        bytesRemaining -= read
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        closeChannel()
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun closeChannel() {
        try {
            channel?.close()
        } catch (ignored: IOException) {
            // ignore close errors
        }
        channel = null
    }

    class Factory(private val context: Context) : DataSource.Factory {
        override fun createDataSource(): DataSource = VaultVideoDataSource(context.applicationContext)
    }
}
