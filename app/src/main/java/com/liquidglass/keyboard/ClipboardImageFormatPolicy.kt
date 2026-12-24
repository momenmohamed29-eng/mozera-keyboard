package com.liquidglass.keyboard

/**
 * Detects the actual image format from the leading bytes of the file.
 *
 * Filename extensions and content-resolver metadata are never trusted: a PNG
 * saved as "photo.jpg" is still detected as image/png, and a file that carries
 * no recognizable image signature is rejected instead of guessed.
 *
 * The detector returns the real format even when that format is not supported
 * (for example image/tiff), so callers can reject it explicitly with
 * [ClipboardImagePolicy.isSupportedImageMime] instead of treating it as a
 * wildcard type. It never returns a wildcard type.
 */
object ClipboardImageFormatPolicy {
    /** Number of leading bytes required to identify a supported format. */
    const val HEADER_BYTES: Int = 32

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val JPEG_SIGNATURE = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    private val TIFF_LE_SIGNATURE = byteArrayOf(0x49, 0x49, 0x2A, 0x00)
    private val TIFF_BE_SIGNATURE = byteArrayOf(0x4D, 0x4D, 0x00, 0x2A)

    private val HEIC_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs")
    private val HEIF_BRANDS = setOf("mif1", "msf1")

    /** Returns the concrete MIME type of the content, or null when unknown. */
    fun detect(header: ByteArray?): String? {
        if (header == null) return null
        if (startsWith(header, 0, PNG_SIGNATURE)) return "image/png"
        if (startsWith(header, 0, JPEG_SIGNATURE)) return "image/jpeg"
        if (startsWithAscii(header, 0, "GIF87a") || startsWithAscii(header, 0, "GIF89a")) return "image/gif"
        if (header.size >= 12 && startsWithAscii(header, 0, "RIFF") && startsWithAscii(header, 8, "WEBP")) {
            return "image/webp"
        }
        if (header.size >= 14 && startsWithAscii(header, 0, "BM")) return "image/bmp"
        if (header.size >= 12 && startsWithAscii(header, 4, "ftyp")) {
            val brand = String(header, 8, 4, Charsets.US_ASCII)
            if (brand in HEIC_BRANDS) return "image/heic"
            if (brand in HEIF_BRANDS) return "image/heif"
        }
        if (startsWith(header, 0, TIFF_LE_SIGNATURE) || startsWith(header, 0, TIFF_BE_SIGNATURE)) {
            return "image/tiff"
        }
        return null
    }

    private fun startsWith(bytes: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset < 0 || bytes.size < offset + prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun startsWithAscii(bytes: ByteArray, offset: Int, prefix: String): Boolean {
        if (offset < 0 || bytes.size < offset + prefix.length) return false
        for (i in prefix.indices) {
            if (bytes[offset + i].toInt().toChar() != prefix[i]) return false
        }
        return true
    }
}
