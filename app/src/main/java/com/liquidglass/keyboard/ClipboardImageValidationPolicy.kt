package com.liquidglass.keyboard

import java.util.zip.CRC32

/** Bounded random-access view over image bytes; tests use an in-memory one. */
interface ClipboardImageByteSource {
    val size: Long
    fun read(offset: Long, length: Int): ByteArray?
}

/**
 * Pure validation rules for clipboard images.
 *
 * Two layers:
 *  - [validateStructure] walks the real container structure (PNG chunks with
 *    CRC32, JPEG segments plus end-of-image marker, GIF trailer, WEBP RIFF
 *    size, BMP header size, ISO-BMFF box sizes) without trusting only the
 *    file signature or dimensions.
 *  - [isWithinDecodeLimits], [decodeSampleSize] and
 *    [withTemporaryDecodedResource] bound and guard the production
 *    BitmapFactory decode. The Android Bitmap decode itself cannot run in JVM
 *    unit tests and is verified on a device or emulator.
 */
object ClipboardImageValidationPolicy {
    const val MAX_DIMENSION_PX: Int = 12000
    const val MAX_PIXEL_COUNT: Long = 50_000_000L
    const val PREVIEW_MAX_EDGE_PX: Int = 256

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val JPEG_SOF_MARKERS = setOf(
        0xC0, 0xC1, 0xC2, 0xC3, 0xC5, 0xC6, 0xC7, 0xC9, 0xCA, 0xCB, 0xCD, 0xCE, 0xCF
    )

    fun isWithinDecodeLimits(width: Int, height: Int): Boolean =
        width > 0 && height > 0 &&
            width <= MAX_DIMENSION_PX && height <= MAX_DIMENSION_PX &&
            width.toLong() * height.toLong() <= MAX_PIXEL_COUNT

