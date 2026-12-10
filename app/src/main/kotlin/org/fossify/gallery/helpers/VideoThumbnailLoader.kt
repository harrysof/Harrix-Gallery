package org.fossify.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Loads and caches a small filmstrip. Thumbnails are generated on one background thread, so the
 * main thread only ever receives already decoded bitmaps.
 */
class VideoThumbnailLoader(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0

    fun load(
        path: String,
        durationUs: Long,
        rotationDegrees: Int,
        count: Int,
        onLoaded: (index: Int, bitmap: Bitmap) -> Unit,
    ) {
        val myGeneration = ++generation

        executor.execute {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            if (myGeneration != generation) return@execute
            val cacheDir = getCacheDir(path, count)
            cacheDir.mkdirs()

            for (index in 0 until count) {
                if (myGeneration != generation) return@execute
                val file = File(cacheDir, "thumb_$index.jpg")
                var bitmap: Bitmap? = if (file.exists()) {
                    BitmapFactory.decodeFile(file.absolutePath)
                } else {
                    null
                }
                if (bitmap == null) {
                    bitmap = generateThumbnail(path, durationUs, count, index, rotationDegrees)
                    if (bitmap != null) {
                        runCatching {
                            FileOutputStream(file).use { stream ->
                                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                            }
                        }
                    }
                }
                if (bitmap != null) {
                    val result = bitmap
                    mainHandler.post {
                        if (myGeneration == generation) {
                            onLoaded(index, result)
                        }
                    }
                }
            }
        }
    }

    fun cancel() {
        generation++
    }

    fun shutdown() {
        generation++
        executor.shutdownNow()
    }

    private fun getCacheDir(path: String, count: Int): File {
        val stamp = runCatching { File(path).lastModified() }.getOrDefault(0L)
        val key = md5("$path|$stamp|$count")
        return File(File(context.cacheDir, "video_editor_thumbs"), key)
    }

    private fun generateThumbnail(
        path: String,
        durationUs: Long,
        count: Int,
        index: Int,
        rotationDegrees: Int,
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val positionUs = if (count <= 1) {
                0L
            } else {
                (durationUs * index / count.toLong()).coerceAtLeast(0L)
            }
            val metaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull()
            val metaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull()
            val normalizedRotation = ((rotationDegrees % 360) + 360) % 360

            if (normalizedRotation != 0) {
                // A few Android versions already apply the container rotation. Compare the returned
                // bitmap against the raw track dimensions so we never rotate the frame twice.
                val fullFrame = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return null
                val alreadyRotated = metaWidth != null && metaHeight != null &&
                    fullFrame.width == metaHeight && fullFrame.height == metaWidth
                val scaled = scaleDown(fullFrame)
                if (alreadyRotated) {
                    scaled
                } else {
                    rotate(scaled, normalizedRotation)
                }
            } else {
                val targetWidth: Int
                val targetHeight: Int
                if (metaWidth != null && metaHeight != null && metaWidth > 0 && metaHeight > 0) {
                    if (metaWidth >= metaHeight) {
                        targetWidth = THUMB_LONG_SIDE
                        targetHeight = (THUMB_LONG_SIDE.toFloat() * metaHeight / metaWidth)
                            .roundToInt().coerceAtLeast(1)
                    } else {
                        targetHeight = THUMB_LONG_SIDE
                        targetWidth = (THUMB_LONG_SIDE.toFloat() * metaWidth / metaHeight)
                            .roundToInt().coerceAtLeast(1)
                    }
                } else {
                    targetWidth = THUMB_LONG_SIDE
                    targetHeight = THUMB_LONG_SIDE
                }
                val scaled = if (Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(
                        positionUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        targetWidth,
                        targetHeight,
                    )
                } else {
                    null
                }
                scaled ?: retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?.let { scaleDown(it) }
            }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleDown(original: Bitmap): Bitmap {
        val maxSide = max(original.width, original.height)
        if (maxSide <= THUMB_LONG_SIDE) {
            return original
        }
        val scale = THUMB_LONG_SIDE.toFloat() / maxSide
        val scaled = Bitmap.createScaledBitmap(
            original,
            (original.width * scale).roundToInt().coerceAtLeast(1),
            (original.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== original) original.recycle()
        return scaled
    }

    private fun rotate(source: Bitmap, degrees: Int): Bitmap {
        val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
        val rotated = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        if (rotated !== source) source.recycle()
        return rotated
    }

    private fun md5(value: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    companion object {
        private const val THUMB_LONG_SIDE = 240
    }
}
