package org.fossify.gallery.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

private const val METADATA_VERSION = 1
private const val METADATA_IV_SIZE_BYTES = 12

/** The index with its metadata encrypted on the way in and decrypted on the way out. */
internal class VaultCatalog(private val index: VaultIndex, masterKey: ByteArray) : AutoCloseable {
    // apart from the key of the files, which Tink derives from the master key on its own
    private val key = VaultCrypto.hkdf(masterKey, "gallery.vault.v1".toByteArray(), "metadata".toByteArray())

    fun items(): List<VaultItem> = index.items().map(::decrypt)

    fun item(id: String): VaultItem? = index.item(id)?.let(::decrypt)

    fun albums(): List<VaultAlbum> = index.albums().map { row ->
        read("album:${row.id}", row.metadata) { readAlbum(row.id) }
    }

    fun save(item: VaultItem) {
        val metadata = write("item:${item.id}") { writeItem(item) }
        index.saveItem(VaultItemRow(item.id, item.state.code, metadata))
    }

    fun save(album: VaultAlbum) {
        val metadata = write("album:${album.id}") { writeAlbum(album) }
        index.saveAlbum(VaultAlbumRow(album.id, metadata))
    }

    fun removeItem(id: String) = index.deleteItem(id)

    fun removeAlbum(id: String) = index.deleteAlbum(id)

    fun pruneEmptyAlbums() {
        do {
            val albums = albums()
            val used = items().mapNotNullTo(HashSet()) { it.albumId }
            albums.filter { it.keepWhenEmpty }.mapTo(used) { it.id }
            albums.mapNotNullTo(used) { it.parentId }
            val empty = albums.filterNot { it.id in used }
            empty.forEach { index.deleteAlbum(it.id) }
        } while (empty.isNotEmpty())
    }

    override fun close() = key.fill(0)

    private fun decrypt(row: VaultItemRow): VaultItem {
        val state = VaultItemState.entries.firstOrNull { it.code == row.state } ?: throw corrupted()
        return read("item:${row.id}", row.metadata) { readItem(row.id, state) }
    }

    private fun write(context: String, block: DataOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.writeByte(METADATA_VERSION)
            it.block()
        }

        val box = VaultCrypto.seal(key, bytes.toByteArray(), context.toByteArray())
        return box.iv + box.data
    }

    private fun <T> read(context: String, metadata: ByteArray, block: DataInputStream.() -> T): T {
        val box = metadata.takeIf { it.size > METADATA_IV_SIZE_BYTES }?.let {
            val iv = it.copyOfRange(0, METADATA_IV_SIZE_BYTES)
            VaultSealedBox(iv, it.copyOfRange(METADATA_IV_SIZE_BYTES, it.size))
        }
        val plain = box?.let { VaultCrypto.open(key, it, context.toByteArray()) } ?: throw corrupted()
        return DataInputStream(ByteArrayInputStream(plain)).use {
            if (it.readByte().toInt() != METADATA_VERSION) {
                throw corrupted()
            }

            it.block()
        }
    }

    private fun corrupted() = IOException("Corrupted vault index")
}

private fun DataOutputStream.writeItem(item: VaultItem) {
    writeUTF(item.albumId.orEmpty())
    writeUTF(item.name)
    writeUTF(item.sourcePath)
    writeInt(item.type)
    writeLong(item.size)
    writeLong(item.modified)
    writeLong(item.taken)
    writeUTF(item.sha256)
    writeUTF(item.restoreTemporaryPath)
    writeUTF(item.restoreTargetPath)
    writeInt(item.videoDuration)
    writeBoolean(item.isEdit)
}

private fun DataInputStream.readItem(id: String, state: VaultItemState) = VaultItem(
    id = id,
    albumId = readUTF().ifEmpty { null },
    name = readUTF(),
    sourcePath = readUTF(),
    type = readInt(),
    size = readLong(),
    modified = readLong(),
    taken = readLong(),
    state = state,
    sha256 = readUTF(),
    restoreTemporaryPath = readUTF(),
    restoreTargetPath = readUTF(),
    // items saved before the duration was stored end right here
    videoDuration = if (available() > 0) readInt() else 0,
    isEdit = available() > 0 && readBoolean()
)

private fun DataOutputStream.writeAlbum(album: VaultAlbum) {
    writeUTF(album.parentId.orEmpty())
    writeUTF(album.name)
    writeUTF(album.sourcePath)
    writeInt(album.sortOrder)
    writeBoolean(album.isPinned)
    writeBoolean(album.keepWhenEmpty)
    writeUTF(album.coverItemId.orEmpty())
}

private fun DataInputStream.readAlbum(id: String) = VaultAlbum(
    id = id,
    parentId = readUTF().ifEmpty { null },
    name = readUTF(),
    sourcePath = readUTF(),
    // albums saved before sort order was stored end right here
    sortOrder = if (available() > 0) readInt() else -1,
    isPinned = available() > 0 && readBoolean(),
    keepWhenEmpty = available() > 0 && readBoolean(),
    coverItemId = if (available() > 0) readUTF().ifEmpty { null } else null
)
