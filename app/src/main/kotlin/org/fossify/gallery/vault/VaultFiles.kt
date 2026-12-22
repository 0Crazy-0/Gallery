package org.fossify.gallery.vault

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Replaces [this] file in one step, so a crash leaves either the previous or the new content, never a mix. */
internal fun File.writeAtomically(write: (DataOutputStream) -> Unit) {
    val directory = parentFile ?: throw IOException("Missing parent directory")
    if (!directory.isDirectory && !directory.mkdirs()) {
        throw IOException("Could not create the vault directory")
    }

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
