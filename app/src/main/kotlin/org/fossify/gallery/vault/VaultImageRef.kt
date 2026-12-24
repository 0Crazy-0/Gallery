package org.fossify.gallery.vault

/** Identifies an encrypted image inside the vault without leaking its real name or path. */
data class VaultImageRef(
    val id: String,
    val isThumbnail: Boolean,
    val modified: Long = 0L,
    val isGif: Boolean = false
)
