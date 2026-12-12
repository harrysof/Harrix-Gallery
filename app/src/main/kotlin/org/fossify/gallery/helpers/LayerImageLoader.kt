package org.fossify.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.request.RequestOptions
import java.io.File
import java.io.IOException
import kotlin.math.max

/**
 * Decodes an imported image with a bounded size and applies its EXIF orientation,
 * so layers can be placed correctly without loading full camera resolution bitmaps.
 *
 * Content URIs are copied to a temporary cache file first: some pickers (cloud
 * providers, photo pickers) only allow their stream to be read once. The local file
 * is decoded with Glide, which understands every format the gallery supports, and
 * BitmapFactory is kept as a fallback.
 */
object LayerImageLoader {
    private const val TAG = "HarrixLayers"
    private const val MAX_DIMENSION = 2048
    private const val MAX_IMPORT_BYTES = 128L * 1024L * 1024L
    private const val COPY_BUFFER_SIZE = 64 * 1024

    data class LoadedLayer(val bitmap: Bitmap, val name: String?)

    fun load(context: Context, uri: Uri): LoadedLayer? {
        val name = queryDisplayName(context, uri)
        val cachedFile = copyToCache(context, uri)
        val sourceUri = cachedFile?.let { Uri.fromFile(it) } ?: uri

        return try {
            val glideBitmap = loadWithGlide(context, sourceUri)
            if (glideBitmap != null) {
                LoadedLayer(constrainToMaxDimension(glideBitmap), name)
            } else {
                val bitmap = loadWithBitmapFactory(context, sourceUri) ?: return null
                LoadedLayer(constrainToMaxDimension(bitmap), name)
            }
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Out of memory while decoding layer $uri", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode layer $uri", e)
            null
        } finally {
            cachedFile?.delete()
        }
    }

    /**
     * Copies a content URI to the app cache so the provider stream is only opened once.
     * Returns null for file URIs or when the copy fails (the caller then tries the URI directly).
     */
    private fun copyToCache(context: Context, uri: Uri): File? {
        if (uri.scheme == "file") {
            return null
        }

        val file = try {
            File.createTempFile("harrix_layer_", ".tmp", context.cacheDir)
        } catch (e: Exception) {
            Log.w(TAG, "Could not create a cache file for layer $uri", e)
            return null
        }

        return try {
            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                file.delete()
                return null
            }

            input.use { source ->
                file.outputStream().use { destination ->
                    val buffer = ByteArray(COPY_BUFFER_SIZE)
                    var totalBytes = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        totalBytes += read
                        if (totalBytes > MAX_IMPORT_BYTES) {
                            throw IOException("Layer image is larger than ${MAX_IMPORT_BYTES / 1024 / 1024} MB")
                        }
                        destination.write(buffer, 0, read)
                    }
                }
            }

            if (file.length() > 0L) {
                file
            } else {
                file.delete()
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to cache layer $uri, trying it directly", e)
            file.delete()
            null
        }
    }

    private fun loadWithGlide(context: Context, uri: Uri): Bitmap? {
        return try {
            Glide.with(context.applicationContext)
                .asBitmap()
                .load(uri)
                .apply(
                    RequestOptions()
                        .format(DecodeFormat.PREFER_ARGB_8888)
                        .disallowHardwareConfig()
                )
                .submit(MAX_DIMENSION, MAX_DIMENSION)
                .get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            Log.w(TAG, "Layer decode interrupted for $uri", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "Out of memory while loading layer with Glide: $uri", e)
            null
        } catch (e: Exception) {
            Log.w(TAG, "Glide failed to load layer $uri", e)
            null
        }
    }

    private fun loadWithBitmapFactory(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null

        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null
        }

        val options = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        val oriented = applyOrientation(decoded, readOrientation(context, uri))
        if (oriented !== decoded) {
            decoded.recycle()
        }
        return oriented
    }

    private fun constrainToMaxDimension(bitmap: Bitmap): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= MAX_DIMENSION) {
            return bitmap
        }

        val scale = MAX_DIMENSION.toFloat() / maxSide
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return try {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        } catch (_: Exception) {
            bitmap
        }
    }

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        var sampleSize = 1
        while (width / sampleSize > MAX_DIMENSION || height / sampleSize > MAX_DIMENSION) {
            sampleSize *= 2
        }
        return sampleSize
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readOrientation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
    }

    private fun applyOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }

            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }

        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }
}
