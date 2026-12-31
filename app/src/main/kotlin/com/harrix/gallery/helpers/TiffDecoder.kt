package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Inflater

/**
 * Small baseline TIFF reader used for the gallery preview path. It handles little/big endian
 * files, 8/16-bit grayscale, RGB(A), palette and CMYK samples, uncompressed, LZW, Deflate and
 * PackBits strips and the common orientation tags. This keeps TIFF files visible as images on
 * Android without pulling in a desktop AWT based decoder.
 */
object TiffDecoder {
    private const val TAG_IMAGE_WIDTH = 256
    private const val TAG_IMAGE_LENGTH = 257
    private const val TAG_BITS_PER_SAMPLE = 258
    private const val TAG_COMPRESSION = 259
    private const val TAG_PHOTOMETRIC = 262
    private const val TAG_STRIP_OFFSETS = 273
    private const val TAG_ORIENTATION = 274
    private const val TAG_SAMPLES_PER_PIXEL = 277
    private const val TAG_ROWS_PER_STRIP = 278
    private const val TAG_STRIP_BYTE_COUNTS = 279
    private const val TAG_PLANAR_CONFIGURATION = 284
    private const val TAG_PREDICTOR = 317
    private const val TAG_COLOR_MAP = 320
    private const val TAG_EXTRA_SAMPLES = 338
    private const val TAG_SAMPLE_FORMAT = 339

    private const val COMPRESSION_NONE = 1
    private const val COMPRESSION_LZW = 5
    private const val COMPRESSION_DEFLATE = 8
    private const val COMPRESSION_PACKBITS = 32773

    fun decode(context: Context, model: String): Bitmap? {
        val bytes = readBytes(context, model) ?: return null
        return decodeBytes(bytes)
    }

