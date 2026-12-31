package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Point
import android.net.Uri
import com.bumptech.glide.Priority
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.signature.ObjectKey
import org.fossify.commons.extensions.getFilenameExtension
import org.fossify.commons.extensions.isImageFast
import org.fossify.commons.extensions.isMediaFile
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * Image formats that are common in the wild (especially icon files and JPEG variants)
 * but missing from the commons extension list.
 */
val EXTRA_IMAGE_EXTENSIONS = listOf(
    ".ico", ".cur", ".jfif", ".jpe", ".jif", ".wbmp", ".tif", ".tiff"
)

private val EXTRA_IMAGE_FORMAT_NAMES = EXTRA_IMAGE_EXTENSIONS.map { it.removePrefix(".") }.toSet()

fun String.isExtraImageFormat(): Boolean =
    getFilenameExtension().lowercase(Locale.getDefault()) in EXTRA_IMAGE_FORMAT_NAMES

fun String.isHarrixImage(): Boolean = isImageFast() || isExtraImageFormat()

fun String.isHarrixMediaFile(): Boolean = isMediaFile() || isExtraImageFormat()

fun String.isIcoImage(): Boolean = when (getFilenameExtension().lowercase(Locale.getDefault())) {
    "ico", "cur" -> true
    else -> false
}

fun String.isTiffImage(): Boolean = when (getFilenameExtension().lowercase(Locale.getDefault())) {
    "tif", "tiff" -> true
    else -> false
}

fun String.isSupportedExtraImage(): Boolean = isIcoImage() || isTiffImage()

/**
 * Minimal ICO/CUR decoder. Icon payloads are either an embedded PNG or a BMP DIB
 * with an AND transparency mask. Decoding the largest/finest entry covers Windows
 * icons and most favicons without adding a heavyweight image library.
 */
object IcoDecoder {
    fun decode(context: Context, model: String): Bitmap? {
        val bytes = readBytes(context, model) ?: return null
        return decodeBytes(bytes)
    }

    fun readSize(context: Context, model: String): Point? {
        val bytes = readBytes(context, model) ?: return null
        if (bytes.size < 6) return null
        val count = leShort(bytes, 4)
        if (count <= 0 || bytes.size < 6 + count * 16) return null
        val entry = bestEntry(bytes, count) ?: return null
        val width = leByte(bytes, entry.offset).let { if (it == 0) 256 else it }
        val height = leByte(bytes, entry.offset + 1).let { if (it == 0) 256 else it }
        return Point(width, height)
    }

    private data class Entry(
        val offset: Int,
        val width: Int,
        val height: Int,
        val bitCount: Int,
        val size: Int,
        val imageOffset: Int,
    )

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

    private fun bestEntry(bytes: ByteArray, count: Int): Entry? {
        var best: Entry? = null
        var bestScore = -1L
        for (i in 0 until count) {
            val off = 6 + i * 16
            val width = leByte(bytes, off).let { if (it == 0) 256 else it }
            val height = leByte(bytes, off + 1).let { if (it == 0) 256 else it }
            val bitCount = leShort(bytes, off + 6)
            val size = leInt(bytes, off + 8)
            val imageOffset = leInt(bytes, off + 12)
            if (size <= 0 || imageOffset < 0 || imageOffset + size > bytes.size) continue
            val area = width.toLong() * height.toLong()
            val score = area * 1024L + bitCount
            if (score > bestScore) {
                bestScore = score
                best = Entry(off, width, height, bitCount, size, imageOffset)
            }
        }
        return best
    }

    private fun decodeBytes(bytes: ByteArray): Bitmap? {
        if (bytes.size < 6) return null
        val reserved = leShort(bytes, 0)
        val type = leShort(bytes, 2)
        val count = leShort(bytes, 4)
        if (reserved != 0 || (type != 1 && type != 2) || count <= 0 || bytes.size < 6 + count * 16) return null
        val entry = bestEntry(bytes, count) ?: return null
        val payload = bytes.copyOfRange(entry.imageOffset, entry.imageOffset + entry.size)
        if (isPng(payload)) {
            return try {
                BitmapFactory.decodeByteArray(payload, 0, payload.size)
            } catch (_: Exception) {
                null
            }
        }
        return decodeDib(payload)
    }

    private fun isPng(data: ByteArray): Boolean =
        data.size >= 8 && data[0] == 0x89.toByte() && data[1] == 0x50.toByte() &&
            data[2] == 0x4E.toByte() && data[3] == 0x47.toByte()

    private fun decodeDib(data: ByteArray): Bitmap? {
        if (data.size < 40) return null
        val headerSize = leInt(data, 0)
        if (headerSize < 40 || headerSize > data.size) return null
        val width = leInt(data, 4)
        val rawHeight = leInt(data, 8)
        val height = abs(rawHeight) / 2
        val bpp = leShort(data, 14)
        val compression = leInt(data, 16)
        val clrUsed = leInt(data, 32)
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) return null
        if (compression != 0) return null
        if (bpp != 1 && bpp != 4 && bpp != 8 && bpp != 24 && bpp != 32) return null

