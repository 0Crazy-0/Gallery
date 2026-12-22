package org.fossify.gallery.vault

import java.io.File

/** What the engine needs from the system and from the rest of the app. */
internal interface VaultPlatform {
    /** Root of the primary shared storage. SD cards and USB drives are not supported. */
    val storageRoot: File

    fun canModifyStorage(): Boolean

    /** One of the TYPE_ constants, or null for anything that is not a photo or a video. */
    fun mediaType(file: File): Int?

    /** When the photo or video was taken, or 0 if unknown. */
    fun dateTaken(file: File): Long

    /** A small preview, or null if none can be made. Nothing of it may be cached in plain form. */
    fun createThumbnail(file: File): ByteArray?

    /** Drops what the system and the app remember about [path]. It can be called more than once for a path. */
    fun onRemoved(path: String)

    fun onRestored(path: String)
}