    fun readSize(context: Context, model: String): Point? {
        val bytes = readBytes(context, model) ?: return null
        return try {
            val reader = TiffReader(bytes)
            if (!reader.isValidTiff()) return null
            val width = reader.readTagValue(TAG_IMAGE_WIDTH)?.firstOrNull() ?: return null
            val height = reader.readTagValue(TAG_IMAGE_LENGTH)?.firstOrNull() ?: return null
            if (width > 0 && height > 0) Point(width, height) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun readBytes(context: Context, model: String): ByteArray? = try {
        val clean = model.removePrefix("file://")
        when {
            clean.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(clean))?.use { it.readBytes() }
            clean.startsWith("/") -> File(clean).takeIf { it.exists() }?.readBytes()
            else -> File(clean).takeIf { it.exists() }?.readBytes()
        }
    } catch (_: Exception) {
        null
    }

    private fun decodeBytes(bytes: ByteArray): Bitmap? {
        val reader = TiffReader(bytes)
        if (!reader.isValidTiff()) return null
        val width = reader.readTagValue(TAG_IMAGE_WIDTH)?.firstOrNull() ?: return null
        val height = reader.readTagValue(TAG_IMAGE_LENGTH)?.firstOrNull() ?: return null
        if (width <= 0 || height <= 0 || width > 8192 || height > 8192) return null
        val bitsPerSample = reader.readTagValue(TAG_BITS_PER_SAMPLE) ?: intArrayOf(8)
        val compression = reader.readTagValue(TAG_COMPRESSION)?.firstOrNull() ?: COMPRESSION_NONE
        val photometric = reader.readTagValue(TAG_PHOTOMETRIC)?.firstOrNull() ?: 1
        val samplesPerPixel = (reader.readTagValue(TAG_SAMPLES_PER_PIXEL)?.firstOrNull() ?: 1).coerceAtLeast(1)
        val planar = reader.readTagValue(TAG_PLANAR_CONFIGURATION)?.firstOrNull() ?: 1
        if (planar != 1) return null
        val rowsPerStrip = (reader.readTagValue(TAG_ROWS_PER_STRIP)?.firstOrNull() ?: height).coerceAtLeast(1)
        val stripOffsets = reader.readTagValue(TAG_STRIP_OFFSETS) ?: return null
        val stripByteCounts = reader.readTagValue(TAG_STRIP_BYTE_COUNTS) ?: return null
        val predictor = reader.readTagValue(TAG_PREDICTOR)?.firstOrNull() ?: 1
        val extraSamples = reader.readTagValue(TAG_EXTRA_SAMPLES) ?: IntArray(0)
        val sampleFormats = reader.readTagValue(TAG_SAMPLE_FORMAT) ?: intArrayOf(1)
        if (sampleFormats.any { it != 1 }) return null
        val colorMap = reader.readTagValue(TAG_COLOR_MAP)

        val bits = bitsPerSample.firstOrNull()?.coerceAtLeast(1) ?: 8
        if (bitsPerSample.any { it != bits }) return null
        if (bits != 1 && bits != 2 && bits != 4 && bits != 8 && bits != 16) return null
        if (compression != COMPRESSION_NONE && compression != COMPRESSION_LZW &&
            compression != COMPRESSION_DEFLATE && compression != COMPRESSION_PACKBITS &&
            compression != 32946
        ) {
            return null
        }

        val bytesPerSample = if (bits == 16) 2 else 1
        val bitsPerPixel = bits * samplesPerPixel
        val bytesPerRow = ((width * bitsPerPixel + 7) / 8)
        val expectedBytes = bytesPerRow * height
        val raw = ByteArray(expectedBytes)
        var stripStartRow = 0
        for (index in stripOffsets.indices) {
            if (stripStartRow >= height) break
            val offset = stripOffsets[index]
            val count = stripByteCounts.getOrElse(index) { 0 }
            if (offset < 0 || count <= 0 || offset + count > bytes.size) return null
            val stripData = bytes.copyOfRange(offset, offset + count)
            val decoded = when (compression) {
                COMPRESSION_NONE -> stripData
                COMPRESSION_PACKBITS -> decodePackBits(stripData)
                COMPRESSION_LZW -> decodeLzw(stripData)
                COMPRESSION_DEFLATE, 32946 -> decodeDeflate(stripData)
                else -> return null
            } ?: return null
            val rowsInStrip = minOf(rowsPerStrip, height - stripStartRow)
            val stripRowBytes = if (bits >= 8) bytesPerRow else (bytesPerRow)
            val needed = stripRowBytes * rowsInStrip
            if (decoded.size < needed) return null
            if (predictor == 2 && bits >= 8) {
                applyHorizontalPredictor(
                    decoded,
                    rowsInStrip,
                    width,
                    samplesPerPixel,
                    bytesPerSample,
                    stripRowBytes,
                    reader.littleEndian,
                )
            }
            System.arraycopy(decoded, 0, raw, stripStartRow * bytesPerRow, needed)
            stripStartRow += rowsInStrip
        }

        val pixels = IntArray(width * height)
        val palette = buildPalette(colorMap, bits)
        val hasAlpha = extraSamples.any { it == 1 || it == 2 } ||
            (photometric == 2 && samplesPerPixel >= 4)
        val alphaAssociated = extraSamples.any { it == 1 }
        for (y in 0 until height) {
            val rowOffset = y * bytesPerRow
            for (x in 0 until width) {
                var bitOffset = x * bitsPerPixel
                val samples = IntArray(samplesPerPixel)
                if (bits < 8) {
                    for (s in 0 until samplesPerPixel) {
                        val bitPos = bitOffset + s * bits
                        val byteValue = raw[rowOffset + (bitPos ushr 3)].toInt() and 0xFF
                        val shift = 8 - bits - (bitPos and 7)
                        samples[s] = (byteValue ushr shift) and ((1 shl bits) - 1)
                    }
                } else {
                    var byteOffset = rowOffset + x * samplesPerPixel * bytesPerSample
                    for (s in 0 until samplesPerPixel) {
                        samples[s] = if (bits == 16) {
                            val high = raw[byteOffset].toInt() and 0xFF
                            val low = raw[byteOffset + 1].toInt() and 0xFF
                            val value = if (reader.littleEndian) (low shl 8) or high else (high shl 8) or low
                            value ushr 8
                        } else {
                            raw[byteOffset].toInt() and 0xFF
                        }
                        byteOffset += bytesPerSample
                    }
                }
                val color = when (photometric) {
                    0 -> {
                        val v = 255 - samples[0].coerceIn(0, 255)
                        Color.rgb(v, v, v)
                    }
                    1 -> {
                        val v = samples[0].coerceIn(0, 255)
                        Color.rgb(v, v, v)
                    }
                    2 -> {
                        var outR = samples.getOrElse(0) { 0 }.coerceIn(0, 255)
                        var outG = samples.getOrElse(1) { 0 }.coerceIn(0, 255)
                        var outB = samples.getOrElse(2) { 0 }.coerceIn(0, 255)
                        var a = 255
                        if (hasAlpha) {
                            a = samples.getOrElse(3) { 255 }.coerceIn(0, 255)
                            if (alphaAssociated && a in 1..254) {
                                outR = (outR * 255 / a).coerceIn(0, 255)
                                outG = (outG * 255 / a).coerceIn(0, 255)
                                outB = (outB * 255 / a).coerceIn(0, 255)
                            }
                        }
                        Color.argb(a, outR, outG, outB)
                    }
                    3 -> {
                        val index = samples.getOrElse(0) { 0 } and ((1 shl bits) - 1)
                        val c = palette?.getOrNull(index) ?: Color.BLACK
                        Color.rgb(Color.red(c), Color.green(c), Color.blue(c))
                    }
                    5 -> {
                        val c = samples.getOrElse(0) { 0 }.coerceIn(0, 255)
                        val m = samples.getOrElse(1) { 0 }.coerceIn(0, 255)
                        val yy = samples.getOrElse(2) { 0 }.coerceIn(0, 255)
                        val k = samples.getOrElse(3) { 0 }.coerceIn(0, 255)
                        val r = ((255 - c) * (255 - k)) / 255
                        val g = ((255 - m) * (255 - k)) / 255
                        val b = ((255 - yy) * (255 - k)) / 255
                        Color.rgb(r, g, b)
                    }
                    else -> return null
                }
                pixels[y * width + x] = color
            }
        }

        val orientation = reader.readTagValue(TAG_ORIENTATION)?.firstOrNull() ?: 1
        return bitmapFromPixels(pixels, width, height, orientation)
    }

    private fun buildPalette(colorMap: IntArray?, bits: Int): IntArray? {
        if (colorMap == null) return null
        val entries = 1 shl bits.coerceAtMost(16)
        if (colorMap.size < entries * 3) return null
        return IntArray(entries) { i ->
            val r = (colorMap[i] shr 8) and 0xFF
            val g = (colorMap[entries + i] shr 8) and 0xFF
            val b = (colorMap[2 * entries + i] shr 8) and 0xFF
            Color.rgb(r, g, b)
        }
    }

    private fun applyHorizontalPredictor(
        data: ByteArray,
        rows: Int,
        width: Int,
        samplesPerPixel: Int,
        bytesPerSample: Int,
        rowBytes: Int,
        littleEndian: Boolean,
    ) {
        for (row in 0 until rows) {
            val rowStart = row * rowBytes
            if (bytesPerSample == 1) {
                for (x in 1 until width) {
                    val base = rowStart + x * samplesPerPixel
                    val prev = base - samplesPerPixel
                    for (s in 0 until samplesPerPixel) {
                        val value = ((data[base + s].toInt() and 0xFF) + (data[prev + s].toInt() and 0xFF)) and 0xFF
                        data[base + s] = value.toByte()
                    }
                }
            } else {
                for (x in 1 until width) {
                    val base = rowStart + x * samplesPerPixel * 2
                    val prev = base - samplesPerPixel * 2
                    for (s in 0 until samplesPerPixel) {
                        val pos = base + s * 2
                        val prevPos = prev + s * 2
                        val current = if (littleEndian) {
                            (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
                        } else {
                            ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                        }
                        val previous = if (littleEndian) {
                            (data[prevPos].toInt() and 0xFF) or ((data[prevPos + 1].toInt() and 0xFF) shl 8)
                        } else {
                            ((data[prevPos].toInt() and 0xFF) shl 8) or (data[prevPos + 1].toInt() and 0xFF)
                        }
                        val value = (current + previous) and 0xFFFF
                        if (littleEndian) {
                            data[pos] = (value and 0xFF).toByte()
                            data[pos + 1] = ((value ushr 8) and 0xFF).toByte()
                        } else {
                            data[pos] = ((value ushr 8) and 0xFF).toByte()
                            data[pos + 1] = (value and 0xFF).toByte()
                        }
                    }
                }
            }
        }
    }

    private fun bitmapFromPixels(pixels: IntArray, width: Int, height: Int, orientation: Int): Bitmap? {
        if (orientation == 1 || orientation !in 2..8) {
            return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        }
        val outWidth = if (orientation >= 5) height else width
        val outHeight = if (orientation >= 5) width else height
        val out = IntArray(outWidth * outHeight)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val color = pixels[y * width + x]
                val dx: Int
                val dy: Int
                when (orientation) {
                    2 -> { dx = width - 1 - x; dy = y }
                    3 -> { dx = width - 1 - x; dy = height - 1 - y }
                    4 -> { dx = x; dy = height - 1 - y }
                    5 -> { dx = y; dy = x }
                    6 -> { dx = height - 1 - y; dy = x }
                    7 -> { dx = height - 1 - y; dy = width - 1 - x }
                    else -> { dx = y; dy = width - 1 - x }
                }
                out[dy * outWidth + dx] = color
            }
        }
        return Bitmap.createBitmap(out, outWidth, outHeight, Bitmap.Config.ARGB_8888)
    }

