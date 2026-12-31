package com.harrix.gallery.extensions

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.bumptech.glide.Glide
import com.bumptech.glide.integration.webp.WebpBitmapFactory
import com.bumptech.glide.integration.webp.decoder.WebpDownsampler
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.request.RequestOptions
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getFileOutputStreamSync
import org.fossify.commons.extensions.getFilenameExtension
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getImageResolution
import org.fossify.commons.extensions.getMimeType
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.isAccessibleWithSAFSdk30
import org.fossify.commons.extensions.isJpg
import org.fossify.commons.extensions.isRestrictedSAFOnlyRoot
import org.fossify.commons.extensions.needsStupidWritePermissions
import com.harrix.gallery.R
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

private const val MAX_PREVIEW_RESOLUTIONS = 6

data class ImageProcessingItem(
    val path: String,
    val resolution: Point,
    val fileSize: Long,
)

fun Context.getImageProcessingItems(paths: List<String>): ArrayList<ImageProcessingItem> {
    val items = ArrayList<ImageProcessingItem>(paths.size)
    for (path in paths) {
        val resolution = getImageProcessingResolution(path) ?: continue
        items.add(ImageProcessingItem(path, resolution, File(path).length()))
    }
    return items
}

/**
 * Returns the resolution as it is displayed, so images with a 90/270 degree EXIF rotation
 * report their width and height swapped.
 */
