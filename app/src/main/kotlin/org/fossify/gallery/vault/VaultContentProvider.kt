package org.fossify.gallery.vault

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import android.webkit.MimeTypeMap
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

private const val AUTHORITY_SUFFIX = ".vaultmedia"

internal fun vaultContentAuthority(context: Context) = context.packageName + AUTHORITY_SUFFIX

/** The name is only there for its extension. The item is found by its id. */
internal fun vaultContentUri(context: Context, itemId: String, name: String): Uri = Uri.Builder()
    .scheme("content")
    .authority(vaultContentAuthority(context))
    .appendPath(itemId)
    .appendPath(name)
    .build()

/**
 * Lets the parts of the app that only understand URIs, such as the zoom view and the editor, read vault items.
 * Content is decrypted on demand into memory and nothing is written to disk. It is not exported, and other apps only
 * get the URIs the user shares with them.
 */
class VaultContentProvider : ContentProvider() {
    private val handler by lazy {
        Handler(HandlerThread("vault-content").apply { start() }.looper)
    }

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val context = context ?: throw FileNotFoundException()
        val itemId = uri.pathSegments.firstOrNull()
        if (mode != "r" || itemId == null) {
            throw FileNotFoundException("Vault items are read only")
        }

        // a shared item has its own channel, which outlives the session and is closed when the share expires
        val isShared = itemId == VAULT_SHARE_PATH
        val channel = if (isShared) {
            sharedChannel(uri) ?: throw FileNotFoundException("This share has expired")
        } else {
            try {
                Vault.getInstance(context).withBlobs { it.openSeekableBlob(itemId) }
            } catch (error: IOException) {
                throw FileNotFoundException(error.message)
            } ?: throw FileNotFoundException("Vault is locked")
        }

        val callback = ChannelCallback(channel, closeOnRelease = !isShared)
        var descriptor: ParcelFileDescriptor? = null
        try {
            val storage = context.getSystemService(StorageManager::class.java)
            descriptor = storage.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, callback, handler)
            return descriptor
        } finally {
            // without a descriptor the system never releases the callback, so a channel we own has to be closed here
            if (descriptor == null) {
                callback.onRelease()
            }
        }
    }

    private fun sharedChannel(uri: Uri) = uri.pathSegments.getOrNull(1)?.let(VaultShares::channel)

    override fun getType(uri: Uri): String? {
        val extension = uri.lastPathSegment.orEmpty().substringAfterLast('.').lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        // receiving apps usually want to know the size before reading
        val size = if (uri.pathSegments.firstOrNull() == VAULT_SHARE_PATH) sharedChannel(uri)?.size() else null
        val values = mapOf<String, Any?>(
            OpenableColumns.DISPLAY_NAME to uri.lastPathSegment,
            OpenableColumns.SIZE to size
        )
        val columns = (projection?.toList() ?: values.keys.toList()).filter { it in values }
        return MatrixCursor(columns.toTypedArray()).apply {
            addRow(columns.map { values[it] })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    private class ChannelCallback(
        private val channel: SeekableByteChannel,
        private val closeOnRelease: Boolean
    ) : ProxyFileDescriptorCallback() {
        override fun onGetSize(): Long = channel.size()

        override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
            return try {
                channel.position(offset)
                val buffer = ByteBuffer.wrap(data, 0, size)
                @Suppress("ControlFlowWithEmptyBody")
                while (buffer.hasRemaining() && channel.read(buffer) > 0) {
                }
                buffer.position()
            } catch (ignored: IOException) {
                throw ErrnoException("onRead", OsConstants.EIO)
            }
        }

        override fun onRelease() {
            if (!closeOnRelease) {
                return
            }

            try {
                channel.close()
            } catch (ignored: IOException) {
                // ignore close errors
            }
        }
    }
}