    private fun decodePackBits(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(data.size * 2)
        var i = 0
        while (i < data.size) {
            val n = data[i++].toInt()
            when {
                n in 0..127 -> {
                    if (i + n + 1 > data.size) return null
                    out.write(data, i, n + 1)
                    i += n + 1
                }
                n in -127..-1 -> {
                    if (i >= data.size) return null
                    val b = data[i++].toInt() and 0xFF
                    repeat(1 - n) { out.write(b) }
                }
            }
        }
        return out.toByteArray()
    }

    private fun decodeDeflate(data: ByteArray): ByteArray? {
        fun inflate(raw: Boolean): ByteArray? = try {
            val inflater = Inflater(raw)
            inflater.setInput(data)
            val out = ByteArrayOutputStream(data.size * 4)
            val buffer = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buffer)
                if (count <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    out.write(buffer, 0, count)
                }
            }
            inflater.end()
            if (out.size() > 0) out.toByteArray() else null
        } catch (_: Exception) {
            null
        }
        return inflate(false) ?: inflate(true)
    }

    private fun decodeLzw(data: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(data.size * 3)
        var bitPos = 0
        val totalBits = data.size * 8
        fun readCode(bits: Int): Int {
            if (bitPos + bits > totalBits) return -1
            var value = 0
            repeat(bits) {
                val byteIndex = bitPos ushr 3
                val bitIndex = 7 - (bitPos and 7)
                value = (value shl 1) or ((data[byteIndex].toInt() ushr bitIndex) and 1)
                bitPos++
            }
            return value
        }

        var table = arrayOfNulls<ByteArray>(4096)
        var nextCode = 258
        var codeSize = 9
        var previous: ByteArray? = null
        fun resetTable() {
            for (i in 0..255) table[i] = byteArrayOf(i.toByte())
            for (i in 256..4095) table[i] = null
            nextCode = 258
            codeSize = 9
            previous = null
        }
        resetTable()
        while (true) {
            val code = readCode(codeSize)
            if (code < 0 || code == 257) break
            if (code == 256) {
                resetTable()
                continue
            }
            val prev = previous
            val entry: ByteArray = when {
                code < nextCode && table[code] != null -> table[code]!!
                code == nextCode && prev != null -> prev + prev[0]
                else -> return null
            }
            out.write(entry)
            if (prev != null && nextCode < 4096) {
                table[nextCode] = prev + entry[0]
                nextCode++
                if (nextCode == (1 shl codeSize) - 1 && codeSize < 12) {
                    codeSize++
                }
            }
            previous = entry
        }
        return out.toByteArray()
    }

    private class TiffReader(val data: ByteArray) {
        var littleEndian: Boolean = true
            private set

        fun isValidTiff(): Boolean {
            if (data.size < 8) return false
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            if (b0 == 0x49 && b1 == 0x49) {
                littleEndian = true
            } else if (b0 == 0x4D && b1 == 0x4D) {
                littleEndian = false
            } else {
                return false
            }
            return u16(2) == 42
        }

        fun readTagValue(tag: Int): IntArray? {
            val ifdOffset = u32(4)
            if (ifdOffset <= 0 || ifdOffset + 2 > data.size) return null
            val entryCount = u16(ifdOffset)
            var pos = ifdOffset + 2
            for (i in 0 until entryCount) {
                if (pos + 12 > data.size) return null
                val entryTag = u16(pos)
                if (entryTag == tag) {
                    val type = u16(pos + 2)
                    val count = u32(pos + 4)
                    if (count <= 0 || count > 1_000_000) return null
                    val unitSize = when (type) {
                        1, 2 -> 1
                        3 -> 2
                        4 -> 4
                        else -> return null
                    }
                    val totalBytes = count * unitSize
                    val valueOffset = if (totalBytes <= 4) pos + 8 else u32(pos + 8)
                    if (valueOffset < 0 || valueOffset + totalBytes > data.size) return null
                    val values = IntArray(count)
                    for (j in 0 until count) {
                        values[j] = when (type) {
                            1, 2 -> data[valueOffset + j].toInt() and 0xFF
                            3 -> u16(valueOffset + j * 2)
                            else -> u32(valueOffset + j * 4).toInt()
                        }
                    }
                    return values
                }
                pos += 12
            }
            return null
        }

        fun u16(offset: Int): Int {
            if (offset < 0 || offset + 2 > data.size) return 0
            return if (littleEndian) {
                (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)
            } else {
                ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
            }
        }

        fun u32(offset: Int): Int {
            if (offset < 0 || offset + 4 > data.size) return -1
            return if (littleEndian) {
                (data[offset].toInt() and 0xFF) or
                    ((data[offset + 1].toInt() and 0xFF) shl 8) or
                    ((data[offset + 2].toInt() and 0xFF) shl 16) or
                    ((data[offset + 3].toInt() and 0xFF) shl 24)
            } else {
                ((data[offset].toInt() and 0xFF) shl 24) or
                    ((data[offset + 1].toInt() and 0xFF) shl 16) or
                    ((data[offset + 2].toInt() and 0xFF) shl 8) or
                    (data[offset + 3].toInt() and 0xFF)
            }
        }
    }
}
