package org.fossify.gallery.interfaces

import androidx.room.*
import org.fossify.gallery.models.Medium

@Dao
interface MediumDao {
    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts = 0 AND parent_path = :path COLLATE NOCASE")
    fun getMediaFromPath(path: String): List<Medium>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, " +
            "video_duration, is_favorite, deleted_ts, media_store_id FROM media " +
            "WHERE deleted_ts = 0 AND parent_path COLLATE NOCASE IN (:paths)"
    )
    fun getMediaFromPaths(paths: List<String>): List<Medium>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, " +
            "video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts = 0"
    )
    fun getAllMedia(): List<Medium>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query(
        "SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, " +
            "video_duration, is_favorite, deleted_ts, media_store_id FROM media " +
            "WHERE deleted_ts = 0 AND (parent_path = :path COLLATE NOCASE " +
            "OR parent_path LIKE :subfolderPattern ESCAPE '\\')"
    )
    fun getMediaFromPathWithSubfolders(path: String, subfolderPattern: String): List<Medium>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts = 0 AND is_favorite = 1")
    fun getFavorites(): List<Medium>

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts = 0 AND full_path COLLATE NOCASE IN (:paths)")
    fun getMediaFromFullPaths(paths: List<String>): List<Medium>

    @Query("SELECT COUNT(filename) FROM media WHERE deleted_ts = 0 AND is_favorite = 1")
    fun getFavoritesCount(): Long

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts != 0")
    fun getDeletedMedia(): List<Medium>

    @Query("SELECT COUNT(filename) FROM media WHERE deleted_ts != 0")
    fun getDeletedMediaCount(): Long

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts != 0 AND full_path = :path COLLATE NOCASE")
    fun getDeletedMediaFromFullPath(path: String): Medium?

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE deleted_ts < :timestmap AND deleted_ts != 0")
    fun getOldRecycleBinItems(timestmap: Long): List<Medium>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(medium: Medium)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun replaceAll(media: List<Medium>)

    @SuppressWarnings(RoomWarnings.QUERY_MISMATCH)
    @Query("SELECT filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts, media_store_id FROM media WHERE full_path IN (:paths) AND video_duration > 0")
    fun getMediaWithDuration(paths: List<String>): List<Medium>

    // a video with no duration was fetched without reading it, do not let it erase the saved one
    @Transaction
    fun insertAll(media: List<Medium>) {
        val saved = media.filter { it.isVideo() && it.videoDuration == 0 }
            .map { it.path }
            .chunked(900)
            .flatMap { getMediaWithDuration(it) }
            .associateBy { it.path }

        replaceAll(media.map { medium ->
            val previous = saved[medium.path]
            // a different size means the file was replaced, its old duration does not apply anymore
            if (previous != null && (previous.size == medium.size || previous.size == 0L || medium.size == 0L)) {
                medium.copy(videoDuration = previous.videoDuration)
            } else {
                medium
            }
        })
    }

    @Delete
    fun deleteMedia(vararg medium: Medium)

    @Query("DELETE FROM media WHERE full_path = :path COLLATE NOCASE")
    fun deleteMediumPath(path: String)

    @Query(
        "DELETE FROM media WHERE deleted_ts = 0 AND " +
            "(parent_path = :path COLLATE NOCASE OR parent_path LIKE :subfolderPattern ESCAPE '\\')"
    )
    fun deleteMediaInDirectory(path: String, subfolderPattern: String)

    @Query("UPDATE OR REPLACE media SET filename = :newFilename, full_path = :newFullPath, parent_path = :newParentPath WHERE full_path = :oldPath COLLATE NOCASE")
    fun updateMedium(newFilename: String, newFullPath: String, newParentPath: String, oldPath: String)

    @Query("UPDATE OR REPLACE media SET full_path = :newPath, deleted_ts = :deletedTS WHERE full_path = :oldPath COLLATE NOCASE")
    fun updateDeleted(newPath: String, deletedTS: Long, oldPath: String): Int

    @Query("UPDATE media SET type = :type WHERE deleted_ts = 0 AND full_path = :path COLLATE NOCASE")
    fun updateType(path: String, type: Int)

    @Query("UPDATE media SET date_taken = :dateTaken WHERE full_path = :path COLLATE NOCASE")
    fun updateFavoriteDateTaken(path: String, dateTaken: Long)

    @Query("UPDATE media SET is_favorite = :isFavorite WHERE full_path = :path COLLATE NOCASE")
    fun updateFavorite(path: String, isFavorite: Boolean)

    @Query("UPDATE media SET is_favorite = 0")
    fun clearFavorites()

    @Query("DELETE FROM media WHERE deleted_ts != 0")
    fun clearRecycleBin()
}
