package org.fossify.gallery.vault

import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val MARKER = 0xFF
private const val SOI = 0xD8
private const val APP0 = 0xE0
private const val APP1 = 0xE1
private const val APP15 = 0xEF
private const val EXIF_HEADER = "Exif\u0000\u0000"
private const val TIFF_HEADER_SIZE = 8
private const val IFD_ENTRY_SIZE = 12
private const val TAG_ORIENTATION = 0x0112
private const val TAG_THUMBNAIL_OFFSET = 0x0201
private const val TAG_THUMBNAIL_LENGTH = 0x0202

/**
 * Carries the EXIF of a JPEG over to its edited version without temporary files, which is what ExifInterface would
 * use and which would leave a plain copy on disk. Orientation is reset and the old thumbnail is wiped, as the pixels
 * of the edited image are already upright and may have been cropped.
 */
internal object VaultExif {
    fun copy(original: InputStream, editedJpeg: ByteArray): ByteArray {
        val segment = try {
            readSegment(DataInputStream(original.buffered()))?.also(::sanitize)
        } catch (ignored: IOException) {
            null
        } catch (ignored: IndexOutOfBoundsException) {
            null
        } catch (ignored: IllegalArgumentException) {
            null
        } ?: return editedJpeg

        val length = segment.size + 2
        val header = byteArrayOf(MARKER.toByte(), APP1.toByte(), (length shr 8).toByte(), length.toByte())
        return editedJpeg.copyOfRange(0, 2) + header + segment + editedJpeg.copyOfRange(2, editedJpeg.size)
    }

    private fun readSegment(input: DataInputStream): ByteArray? {
        if (input.readUnsignedByte() != MARKER || input.readUnsignedByte() != SOI) {
            return null
        }

        // EXIF can only be among the application segments at the start of the file
        while (input.readUnsignedByte() == MARKER) {
            val marker = input.readUnsignedByte()
            if (marker !in APP0..APP15) {
                break
            }

            val data = ByteArray(input.readUnsignedShort() - 2)
            input.readFully(data)
            if (marker == APP1 && String(data.copyOf(EXIF_HEADER.length), Charsets.ISO_8859_1) == EXIF_HEADER) {
                return data
            }
        }

        return null
    }

    private fun sanitize(segment: ByteArray) {
        val start = EXIF_HEADER.length
        val tiff = ByteBuffer.wrap(segment, start, segment.size - start).slice()
        tiff.order(if (tiff.get(0) == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        val firstIfd = tiff.getInt(TIFF_HEADER_SIZE - 4)
        entries(tiff, firstIfd)
            .filter { tiff.getShort(it).toInt() == TAG_ORIENTATION }
            .forEach { tiff.putShort(it + 8, 1.toShort()) }

        val nextPointer = firstIfd + 2 + entryCount(tiff, firstIfd) * IFD_ENTRY_SIZE
        val thumbnailIfd = tiff.getInt(nextPointer)
        if (thumbnailIfd == 0) {
            return
        }

        val values = entries(tiff, thumbnailIfd).associate {
            (tiff.getShort(it).toInt() and 0xFFFF) to tiff.getInt(it + 8)
        }
        val offset = values[TAG_THUMBNAIL_OFFSET]
        val length = values[TAG_THUMBNAIL_LENGTH]
        if (offset != null && length != null) {
            for (position in offset until offset + length) {
                tiff.put(position, 0)
            }
        }
        tiff.putInt(nextPointer, 0)
    }

    private fun entryCount(tiff: ByteBuffer, ifd: Int) = tiff.getShort(ifd).toInt() and 0xFFFF

    private fun entries(tiff: ByteBuffer, ifd: Int) =
        List(entryCount(tiff, ifd)) { ifd + 2 + it * IFD_ENTRY_SIZE }
}
