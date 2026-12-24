package org.fossify.gallery.vault

import java.io.File
import java.nio.channels.SeekableByteChannel

/** What the engine needs from the system and from the rest of the app. */
internal interface VaultPlatform {
    /** Root of the primary shared storage. SD cards and USB drives are not supported. */
    val storageRoot: File

    fun canModifyStorage(): Boolean

    /** One of the TYPE_ constants, or null for anything that is not a photo or a video. */
    fun mediaType(file: File): Int?

    /** When the photo or video was taken, or 0 if unknown. */
    fun dateTaken(file: File): Long

    /** Duration of a video in seconds, or 0 if unknown. */
    fun videoDuration(file: File): Int

    /** Same, for a video that is only available through [content], which is left open. */
    fun videoDuration(content: SeekableByteChannel): Int

    /** A small preview, or null if none can be made. Nothing of it may be cached in plain form. */
    fun createThumbnail(file: File): ByteArray?

    /** Drops what the system and the app remember about [path]. It can be called more than once for a path. */
    fun onRemoved(path: String)

    fun onRestored(path: String)

    /** Drops what the app remembers about a folder that was moved and has no photo or video left. */
    fun onFolderEmptied(path: String)

    /** Called once a batch of files has been moved in, to drop what can't be dropped file by file. */
    fun onImportFinished()
}
