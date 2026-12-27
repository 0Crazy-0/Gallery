package org.fossify.gallery.vault

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.IOException
import java.nio.channels.SeekableByteChannel
import java.util.UUID

internal const val VAULT_SHARE_PATH = "shared"
private const val SHARE_LIFETIME_MILLIS = 10 * 60 * 1000L

/**
 * The items the user has chosen to share. Each one keeps a decrypting channel to that single file open, so that the
 * app receiving it can read it after the vault has locked. Nothing is decrypted to disk, and access expires.
 */
internal object VaultShares {
    /** How many shares stay open at once. Creating more revokes the oldest ones. */
    const val MAX_SHARES = 5

    private val channels = LinkedHashMap<String, SeekableByteChannel>()
    private val handler = Handler(Looper.getMainLooper())

    /** Returns the URI to hand to another app, or null if the vault is locked or the file cannot be read. */
    fun create(context: Context, item: VaultItem): Uri? {
        val channel = try {
            Vault.getInstance(context).withBlobs { it.openSeekableBlob(item.id) }
        } catch (ignored: IOException) {
            null
        } ?: return null

        // a random token, so that an earlier permission never gives access to a later share
        val token = UUID.randomUUID().toString()
        synchronized(this) {
            channels[token] = channel
            while (channels.size > MAX_SHARES) {
                revoke(channels.keys.first())
            }
        }
        handler.postDelayed({ revoke(token) }, SHARE_LIFETIME_MILLIS)

        return Uri.Builder()
            .scheme("content")
            .authority(vaultContentAuthority(context))
            .appendPath(VAULT_SHARE_PATH)
            .appendPath(token)
            .appendPath(item.name)
            .build()
    }

    @Synchronized
    fun channel(token: String): SeekableByteChannel? = channels[token]

    @Synchronized
    private fun revoke(token: String) {
        try {
            channels.remove(token)?.close()
        } catch (ignored: IOException) {
            // ignore close errors
        }
    }
}
