package org.fossify.gallery.vault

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
internal fun File.writeAtomically(write: (DataOutputStream) -> Unit) {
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
}

internal fun <T> File.readData(read: (DataInputStream) -> T): T = DataInputStream(inputStream().buffered()).use(read)

internal fun File.ensureDirectory() {
    if (!isDirectory && !mkdirs()) {
        throw IOException("Could not create a directory")
    }
}

/** Forces the content of [this] file to disk. */
internal fun File.sync() = FileChannel.open(toPath(), StandardOpenOption.WRITE).use { it.force(true) }

/** Makes files renamed or deleted in [this] directory stay that way after a power loss, where the system allows it. */
internal fun File.syncDirectory() {
    try {
        FileChannel.open(toPath(), StandardOpenOption.READ).use { it.force(true) }
    } catch (ignored: IOException) {
        // not every file system lets a directory be synced
    }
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

internal fun File.sha256(): String = inputStream().use { it.copyHashing() }