    /** Power-of-two sample size so the decoded preview stays bounded. */
    fun decodeSampleSize(
        width: Int,
        height: Int,
        maxEdge: Int = PREVIEW_MAX_EDGE_PX
    ): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / sample > maxEdge) sample *= 2
        return sample
    }

    /** Runs [block] and always releases [resource], even when it throws. */
    inline fun <T, R> withTemporaryDecodedResource(
        resource: T?,
        release: (T) -> Unit,
        block: (T?) -> R
    ): R {
        try {
            return block(resource)
        } finally {
            if (resource != null) runCatching { release(resource) }
        }
    }

    fun validateStructure(mime: String?, source: ClipboardImageByteSource): Boolean {
        if (source.size <= 0L) return false
        return when (mime?.trim()?.lowercase()) {
            "image/png" -> validatePng(source)
            "image/jpeg", "image/jpg" -> validateJpeg(source)
            "image/gif" -> validateGif(source)
            "image/webp" -> validateWebp(source)
            "image/bmp" -> validateBmp(source)
            "image/heic", "image/heif" -> validateIsoBmff(source)
            else -> false
        }
    }

    private fun readExact(source: ClipboardImageByteSource, offset: Long, length: Int): ByteArray? {
        if (offset < 0L || length < 0) return null
        if (offset > source.size || length.toLong() > source.size - offset) return null
        val bytes = source.read(offset, length) ?: return null
        return if (bytes.size == length) bytes else null
    }

    private fun readIntBe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun readLongBe(bytes: ByteArray, offset: Int): Long =
        (readIntBe(bytes, offset).toLong() shl 32) or
            (readIntBe(bytes, offset + 4).toLong() and 0xFFFFFFFFL)

    private fun readIntLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun readShortLe(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUInt32Be(bytes: ByteArray, offset: Int): Long =
        readIntBe(bytes, offset).toLong() and 0xFFFFFFFFL

    private fun verifyPngChunkCrc(
        source: ClipboardImageByteSource,
        chunkOffset: Long,
        typeAndDataLength: Long,
        typeBytes: ByteArray
    ): Boolean {
        val crc = CRC32()
        crc.update(typeBytes)
        var remaining = typeAndDataLength - 8L
        if (remaining < 0L) return false
        var position = chunkOffset + 8L
        val bufferSize = 8192
        while (remaining > 0L) {
            val toRead = minOf(remaining, bufferSize.toLong()).toInt()
            val data = readExact(source, position, toRead) ?: return false
            crc.update(data)
            position += toRead
            remaining -= toRead
        }
        val expectedBytes = readExact(source, position, 4) ?: return false
        val expected = readUInt32Be(expectedBytes, 0)
        return crc.value == expected
    }

    private fun validatePng(source: ClipboardImageByteSource): Boolean {
        if (source.size < 8L + 12L + 13L + 12L) return false
        val signature = readExact(source, 0L, 8) ?: return false
        if (!signature.contentEquals(PNG_SIGNATURE)) return false
        var offset = 8L
        var sawIhdr = false
        var sawIdat = false
        var sawIend = false
        while (offset + 12L <= source.size) {
            val head = readExact(source, offset, 8) ?: return false
            val length = readIntBe(head, 0)
            if (length < 0) return false
            val typeBytes = head.copyOfRange(4, 8)
            val type = String(typeBytes, Charsets.US_ASCII)
            if (!type.all { it in 'A'..'Z' || it in 'a'..'z' }) return false
            val chunkEnd = offset + 8L + length.toLong() + 4L
            if (chunkEnd > source.size) return false
            if (type == "IHDR") {
                if (sawIhdr || length != 13) return false
                val data = readExact(source, offset + 8L, 13) ?: return false
                val width = readIntBe(data, 0)
                val height = readIntBe(data, 4)
                if (!isWithinDecodeLimits(width, height)) return false
                sawIhdr = true
            } else if (type == "IDAT") {
                if (!sawIhdr) return false
                sawIdat = true
            } else if (type == "IEND") {
                if (length != 0 || !sawIhdr || !sawIdat) return false
                if (!verifyPngChunkCrc(source, offset, 8L, typeBytes)) return false
                offset = chunkEnd
                sawIend = true
                break
            }
            if (!verifyPngChunkCrc(source, offset, 8L + length.toLong(), typeBytes)) return false
            offset = chunkEnd
        }
        return sawIhdr && sawIdat && sawIend && offset == source.size
    }

    private fun validateJpeg(source: ClipboardImageByteSource): Boolean {
        if (source.size < 4L) return false
        val soi = readExact(source, 0L, 2) ?: return false
        if (soi[0] != 0xFF.toByte() || soi[1] != 0xD8.toByte()) return false
        // A complete JPEG must end with the EOI marker; truncated files stop early.
        val eoi = readExact(source, source.size - 2L, 2) ?: return false
        if (eoi[0] != 0xFF.toByte() || eoi[1] != 0xD9.toByte()) return false
        var offset = 2L
        while (offset < source.size - 2L) {
            val ff = readExact(source, offset, 1) ?: return false
            if (ff[0] != 0xFF.toByte()) return false
            var markerPos = offset + 1L
            var marker = -1
            while (markerPos < source.size) {
                val b = readExact(source, markerPos, 1) ?: return false
                markerPos++
                val value = b[0].toInt() and 0xFF
                if (value == 0xFF) continue
                marker = value
                break
            }
            if (marker < 0) return false
            if (marker == 0x00 || marker == 0xD8) return false
            if (marker == 0xD9) return false // unreachable: EOI only allowed at end
            if (marker in 0xD0..0xD7 || marker == 0x01) {
                offset = markerPos
                continue
            }
            val lengthBytes = readExact(source, markerPos, 2) ?: return false
            val segmentLength = ((lengthBytes[0].toInt() and 0xFF) shl 8) or
                (lengthBytes[1].toInt() and 0xFF)
            if (segmentLength < 2) return false
            val segmentEnd = markerPos + segmentLength.toLong()
            if (segmentEnd > source.size) return false
            if (marker in JPEG_SOF_MARKERS) {
                val payloadLength = segmentLength - 2
                if (payloadLength < 6) return false
                val sof = readExact(source, markerPos + 2L, 6) ?: return false
                val height = ((sof[1].toInt() and 0xFF) shl 8) or (sof[2].toInt() and 0xFF)
                val width = ((sof[3].toInt() and 0xFF) shl 8) or (sof[4].toInt() and 0xFF)
                if (!isWithinDecodeLimits(width, height)) return false
            }
            if (marker == 0xDA) {
                // Start of scan: entropy data follows. The EOI check at the end
                // plus the production BitmapFactory decode validate the scan.
                if (segmentEnd >= source.size - 2L) return false
                return true
            }
            offset = segmentEnd
        }
        return false
    }

    private fun validateGif(source: ClipboardImageByteSource): Boolean {
        if (source.size < 14L) return false
        val header = readExact(source, 0L, 6) ?: return false
        val magic = String(header, Charsets.US_ASCII)
        if (magic != "GIF87a" && magic != "GIF89a") return false
        val screen = readExact(source, 6L, 4) ?: return false
        val width = readShortLe(screen, 0)
        val height = readShortLe(screen, 2)
        if (!isWithinDecodeLimits(width, height)) return false
        val trailer = readExact(source, source.size - 1L, 1) ?: return false
        return trailer[0] == 0x3B.toByte()
    }

    private fun validateWebp(source: ClipboardImageByteSource): Boolean {
        if (source.size < 20L) return false
        val header = readExact(source, 0L, 20) ?: return false
        if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF") return false
        if (String(header, 8, 4, Charsets.US_ASCII) != "WEBP") return false
        val riffSize = readIntLe(header, 4).toLong() and 0xFFFFFFFFL
        if (riffSize < 12L || riffSize + 8L != source.size) return false
        val fourcc = String(header, 12, 4, Charsets.US_ASCII)
        if (fourcc != "VP8 " && fourcc != "VP8L" && fourcc != "VP8X") return false
        val chunkSize = readIntLe(header, 16).toLong() and 0xFFFFFFFFL
        return chunkSize > 0L && 20L + chunkSize <= source.size
    }

    private fun validateBmp(source: ClipboardImageByteSource): Boolean {
        if (source.size < 26L) return false
        val header = readExact(source, 0L, 26) ?: return false
        if (header[0] != 'B'.code.toByte() || header[1] != 'M'.code.toByte()) return false
        val fileSize = readIntLe(header, 2).toLong() and 0xFFFFFFFFL
        if (fileSize != source.size) return false
        val pixelOffset = readIntLe(header, 10).toLong() and 0xFFFFFFFFL
        val dibSize = readIntLe(header, 14)
        if (dibSize != 12 && dibSize < 40) return false
        val headerEnd = 14L + dibSize.toLong()
        if (pixelOffset < headerEnd || pixelOffset > source.size) return false
        return if (dibSize == 12) {
            val width = readShortLe(header, 18)
            val height = readShortLe(header, 20)
            isWithinDecodeLimits(width, height)
        } else {
            val width = readIntLe(header, 18)
            val rawHeight = readIntLe(header, 22)
            if (rawHeight == Int.MIN_VALUE) return false
            isWithinDecodeLimits(width, kotlin.math.abs(rawHeight))
        }
    }

    private fun validateIsoBmff(source: ClipboardImageByteSource): Boolean {
        var offset = 0L
        var firstType: String? = null
        while (offset < source.size) {
            if (offset + 8L > source.size) return false
            val head = readExact(source, offset, 8) ?: return false
            val size32 = readUInt32Be(head, 0)
            val type = String(head, 4, 4, Charsets.US_ASCII)
            if (firstType == null) firstType = type
            if (!type.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == ' ' }) return false
            var boxSize = size32
            var headerLength = 8L
            if (size32 == 1L) {
                val extended = readExact(source, offset + 8L, 8) ?: return false
                boxSize = readLongBe(extended, 0)
                headerLength = 16L
            } else if (size32 == 0L) {
                boxSize = source.size - offset
            }
            if (boxSize < headerLength) return false
            val boxEnd = offset + boxSize
            if (boxEnd < offset || boxEnd > source.size) return false
            offset = boxEnd
        }
        return firstType == "ftyp" && offset == source.size
    }
}
