package org.fossify.gallery.vault

import org.fossify.gallery.helpers.TYPE_VIDEOS
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

private const val DEPOSIT_PUBLIC_KEY_FILE = "deposit_pub"
private const val DEPOSIT_PRIVATE_KEY_FILE = "deposit_priv"
private const val DEPOSIT_DIRECTORY = "deposits"
private const val DEPOSIT_ENTRIES_DIRECTORY = "entries"
private const val DEPOSIT_KEY_VERSION = 1
private const val DEPOSIT_META_VERSION = 1
private const val DEPOSIT_RSA_KEY_SIZE_BITS = 2048
private const val DEPOSIT_RSA_TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
private const val DEPOSIT_PRIVATE_AAD = "gallery.vault.deposit.priv"
private const val DEPOSIT_HKDF_SALT = "gallery.vault.v1"
private const val DEPOSIT_HKDF_INFO = "deposit"
private const val FREE_SPACE_MARGIN_BYTES = 33_554_432L
// nothing past what older builds can read is written while the original is still there to be kept instead
private const val DEPOSIT_MAX_FOLDERS = 256
private const val DEPOSIT_MAX_META_BYTES = 1_048_576
// what is read: any folder chain that fits in a path of 4096 bytes, which earlier builds could write
private const val DEPOSIT_MAX_READ_FOLDERS = 2048
private const val DEPOSIT_MAX_READ_META_BYTES = 16_777_216
internal const val DEPOSIT_INGEST_BATCH_SIZE = 16

internal data class DepositBatchResult(
    val ingestedCount: Int,
    val duplicates: List<String>
)

private fun oaepSpec(): OAEPParameterSpec = OAEPParameterSpec(
    "SHA-256",
    "MGF1",
    MGF1ParameterSpec.SHA256,
    PSource.PSpecified.DEFAULT
)

private data class DepositFolder(val name: String, val sourcePath: String)

private data class DepositMetadata(
    val name: String,
    val sourcePath: String,
    val albumPath: String?,
    val folders: List<DepositFolder>,
    val type: Int,
    val size: Long,
    val modified: Long,
    val taken: Long,
    val sha256: String,
    val videoDuration: Int
)

/**
 * Allows adding encrypted files and metadata into a locked vault using only an RSA public key.
 * The private key is sealed with the vault master key, so deposited items can only be decrypted
 * and ingested once the user unlocks the vault.
 */
