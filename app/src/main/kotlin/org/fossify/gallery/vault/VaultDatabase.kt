package org.fossify.gallery.vault

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File

private const val DATABASE_NAME = "vault.db"

// losing this index loses the vault, so it must never get a destructive migration
@Database(entities = [VaultItemRow::class, VaultAlbumRow::class], version = 1, exportSchema = false)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun vaultIndex(): VaultIndex

    companion object {
        fun create(context: Context, directory: File): VaultDatabase {
            val path = File(directory, DATABASE_NAME).absolutePath
            return Room.databaseBuilder(context, VaultDatabase::class.java, path)
                // unlike with write-ahead logging, a committed journal entry survives a power loss
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .build()
        }
    }
}
