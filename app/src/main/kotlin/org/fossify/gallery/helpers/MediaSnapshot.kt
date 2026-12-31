package org.fossify.gallery.helpers

/**
 * Keeps what [MediaFetcher] has already read, so several albums can be built from the same data.
 * Meant to live for a single pass and to be used from a single thread.
 */
class MediaSnapshot {
    private val reads = HashMap<Any, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> getOrRead(key: Any, read: () -> T) = reads.getOrPut(key, read) as T
}

enum class SharedRead {
    FAVORITES, LAST_MODIFIEDS, DATE_TAKENS, FOLDERS_TO_SCAN, ANDROID_11_MEDIA, VIDEO_DURATIONS
}

// the flags change the values the media of a folder is read with
data class FolderRead(
    val folder: String,
    val getProperDateTaken: Boolean,
    val getProperLastModified: Boolean,
    val getProperFileSize: Boolean
)