        val paletteCount = when {
            clrUsed in 1..256 -> clrUsed
            bpp <= 8 -> 1 shl bpp
            else -> 0
        }
        val paletteOffset = headerSize
        val palette = IntArray(paletteCount)
        var cursor = paletteOffset
        for (i in 0 until paletteCount) {
            if (cursor + 4 > data.size) return null
            val b = data[cursor].toInt() and 0xFF
            val g = data[cursor + 1].toInt() and 0xFF
            val r = data[cursor + 2].toInt() and 0xFF
            palette[i] = Color.rgb(r, g, b)
            cursor += 4
        }
        val pixelOffset = cursor
        val rowStride = ((width * bpp + 31) / 32) * 4
        val maskStride = ((width + 31) / 32) * 4
        val maskOffset = pixelOffset + rowStride * height
        if (pixelOffset + rowStride * height > data.size) return null
        val hasMask = maskOffset + maskStride * height <= data.size

        val pixels = IntArray(width * height)
        var anyAlpha = false
        val topDown = rawHeight < 0
        for (row in 0 until height) {
            val srcRow = if (topDown) row else height - 1 - row
            val rowStart = pixelOffset + srcRow * rowStride
            val maskRowStart = maskOffset + srcRow * maskStride
            for (x in 0 until width) {
                val color: Int
                var alpha = 255
                when (bpp) {
                    32 -> {
                        val p = rowStart + x * 4
                        if (p + 3 >= data.size) return null
                        val b = data[p].toInt() and 0xFF
                        val g = data[p + 1].toInt() and 0xFF
                        val r = data[p + 2].toInt() and 0xFF
                        val a = data[p + 3].toInt() and 0xFF
                        color = Color.argb(a, r, g, b)
                        alpha = a
                    }
                    24 -> {
                        val p = rowStart + x * 3
                        if (p + 2 >= data.size) return null
                        val b = data[p].toInt() and 0xFF
                        val g = data[p + 1].toInt() and 0xFF
                        val r = data[p + 2].toInt() and 0xFF
                        color = Color.rgb(r, g, b)
                    }
                    8 -> {
                        val idx = data[rowStart + x].toInt() and 0xFF
                        color = palette.getOrElse(idx) { Color.BLACK }
                    }
                    4 -> {
                        val byte = data[rowStart + x / 2].toInt() and 0xFF
                        val idx = if (x % 2 == 0) (byte ushr 4) and 0x0F else byte and 0x0F
                        color = palette.getOrElse(idx) { Color.BLACK }
                    }
                    else -> {
                        val byte = data[rowStart + x / 8].toInt() and 0xFF
                        val idx = (byte ushr (7 - (x % 8))) and 1
                        color = palette.getOrElse(idx) { Color.BLACK }
                    }
                }
                if (bpp != 32) {
                    if (hasMask) {
                        val maskByte = data[maskRowStart + x / 8].toInt() and 0xFF
                        val masked = (maskByte ushr (7 - (x % 8))) and 1
                        if (masked == 1) alpha = 0
                    }
                    val rgb = if (alpha == 0) 0 else (color or (0xFF shl 24))
                    pixels[row * width + x] = rgb
                } else {
                    if (alpha != 0) anyAlpha = true
                    pixels[row * width + x] = color
                }
            }
        }
        if (bpp == 32 && !anyAlpha) {
            for (i in pixels.indices) {
                pixels[i] = pixels[i] or (0xFF shl 24)
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun leByte(data: ByteArray, offset: Int): Int = data[offset].toInt() and 0xFF

    private fun leShort(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun leInt(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
}

class IcoBitmapDataFetcher(
    private val context: Context,
    private val path: String,
    private val targetWidth: Int = 0,
    private val targetHeight: Int = 0,
) : DataFetcher<Bitmap> {
    override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in Bitmap>) {
        try {
            val decoded = if (path.isTiffImage()) {
                TiffDecoder.decode(context, path)
            } else {
                IcoDecoder.decode(context, path)
            }
            val bitmap = if (decoded != null && targetWidth > 0 && targetHeight > 0 &&
                (decoded.width > targetWidth || decoded.height > targetHeight)
            ) {
                val scale = minOf(
                    targetWidth.toFloat() / decoded.width,
                    targetHeight.toFloat() / decoded.height,
                ).coerceAtMost(1f)
                val scaled = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
                if (scaled !== decoded) decoded.recycle()
                scaled
            } else {
                decoded
            }
            if (bitmap != null) {
                callback.onDataReady(bitmap)
            } else {
                callback.onLoadFailed(IllegalArgumentException("Unsupported image file"))
            }
        } catch (e: Exception) {
            callback.onLoadFailed(e)
        }
    }

    override fun cleanup() {}

    override fun cancel() {}

    override fun getDataSource(): DataSource = DataSource.LOCAL

    override fun getDataClass(): Class<Bitmap> = Bitmap::class.java
}

class IcoModelLoader(
    private val context: Context,
) : ModelLoader<String, Bitmap> {
    override fun buildLoadData(
        model: String,
        width: Int,
        height: Int,
        options: Options,
    ): ModelLoader.LoadData<Bitmap>? {
        if (!model.isSupportedExtraImage()) return null
        return ModelLoader.LoadData(
            ObjectKey(model),
            IcoBitmapDataFetcher(context, model, width, height),
        )
    }

    override fun handles(model: String): Boolean = model.isSupportedExtraImage()
}

class IcoModelLoaderFactory(
    private val context: Context,
) : ModelLoaderFactory<String, Bitmap> {
    override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<String, Bitmap> =
        IcoModelLoader(context)

    override fun teardown() {}
}