fun Context.getImageProcessingResolution(path: String): Point? {
    val resolution = path.getImageResolution(this) ?: return null
    val orientation = try {
        ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    return if (orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
        orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
        orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
        orientation == ExifInterface.ORIENTATION_TRANSVERSE
    ) {
        Point(resolution.y, resolution.x)
    } else {
        resolution
    }
}

fun String.isCompressibleImage(): Boolean {
    return when (getFilenameExtension().lowercase(Locale.getDefault())) {
        "jpg", "jpeg", "jpe", "jfif", "png", "webp" -> true
        else -> false
    }
}

fun Point.scaledByPercent(percent: Int): Point {
    val factor = percent.coerceIn(1, 100) / 100f
    return Point(
        (x * factor).roundToInt().coerceAtLeast(1),
        (y * factor).roundToInt().coerceAtLeast(1),
    )
}

fun BaseSimpleActivity.buildResolutionPreview(images: List<ImageProcessingItem>, percent: Int): String {
    val groupedResolutions = LinkedHashMap<Point, Int>()
    images.forEach {
        groupedResolutions[it.resolution] = (groupedResolutions[it.resolution] ?: 0) + 1
    }

    val builder = StringBuilder()
    groupedResolutions.entries.take(MAX_PREVIEW_RESOLUTIONS).forEachIndexed { index, entry ->
        if (index > 0) {
            builder.append('\n')
        }

        val original = entry.key
        val count = entry.value
        if (percent == 100) {
            builder.append(
                if (count > 1) {
                    getString(R.string.resolution_unchanged_with_count, original.x, original.y, count)
                } else {
                    getString(R.string.resolution_unchanged, original.x, original.y)
                },
            )
        } else {
            val scaled = original.scaledByPercent(percent)
            builder.append(
                if (count > 1) {
                    getString(
                        R.string.resolution_change_with_count,
                        original.x,
                        original.y,
                        scaled.x,
                        scaled.y,
                        count,
                    )
                } else {
                    getString(
                        R.string.resolution_change,
                        original.x,
                        original.y,
                        scaled.x,
                        scaled.y,
                    )
                },
            )
        }
    }

    val remaining = groupedResolutions.size - MAX_PREVIEW_RESOLUTIONS
    if (remaining > 0) {
        if (builder.isNotEmpty()) {
            builder.append('\n')
        }
        builder.append(getString(R.string.and_more_resolutions, remaining))
    }

    return builder.toString()
}

fun BaseSimpleActivity.ensureWriteAccessForPaths(paths: List<String>, callback: (Boolean) -> Unit) {
    val uniquePaths = paths.distinct()

    fun ensureAccessAt(index: Int) {
        if (index >= uniquePaths.size) {
            callback(true)
            return
        }

        val path = uniquePaths[index]
        val onResult: (Boolean) -> Unit = { granted ->
            if (granted) {
                ensureAccessAt(index + 1)
            } else {
                callback(false)
            }
        }

        when {
            isRestrictedSAFOnlyRoot(path) -> handleAndroidSAFDialog(path) { onResult(it) }
            needsStupidWritePermissions(path) -> handleSAFDialog(path) { onResult(it) }
            isAccessibleWithSAFSdk30(path) -> handleSAFDialogSdk30(path) { onResult(it) }
            else -> onResult(true)
        }
    }

    ensureAccessAt(0)
}

fun BaseSimpleActivity.getConvertedFilePath(sourcePath: String, targetExtension: String): String {
    val parentPath = sourcePath.getParentPath()
    val filename = sourcePath.getFilenameFromPath()
    val dotIndex = filename.lastIndexOf('.')
    val baseName = if (dotIndex > 0) filename.substring(0, dotIndex) else filename
    val extension = targetExtension.lowercase(Locale.getDefault())
    val standardPath = "$parentPath/$baseName.$extension"

    if (!standardPath.equals(sourcePath, true) && !getDoesFilePathExist(standardPath)) {
        return standardPath
    }

    var index = 0
    while (true) {
        val suffix = if (index == 0) "_converted" else "_converted_$index"
        val candidate = "$parentPath/$baseName$suffix.$extension"
        if (!getDoesFilePathExist(candidate)) {
            return candidate
        }
        index++
    }
}

/**
 * Decodes an image, resizes it to [targetSize], and writes it to [targetPath] using [format].
 * Non-dimension related EXIF attributes are copied from the source when possible.
 */
fun BaseSimpleActivity.convertImageToFile(
    sourcePath: String,
    targetPath: String,
    targetSize: Point,
    format: Bitmap.CompressFormat,
    quality: Int,
): Boolean {
    val oldExif = try {
        ExifInterface(sourcePath)
    } catch (_: Exception) {
        null
    }

    WebpBitmapFactory.sUseSystemDecoder = false // CVE-2023-4863
    val bitmap = Glide.with(applicationContext)
        .asBitmap()
        .load(sourcePath)
        .apply(
            RequestOptions()
                .format(DecodeFormat.PREFER_ARGB_8888)
                .disallowHardwareConfig()
                .skipMemoryCache(true)
                .diskCacheStrategy(DiskCacheStrategy.NONE),
        )
        .set(WebpDownsampler.USE_SYSTEM_DECODER, false) // CVE-2023-4863
        .submit(targetSize.x, targetSize.y)
        .get()

    val scaled = if (bitmap.width != targetSize.x || bitmap.height != targetSize.y) {
        bitmap.scale(targetSize.x, targetSize.y, true)
    } else {
        bitmap
    }

    val output = if (format == Bitmap.CompressFormat.JPEG && !sourcePath.isJpg()) {
        scaled.flattenAlphaOnWhite()
    } else {
        scaled
    }

    val outputStream = getFileOutputStreamSync(targetPath, targetPath.getMimeType())
    if (outputStream == null) {
        if (output !== scaled) {
            output.recycle()
        }
        if (scaled !== bitmap) {
            scaled.recycle()
        }
        return false
    }

    val success = outputStream.use {
        output.compress(format, quality.coerceIn(0, 100), it)
    }

    if (success) {
        try {
            val newExif = ExifInterface(targetPath)
            oldExif?.copyNonDimensionAttributesTo(newExif)
        } catch (_: Exception) {
        }
    }

    if (output !== scaled) {
        output.recycle()
    }
    if (scaled !== bitmap) {
        scaled.recycle()
    }

    return success
}

private fun Bitmap.flattenAlphaOnWhite(): Bitmap {
    if (!hasAlpha()) {
        return this
    }

    val flattened = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(flattened)
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(this, 0f, 0f, null)
    return flattened
}
