package org.fossify.gallery.vault

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Base64

private const val COPY_BUFFER_SIZE_BYTES = 65_536

/** Replaces [this] file in one step, so a crash leaves either the previous or the new content, never a mix. */
internal fun File.writeAtomically(syncDirectory: Boolean = true, write: (DataOutputStream) -> Unit) {
    val directory = parentFile ?: throw IOException("Missing parent directory")
    directory.ensureDirectory()

    val temporary = File(directory, "$name.tmp")
    FileOutputStream(temporary).use { fileStream ->
        val output = DataOutputStream(fileStream)
        write(output)
        output.flush()
        fileStream.fd.sync()
    }

    Files.move(temporary.toPath(), toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    if (syncDirectory) {
        directory.syncDirectory()
    }
}

internal fun <T> File.readData(read: (DataInputStream) -> T): T = DataInputStream(inputStream().buffered()).use(read)

internal fun File.ensureDirectory() {
    if (!isDirectory && !mkdirs()) {
        throw IOException("Could not create a directory")
    }
}

/** Forces the content of [this] file to disk. */
internal fun File.sync() = FileChannel.open(toPath(), StandardOpenOption.WRITE).use { it.force(true) }

// what a file system that has no way to sync a directory answers with
private val UNSUPPORTED_SYNC_ERRORS = setOf(OsConstants.EINVAL, OsConstants.ENOSYS, OsConstants.EOPNOTSUPP)

/**
 * Makes files renamed or deleted in [this] directory stay that way after a power loss, where the system allows it.
 * Throws if it does and syncing fails, so that nothing which depends on it gets deleted.
 */
internal fun File.syncDirectory() {
    try {
        // unlike java.nio, this tells apart through errno why it failed
        val descriptor = Os.open(path, OsConstants.O_RDONLY, 0)
        try {
            Os.fsync(descriptor)
        } finally {
            Os.close(descriptor)
        }
    } catch (error: ErrnoException) {
        if (error.errno !in UNSUPPORTED_SYNC_ERRORS) {
            throw IOException("Could not sync a directory", error)
        }
    }
}

/** Like [syncDirectory], for where a failure has to be handled in place. Returns false if it failed. */
internal fun File.trySyncDirectory(): Boolean {
    return try {
        syncDirectory()
        true
    } catch (ignored: IOException) {
        false
    }
}

/** Syncs the closest directory above [this] that is still there, as one that is gone has nothing left to sync. */
internal fun File.trySyncParent(): Boolean {
    val closest = generateSequence(parentFile) { it.parentFile }.firstOrNull { it.isDirectory }
    return closest?.trySyncDirectory() == true
}

/** Reads everything, copying it into [output] if given, and returns the SHA-256 of what was read. */
internal fun InputStream.copyHashing(output: OutputStream? = null): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(COPY_BUFFER_SIZE_BYTES)
    var count = read(buffer)
    while (count >= 0) {
        digest.update(buffer, 0, count)
        output?.write(buffer, 0, count)
        count = read(buffer)
    }

    return Base64.getEncoder().encodeToString(digest.digest())
}

/** The first name like the one of [this] that nothing has yet, next to it. */
internal fun File.freeName(): File {
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val base = name.substring(0, dot)
    val extension = name.substring(dot)
    return generateSequence(1) { it + 1 }
        .map { File(parentFile, "$base($it)$extension") }
        .first { !it.exists() }
}

internal fun File.sha256(): String = inputStream().use { it.copyHashing() }

/** Whether [this] is a file that can be read and has exactly the content with that [sha256]. */
internal fun File.holds(sha256: String): Boolean {
    return try {
        isFile && sha256() == sha256
    } catch (ignored: IOException) {
        false
    }
}
