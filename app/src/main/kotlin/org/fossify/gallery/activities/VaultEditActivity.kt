package org.fossify.gallery.activities

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.core.graphics.scale
import org.fossify.commons.extensions.getCompressionFormat
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.gallery.R
import org.fossify.gallery.vault.Vault
import org.fossify.gallery.vault.VaultDialogs
import org.fossify.gallery.vault.VaultEdit
import org.fossify.gallery.vault.VaultExif
import org.fossify.gallery.vault.VaultSessionGuard
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max

private const val QUALITY = 90
private const val THUMBNAIL_SIZE_PX = 512
private const val THUMBNAIL_QUALITY = 85

/** The regular editor, for a vault image. The result is encrypted straight from memory back into the vault. */
class VaultEditActivity : EditActivity() {
    companion object {
        const val EXTRA_SAVED_ID = "vault_saved_id"
    }

    private var sessionGuard: VaultSessionGuard? = null
    private var isSaving = false

    override val isVaultEdit = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sessionGuard = VaultSessionGuard(this, lockOnFinish = false) {
            if (!isFinishing && !isDestroyed) {
                finish()
            }
        }.apply { attach() }

        if (!Vault.getInstance(this).session.isUnlocked) {
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        sessionGuard?.onStart()
        if (!Vault.getInstance(this).session.isUnlocked) {
            finish()
        }
    }

    override fun onStop() {
        super.onStop()
        sessionGuard?.onStop()
    }

    override fun onDestroy() {
        sessionGuard?.onDestroy()
        super.onDestroy()
    }

    // going back to the viewer must not lock the vault
    override fun finish() {
        sessionGuard?.suppressNextLock()
        super.finish()
    }

    override fun resolveVaultSaveAs(onConfirmed: (String) -> Unit) {
        val (base, extension) = vaultFileNameParts() ?: return
        runOnUiThread {
            VaultDialogs.showNameDialog(this, org.fossify.commons.R.string.save_as, "${base}_1.$extension", onConfirmed)
        }
    }

    override fun saveToVault(bitmap: Bitmap, overwrite: Boolean, saveName: String?) {
        val (base, extension) = vaultFileNameParts() ?: return
        runOnUiThread {
            when {
                overwrite -> write(bitmap, "$base.$extension", overwrite = true)
                saveName != null -> write(bitmap, saveName, overwrite = false)
                else -> VaultDialogs.showNameDialog(this, org.fossify.commons.R.string.save_as, "${base}_1.$extension") {
                    write(bitmap, it, overwrite = false)
                }
            }
        }
    }

    private fun vaultFileNameParts(): Pair<String, String>? {
        val currentName = intent.data?.lastPathSegment ?: return null
        val base = currentName.substringBeforeLast('.')
        val extension = currentName.substringAfterLast('.', "").takeIf {
            it.lowercase() in listOf("jpg", "jpeg", "png", "webp")
        } ?: "jpg"
        return base to extension
    }

    private fun write(bitmap: Bitmap, name: String, overwrite: Boolean) {
        val source = intent.data ?: return
        val sourceId = source.pathSegments.firstOrNull() ?: return
        if (isSaving) {
            return
        }

        isSaving = true
        toast(org.fossify.commons.R.string.saving)
        ensureBackgroundThread {
            val saved = try {
                val format = name.getCompressionFormat()
                var content = bitmap.encode(format, QUALITY)
                if (format == Bitmap.CompressFormat.JPEG) {
                    content = contentResolver.openInputStream(source)?.use { VaultExif.copy(it, content) } ?: content
                }

                val edit = VaultEdit(sourceId, name, content, thumbnailOf(bitmap), overwrite)
                Vault.getInstance(this).engine.saveEdited(edit)
            } catch (ignored: IOException) {
                null
            } catch (ignored: OutOfMemoryError) {
                null
            }

            runOnUiThread {
                isSaving = false
                if (saved == null) {
                    toast(R.string.image_editing_failed)
                } else {
                    toast(org.fossify.commons.R.string.file_saved)
                    setResult(RESULT_OK, Intent().putExtra(EXTRA_SAVED_ID, saved.id))
                    finish()
                }
            }
        }
    }

    private fun Bitmap.encode(format: Bitmap.CompressFormat, quality: Int): ByteArray {
        val output = ByteArrayOutputStream()
        if (!compress(format, quality, output)) {
            throw IOException("Could not encode the image")
        }
        return output.toByteArray()
    }

    private fun thumbnailOf(bitmap: Bitmap): ByteArray {
        val factor = (THUMBNAIL_SIZE_PX.toFloat() / max(bitmap.width, bitmap.height)).coerceAtMost(1f)
        val width = (bitmap.width * factor).toInt().coerceAtLeast(1)
        val height = (bitmap.height * factor).toInt().coerceAtLeast(1)
        return bitmap.scale(width, height).encode(Bitmap.CompressFormat.JPEG, THUMBNAIL_QUALITY)
    }
}