internal class VaultDeposit(
    private val vaultDirectory: File,
    private val platform: VaultPlatform,
    private val usableSpace: (File) -> Long = File::getUsableSpace
) {
    private val publicKeyFile = File(vaultDirectory, DEPOSIT_PUBLIC_KEY_FILE)
    private val privateKeyFile = File(vaultDirectory, DEPOSIT_PRIVATE_KEY_FILE)
    private val depositDirectory = File(vaultDirectory, DEPOSIT_DIRECTORY)
    private val entriesDirectory = File(depositDirectory, DEPOSIT_ENTRIES_DIRECTORY)

    // deposits still being written, which belong to their writer alone: it may yet take them back
    private val beingWritten = ConcurrentHashMap.newKeySet<String>()

    fun hasPublicKey(): Boolean = publicKeyFile.isFile

    fun hasKeypair(): Boolean = publicKeyFile.isFile && privateKeyFile.isFile

    /**
     * Lists pending deposit metadata files that have a matching wrapped key file, oldest first. Those whose writer has
     * not let go of them are left out, so nothing else touches their copies or originals. After a restart there is no
     * writer, and all that is on disk is listed.
     */
    fun pendingDepositFiles(): List<File> {
        return entriesDirectory.listFiles { file -> file.isFile && file.name.endsWith(".meta") }
            ?.filter { metaFile ->
                val depositId = metaFile.name.removeSuffix(".meta")
                isSafeDepositId(depositId) && depositId !in beingWritten &&
                    File(entriesDirectory, "$depositId.key").isFile
            }
            ?.sortedBy { it.lastModified() }
            .orEmpty()
    }

    /** Generates and saves the deposit keypair if it does not already exist. */
    fun ensureKeypair(masterKey: ByteArray) {
        if (publicKeyFile.isFile && privateKeyFile.isFile) {
            return
        }

        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(DEPOSIT_RSA_KEY_SIZE_BITS)
        val pair = generator.generateKeyPair()

        val wrapKey = derivePrivateWrapKey(masterKey)
        try {
            val encodedPrivate = pair.private.encoded
            val sealed = try {
                VaultCrypto.seal(wrapKey, encodedPrivate, DEPOSIT_PRIVATE_AAD.toByteArray())
            } finally {
                encodedPrivate.fill(0)
            }
            privateKeyFile.writeAtomically { output ->
                output.writeInt(DEPOSIT_KEY_VERSION)
                output.writeInt(sealed.iv.size)
                output.write(sealed.iv)
                output.writeInt(sealed.data.size)
                output.write(sealed.data)
            }
            val encodedPublic = pair.public.encoded
            publicKeyFile.writeAtomically { output ->
                output.writeInt(DEPOSIT_KEY_VERSION)
                output.writeInt(encodedPublic.size)
                output.write(encodedPublic)
            }
        } finally {
            wrapKey.fill(0)
        }
    }

    /** Encrypts and deposits files into the locked vault without needing the master key. */
    fun deposit(plan: VaultImportPlan, listener: VaultTransferListener = object : VaultTransferListener {}): VaultTransferReport {
        if (!platform.canModifyStorage()) {
            val refused = plan.files.map { VaultTransferResult(it.file.path, VaultOutcome.NO_PERMISSION) }
            return VaultTransferReport(refused)
        }

        val publicKey = loadPublicKey() ?: run {
            val failed = plan.files.map { VaultTransferResult(it.file.path, VaultOutcome.COPY_FAILED) }
            return VaultTransferReport(failed)
        }

        val foldersByPath = plan.folders.associateBy { it.path }
        val renamed = ArrayList<String>()
        val report = transferEach(plan.files, listener) { planned ->
            VaultTransferResult(planned.file.path, depositFile(planned, foldersByPath, publicKey, renamed))
        }

        platform.onImportFinished()
        return VaultTransferReport(report.results, renamed)
    }

    /**
     * Unwraps all pending deposits using the unlocked vault master key, saves their wrapped per-item keys into the
     * main vault, and removes the deposit files. Returns any paths found duplicated both in the vault and outside
     * with differing contents.
     */
    fun ingestAll(operation: VaultOperation, masterKey: ByteArray): List<String> {
        val metaFiles = pendingDepositFiles()
        if (metaFiles.isEmpty()) {
            return emptyList()
        }

        val duplicates = ArrayList<String>()
        var anyIngested = false
        for (chunk in metaFiles.chunked(DEPOSIT_INGEST_BATCH_SIZE)) {
            val batch = ingestBatch(chunk, operation, masterKey)
            if (batch.ingestedCount > 0) {
                anyIngested = true
            }
            duplicates.addAll(batch.duplicates)
        }

        if (anyIngested) {
            operation.catalog.pruneEmptyAlbums()
            platform.onImportFinished()
        }

        return duplicates
    }

    /**
     * Processes one batch of pending deposit metadata files while reusing the RSA cipher and album/item caches.
     * Flushes the `item_keys` directory once per batch strictly before any catalog row referencing those keys is saved.
     */
    fun ingestBatch(
        metaFiles: List<File>,
        operation: VaultOperation,
        masterKey: ByteArray
    ): DepositBatchResult {
        if (metaFiles.isEmpty()) {
            return DepositBatchResult(0, emptyList())
        }

        val privateKey = loadPrivateKey(masterKey) ?: return DepositBatchResult(0, emptyList())
        val unwrapper = RsaUnwrapper(privateKey)
        val albumsByPath = operation.catalog.albums().associateByTo(HashMap()) { it.sourcePath }
        val albumsById = albumsByPath.values.associateByTo(HashMap()) { it.id }
        val existingItemsById = operation.catalog.items().associateByTo(HashMap()) { it.id }

        val staged = ArrayList<StagedDeposit>(metaFiles.size)
        for (metaFile in metaFiles) {
            val depositId = metaFile.name.removeSuffix(".meta")
            val keyFile = File(entriesDirectory, "$depositId.key")
            if (!keyFile.isFile) {
                continue
            }

            val entry = try {
                stageOne(depositId, metaFile, keyFile, unwrapper, operation, existingItemsById)
            } catch (ignored: IOException) {
                null
            } catch (ignored: GeneralSecurityException) {
                null
            }

            if (entry != null) {
                staged.add(entry)
            }
        }

        if (staged.isEmpty()) {
            return DepositBatchResult(0, emptyList())
        }

        // Durability barrier: every item_keys/<id> file written above is synced in the directory
        // before any catalog row points to it.
        try {
            operation.blobs.syncItemKeysDirectory()
        } catch (ignored: IOException) {
            // .meta and .key stay on disk so that the next unlock tries again
            return DepositBatchResult(0, emptyList())
        }

        val duplicates = ArrayList<String>()
        var ingestedCount = 0
        for (entry in staged) {
            try {
                ensureAlbums(operation.catalog, entry.meta.folders, albumsByPath, albumsById)
                val albumId = entry.meta.albumPath?.let(albumsByPath::get)?.id
                val item = VaultItem(
                    id = entry.depositId,
                    albumId = albumId,
                    name = entry.meta.name,
                    sourcePath = entry.meta.sourcePath,
                    type = entry.meta.type,
                    size = entry.meta.size,
                    modified = entry.meta.modified,
                    taken = entry.meta.taken,
                    state = VaultItemState.STORED,
                    sha256 = entry.meta.sha256,
                    videoDuration = entry.meta.videoDuration
                )

                operation.catalog.save(item)
                existingItemsById[item.id] = item
                if (entry.duplicatePaths.isEmpty()) {
                    if (entry.sourceExisted) {
                        removeEmptyFolders(item.albumId, albumsById)
                    } else {
                        removeEmptyDirectoriesFast(item.albumId, albumsById)
                    }
                } else {
                    duplicates.addAll(entry.duplicatePaths)
                }
                entry.metaFile.delete()
                entry.keyFile.delete()
                ingestedCount++
            } catch (ignored: IOException) {
                // Leave .meta and .key on disk so the next unlock finishes this item safely.
            } catch (ignored: GeneralSecurityException) {
                // Leave .meta and .key on disk so the next unlock finishes this item safely.
            }
        }

        return DepositBatchResult(ingestedCount, duplicates)
    }

    private data class StagedDeposit(
        val depositId: String,
        val meta: DepositMetadata,
        val metaFile: File,
        val keyFile: File,
        val sourceExisted: Boolean,
        val duplicatePaths: List<String>
    )

    private fun stageOne(
        depositId: String,
        metaFile: File,
        keyFile: File,
        unwrapper: RsaUnwrapper,
        operation: VaultOperation,
        existingItemsById: Map<String, VaultItem>
    ): StagedDeposit? {
        if (!isSafeDepositId(depositId)) {
            return null
        }

        val wrappedItemKey = keyFile.readBytes()
        val itemKey = unwrapper.unwrap(wrappedItemKey) ?: return null
        try {
            if (itemKey.size != VAULT_KEY_SIZE_BYTES) {
                return null
            }

            val meta = readMetadata(depositId, metaFile, itemKey) ?: return null
            val targetBlob = operation.blobs.blob(depositId)
            if (!operation.blobs.publishLeftBehind(depositId)) {
                // a copy that could not be moved into place is still worth keeping the entry for
                if (!operation.blobs.temporaryBlob(depositId).isFile) {
                    metaFile.delete()
                    keyFile.delete()
                }
                return null
            }

            // the publication may have failed at the rename or at its sync, and all that follows, which deletes the
            // original or the entry, relies on the blob staying in place; the entry stays to try again if it cannot
            if (!operation.blobs.trySyncBlobDirectory()) {
                return null
            }

            // If a previous unlock crashed after saving the catalog row but before removing .meta/.key,
            // clean up the stale deposit files without overwriting later edits or renames.
            val existing = existingItemsById[depositId]
            if (existing != null && existing.state == VaultItemState.STORED && operation.blobs.itemKeyFile(depositId).isFile) {
                metaFile.delete()
                keyFile.delete()
                return null
            }

            // an interrupted move may have left the original under another name, which is then the one to judge
            val source = File(meta.sourcePath)
            val original = source.reclaim(depositId, platform) ?: return null

            // asked only once, so that an original which shows up meanwhile is never deleted without the check below
            val sourceExisted = original.exists()
            // the entry, which would repeat a deletion, only goes if that one is sure to stay,
            // and if the original is not just out of sight for lack of access
            if (!sourceExisted && !(platform.canModifyStorage() && original.trySyncParent())) {
                return null
            }
            if (sourceExisted) {
                if (!platform.canModifyStorage()) {
                    return null
                }
                // the original only goes once the deposited copy is proven to decrypt to it, which takes a while,
                // so what the original holds is read afterwards
                if (!operation.blobs.matches(targetBlob, depositId, meta.sha256, itemKey)) {
                    return null
                }
            }

            val duplicatePaths = ArrayList<String>()
            // whatever took its place is left alone, but it is one more copy outside if it holds the same
            if (original != source && source.length() == meta.size && source.holds(meta.sha256)) {
                duplicatePaths.add(source.path)
            }
            if (sourceExisted) {
                when (val retirement = original.retire(depositId, meta.sha256, meta.size, platform)) {
                    Retirement.Retired, Retirement.Gone -> {
                        // a name it was given is only looked at again, as removing by path could take a later file
                        if (original != source) {
                            platform.onRestored(original.path)
                        }
                        if (!source.exists()) {
                            platform.onRemoved(source.path)
                        } else {
                            platform.onRestored(source.path)
                        }
                    }

                    is Retirement.Changed -> duplicatePaths.add(retirement.path)
                    is Retirement.NotDeleted, Retirement.Stranded -> return null
                }
            } else if (!source.exists()) {
                platform.onRemoved(source.path)
            }

            // Seal the per-item key atomically under the master key; directory sync is batched by ingestBatch
            // strictly before any catalog row references this item id.
            operation.blobs.saveItemKey(depositId, itemKey, syncDirectory = false)
            return StagedDeposit(
                depositId = depositId,
                meta = meta,
                metaFile = metaFile,
                keyFile = keyFile,
                sourceExisted = sourceExisted,
                duplicatePaths = duplicatePaths
            )
        } finally {
            itemKey.fill(0)
        }
    }

    private fun isSafeDepositId(id: String): Boolean {
        return id.isNotEmpty() && !id.contains('/') && !id.contains('\\') && !id.contains("..")
    }

    private fun ensureAlbums(
        catalog: VaultCatalog,
        folders: List<DepositFolder>,
        albumsByPath: MutableMap<String, VaultAlbum>,
        albumsById: MutableMap<String, VaultAlbum>
    ) {
        folders.forEach { folder ->
            if (folder.sourcePath !in albumsByPath) {
                val parentId = File(folder.sourcePath).parent?.let(albumsByPath::get)?.id
                val album = VaultAlbum(UUID.randomUUID().toString(), parentId, folder.name, folder.sourcePath)
                catalog.save(album)
                albumsByPath[folder.sourcePath] = album
                albumsById[album.id] = album

                albumsByPath.values
                    .filter { it.parentId == null && File(it.sourcePath).parent == folder.sourcePath }
                    .forEach { child ->
                        val adopted = child.copy(parentId = album.id)
                        catalog.save(adopted)
                        albumsByPath[child.sourcePath] = adopted
                        albumsById[adopted.id] = adopted
                    }
            }
        }
    }

    private fun depositFile(
        planned: VaultPlannedFile,
        foldersByPath: Map<String, File>,
        publicKey: PublicKey,
        renamed: MutableList<String>
    ): VaultOutcome {
        val source = planned.file
        if (!source.isFile) {
            return VaultOutcome.SOURCE_MISSING
        }

        if (usableSpace(vaultDirectory) - FREE_SPACE_MARGIN_BYTES < source.length()) {
            return VaultOutcome.NOT_ENOUGH_SPACE
        }

        val depositId = UUID.randomUUID().toString()
        beingWritten.add(depositId)
        return try {
            writeDeposit(depositId, planned, foldersByPath, publicKey, renamed)
        } finally {
            // only now can the ingester take over whatever is left of it
            beingWritten.remove(depositId)
        }
    }

    private fun writeDeposit(
        depositId: String,
        planned: VaultPlannedFile,
        foldersByPath: Map<String, File>,
        publicKey: PublicKey,
        renamed: MutableList<String>
    ): VaultOutcome {
        val source = planned.file
        val itemKey = VaultCrypto.randomBytes(VAULT_KEY_SIZE_BYTES)
        // Encrypt directly into vault/blobs and vault/thumbs using the per-item key so unlock needs no re-encryption.
        val vaultBlobs = VaultBlobs(vaultDirectory, itemKey)
        val metaFile = File(entriesDirectory, "$depositId.meta")
        val keyFile = File(entriesDirectory, "$depositId.key")

        var sourceDeleted = false
        // set once the copy is proven good, from which point it must outlive an original that disappears
        var verified: DepositMetadata? = null
        try {
            val size = source.length()
            val modified = source.lastModified()
            val taken = platform.dateTaken(source)
            val videoDuration = if (planned.type == TYPE_VIDEOS) platform.videoDuration(source) else 0

            val sha256 = vaultBlobs.encrypt(depositId, source)
            if (!vaultBlobs.matches(vaultBlobs.temporaryBlob(depositId), depositId, sha256)) {
                cleanupDeposit(depositId, vaultBlobs, metaFile, keyFile)
                return VaultOutcome.COPY_FAILED
            }

            val folderChain = buildFolderChain(planned.albumPath, foldersByPath)
            val meta = DepositMetadata(
                name = source.name,
                sourcePath = source.path,
                albumPath = planned.albumPath,
                folders = folderChain,
                type = planned.type,
                size = size,
                modified = modified,
                taken = taken,
                sha256 = sha256,
                videoDuration = videoDuration
            )
            verified = meta

            vaultBlobs.publish(depositId)
            platform.createThumbnail(source)?.let { vaultBlobs.writeThumbnail(depositId, it) }

            val createdDepositDir = !depositDirectory.isDirectory
            val createdEntriesDir = !entriesDirectory.isDirectory
            val wrappedKey = wrapItemKey(publicKey, itemKey)
            val sealedMeta = sealMetadata(depositId, meta, itemKey)
            val isTooLarge = folderChain.size > DEPOSIT_MAX_FOLDERS || sealedMeta.data.size > DEPOSIT_MAX_META_BYTES
            // if the original has gone meanwhile, the entry is written whatever its size
            if (isTooLarge && source.exists()) {
                cleanupDeposit(depositId, vaultBlobs, metaFile, keyFile)
                return VaultOutcome.COPY_FAILED
            }
            keyFile.writeAtomically { it.write(wrappedKey) }
            writeMetadata(metaFile, sealedMeta)
            // Durability barrier: persist .key/.meta entries (and any newly created parent directories) before removing the original.
            entriesDirectory.syncDirectory()
            if (createdEntriesDir) {
                depositDirectory.syncDirectory()
            }
            if (createdDepositDir) {
                vaultDirectory.syncDirectory()
            }

            // one that is gone leaves the deposit as the only copy
            if (source.exists()) {
                val retirement = if (source.lastModified() != modified && source.exists()) {
                    Retirement.Changed(source.path)
                } else {
                    source.retire(depositId, sha256, size, platform)
                }

                when (retirement) {
                    is Retirement.Changed -> {
                        if (retirement.path != source.path) {
                            renamed.add(retirement.path)
                        }
                        cleanupDeposit(depositId, vaultBlobs, metaFile, keyFile)
                        return VaultOutcome.SOURCE_CHANGED
                    }

                    is Retirement.NotDeleted -> {
                        if (retirement.path != source.path) {
                            renamed.add(retirement.path)
                        }
                        cleanupDeposit(depositId, vaultBlobs, metaFile, keyFile)
                        return VaultOutcome.DELETE_FAILED
                    }

                    // the entry stays, so that ingestion gives the original its name back and finishes the move
                    Retirement.Stranded -> return VaultOutcome.DELETE_FAILED
                    Retirement.Retired, Retirement.Gone -> Unit
                }
            }
            sourceDeleted = true

            forgetOriginal(source, folderChain)
            return VaultOutcome.MOVED
        } catch (ignored: IOException) {
            return if (sourceDeleted) VaultOutcome.MOVED else rollBack(depositId, source, verified, itemKey, publicKey)
        } catch (ignored: GeneralSecurityException) {
            return if (sourceDeleted) VaultOutcome.MOVED else rollBack(depositId, source, verified, itemKey, publicKey)
        } catch (ignored: SecurityException) {
            return if (sourceDeleted) VaultOutcome.MOVED else rollBack(depositId, source, verified, itemKey, publicKey)
        } finally {
            itemKey.fill(0)
        }
    }

    /**
     * Undoes a deposit that failed, unless the original has gone by now and there is a verified copy, which is then the
     * only one and is kept.
     */
    private fun rollBack(
        depositId: String,
        source: File,
        verified: DepositMetadata?,
        itemKey: ByteArray,
        publicKey: PublicKey
    ): VaultOutcome {
        val vaultBlobs = VaultBlobs(vaultDirectory, itemKey)
        if (verified == null || source.exists()) {
            val metaFile = File(entriesDirectory, "$depositId.meta")
            val keyFile = File(entriesDirectory, "$depositId.key")
            cleanupDeposit(depositId, vaultBlobs, metaFile, keyFile)
            return VaultOutcome.COPY_FAILED
        }

        if (!keepDeposit(depositId, verified, itemKey, publicKey, vaultBlobs)) {
            return VaultOutcome.COPY_FAILED
        }

        forgetOriginal(source, verified.folders)
        return VaultOutcome.MOVED
    }

    private fun forgetOriginal(source: File, folderChain: List<DepositFolder>) {
        source.parentFile?.trySyncDirectory()
        platform.onRemoved(source.path)
        removeEmptyFolderFiles(folderChain)
    }

    /**
     * For a failure after the original has already gone, which leaves the verified copy as the only one. Nothing is
     * deleted, and whatever the deposit still lacks is written. Returns false if it could not be completed, or if the
     * entry or its blob is not sure to survive a restart.
     */
    private fun keepDeposit(
        depositId: String,
        meta: DepositMetadata,
        itemKey: ByteArray,
        publicKey: PublicKey,
        vaultBlobs: VaultBlobs
    ): Boolean {
        val isPublished = vaultBlobs.publishLeftBehind(depositId)
        return try {
            val keyFile = File(entriesDirectory, "$depositId.key")
            if (!keyFile.isFile) {
                val wrappedKey = wrapItemKey(publicKey, itemKey)
                keyFile.writeAtomically { it.write(wrappedKey) }
            }
            val metaFile = File(entriesDirectory, "$depositId.meta")
            if (!metaFile.isFile) {
                writeMetadata(metaFile, sealMetadata(depositId, meta, itemKey))
            }
            // the failure may have come before the normal path got to these, or from one of them
            entriesDirectory.syncDirectory()
            depositDirectory.syncDirectory()
            vaultDirectory.syncDirectory()
            isPublished && vaultBlobs.trySyncBlobDirectory()
        } catch (ignored: IOException) {
            false
        } catch (ignored: GeneralSecurityException) {
            false
        }
    }

    private fun writeMetadata(metaFile: File, sealedMeta: VaultSealedBox) {
        metaFile.writeAtomically { output ->
            output.writeInt(sealedMeta.iv.size)
            output.write(sealedMeta.iv)
            output.writeInt(sealedMeta.data.size)
            output.write(sealedMeta.data)
        }
    }

    private fun buildFolderChain(albumPath: String?, foldersByPath: Map<String, File>): List<DepositFolder> {
        if (albumPath == null) {
            return emptyList()
        }
        val chain = ArrayList<DepositFolder>()
        var current = foldersByPath[albumPath] ?: File(albumPath)
        while (current.path in foldersByPath) {
            chain.add(DepositFolder(current.name, current.path))
            current = current.parentFile ?: break
        }
        chain.reverse()
        return chain
    }

    private fun removeEmptyFolderFiles(folders: List<DepositFolder>) {
        folders.asReversed().forEach { entry ->
            val folder = File(entry.sourcePath)
            if (folder.isDirectory) {
                folder.delete()
            }
            if (!folder.holdsMedia()) {
                platform.onFolderEmptied(folder.path)
            }
        }
    }

    private fun removeEmptyFolders(albumId: String?, albums: Map<String, VaultAlbum>) {
        generateSequence(albums[albumId]) { albums[it.parentId] }
            .map { File(it.sourcePath) }
            .forEach { folder ->
                if (folder.isDirectory) {
                    folder.delete()
                }
                if (!folder.holdsMedia()) {
                    platform.onFolderEmptied(folder.path)
                }
            }
    }

    private fun removeEmptyDirectoriesFast(albumId: String?, albums: Map<String, VaultAlbum>) {
        generateSequence(albums[albumId]) { albums[it.parentId] }
            .map { File(it.sourcePath) }
            .forEach { folder ->
                // POSIX rmdir only succeeds on a strictly empty directory, avoiding recursive walks when
                // depositFile already removed the media.
                if (folder.isDirectory && folder.delete()) {
                    platform.onFolderEmptied(folder.path)
                }
            }
    }

    private fun File.holdsMedia(): Boolean {
        return walkTopDown()
            .onEnter { !Files.isSymbolicLink(it.toPath()) }
            .any { it.isFile && platform.mediaType(it) != null }
    }

    private fun cleanupDeposit(depositId: String, depositBlobs: VaultBlobs, metaFile: File, keyFile: File) {
        depositBlobs.delete(depositId)
        metaFile.delete()
        keyFile.delete()
    }

    private fun derivePrivateWrapKey(masterKey: ByteArray): ByteArray {
        return VaultCrypto.hkdf(masterKey, DEPOSIT_HKDF_SALT.toByteArray(), DEPOSIT_HKDF_INFO.toByteArray())
    }

    private fun loadPublicKey(): PublicKey? {
        if (!publicKeyFile.isFile) {
            return null
        }
        return try {
            publicKeyFile.readData { input ->
                if (input.readInt() != DEPOSIT_KEY_VERSION) {
                    return@readData null
                }
                val size = input.readInt()
                if (size !in 1..8192) {
                    return@readData null
                }
                val bytes = ByteArray(size).also(input::readFully)
                KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(bytes))
            }
        } catch (ignored: IOException) {
            null
        } catch (ignored: GeneralSecurityException) {
            null
        }
    }

    private fun loadPrivateKey(masterKey: ByteArray): PrivateKey? {
        if (!privateKeyFile.isFile) {
            return null
        }
        val wrapKey = derivePrivateWrapKey(masterKey)
        return try {
            val box = privateKeyFile.readData { input ->
                if (input.readInt() != DEPOSIT_KEY_VERSION) {
                    return@readData null
                }
                val ivSize = input.readInt()
                if (ivSize !in 1..64) {
                    return@readData null
                }
                val iv = ByteArray(ivSize).also(input::readFully)
                val dataSize = input.readInt()
                if (dataSize !in 1..16384) {
                    return@readData null
                }
                val data = ByteArray(dataSize).also(input::readFully)
                VaultSealedBox(iv, data)
            } ?: return null
            val plain = VaultCrypto.open(wrapKey, box, DEPOSIT_PRIVATE_AAD.toByteArray()) ?: return null
            try {
                KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(plain))
            } finally {
                plain.fill(0)
            }
        } catch (ignored: IOException) {
            null
        } catch (ignored: GeneralSecurityException) {
            null
        } finally {
            wrapKey.fill(0)
        }
    }

    private fun wrapItemKey(publicKey: PublicKey, itemKey: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(DEPOSIT_RSA_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, oaepSpec())
        return cipher.doFinal(itemKey)
    }

    private class RsaUnwrapper(private val privateKey: PrivateKey) {
        private var cipher: Cipher? = null

        fun unwrap(wrapped: ByteArray): ByteArray? {
            return try {
                val active = cipher ?: Cipher.getInstance(DEPOSIT_RSA_TRANSFORMATION).apply {
                    init(Cipher.DECRYPT_MODE, privateKey, oaepSpec())
                }.also { cipher = it }
                active.doFinal(wrapped)
            } catch (ignored: GeneralSecurityException) {
                // Discard the cipher after an error so a provider quirk cannot poison subsequent items.
                cipher = null
                null
            }
        }
    }

    private fun sealMetadata(depositId: String, meta: DepositMetadata, itemKey: ByteArray): VaultSealedBox {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { output ->
            output.writeByte(DEPOSIT_META_VERSION)
            output.writeUTF(meta.name)
            output.writeUTF(meta.sourcePath)
            output.writeUTF(meta.albumPath.orEmpty())
            output.writeInt(meta.folders.size)
            meta.folders.forEach { folder ->
                output.writeUTF(folder.name)
                output.writeUTF(folder.sourcePath)
            }
            output.writeInt(meta.type)
            output.writeLong(meta.size)
            output.writeLong(meta.modified)
            output.writeLong(meta.taken)
            output.writeUTF(meta.sha256)
            output.writeInt(meta.videoDuration)
        }
        return VaultCrypto.seal(itemKey, bytes.toByteArray(), "deposit:$depositId".toByteArray())
    }

    private fun readMetadata(depositId: String, metaFile: File, itemKey: ByteArray): DepositMetadata? {
        val box = metaFile.readData { input ->
            val ivSize = input.readInt()
            if (ivSize !in 1..64) {
                return@readData null
            }
            val iv = ByteArray(ivSize).also(input::readFully)
            val dataSize = input.readInt()
            if (dataSize !in 1..DEPOSIT_MAX_READ_META_BYTES) {
                return@readData null
            }
            val data = ByteArray(dataSize).also(input::readFully)
            VaultSealedBox(iv, data)
        } ?: return null

        val plain = VaultCrypto.open(itemKey, box, "deposit:$depositId".toByteArray()) ?: return null
        return DataInputStream(ByteArrayInputStream(plain)).use { input ->
            if (input.readByte().toInt() != DEPOSIT_META_VERSION) {
                return@use null
            }
            val name = input.readUTF()
            val sourcePath = input.readUTF()
            val albumPath = input.readUTF().ifEmpty { null }
            val folderCount = input.readInt()
            if (folderCount !in 0..DEPOSIT_MAX_READ_FOLDERS) {
                return@use null
            }
            val folders = List(folderCount) {
                DepositFolder(input.readUTF(), input.readUTF())
            }
            DepositMetadata(
                name = name,
                sourcePath = sourcePath,
                albumPath = albumPath,
                folders = folders,
                type = input.readInt(),
                size = input.readLong(),
                modified = input.readLong(),
                taken = input.readLong(),
                sha256 = input.readUTF(),
                videoDuration = input.readInt()
            )
        }
    }
}
