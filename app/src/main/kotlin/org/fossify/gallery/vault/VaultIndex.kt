package org.fossify.gallery.vault

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/** Only the id and the journal state are stored in the clear. */
@Entity(tableName = "items")
internal class VaultItemRow(@PrimaryKey val id: String, val state: Int, val metadata: ByteArray)

@Entity(tableName = "albums")
internal class VaultAlbumRow(@PrimaryKey val id: String, val metadata: ByteArray)

/** The vault's own index and journal. */
@Dao
internal interface VaultIndex {
    @Query("SELECT * FROM items")
    fun items(): List<VaultItemRow>

    @Query("SELECT * FROM items WHERE id = :id")
    fun item(id: String): VaultItemRow?

    @Query("SELECT * FROM albums")
    fun albums(): List<VaultAlbumRow>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveItem(row: VaultItemRow)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveAlbum(row: VaultAlbumRow)

    @Query("DELETE FROM items WHERE id = :id")
    fun deleteItem(id: String)

    @Query("DELETE FROM albums WHERE id = :id")
    fun deleteAlbum(id: String)
}
