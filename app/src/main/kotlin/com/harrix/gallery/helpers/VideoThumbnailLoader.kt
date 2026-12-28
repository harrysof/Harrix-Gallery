package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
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
 * Loads and caches small filmstrips / scrub preview strips. All decoding happens on one
 * background thread, so the main thread only ever receives already decoded bitmaps.
 */
class VideoThumbnailLoader(private val context: Context) {
    private val executor = Executors.newSingleThreadExecutor()
    private val rangeExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    @Volatile private var rangeGeneration = 0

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
                    val positionUs = if (count <= 1) {
                        0L
                    } else {
                        (durationUs * index / count.toLong()).coerceAtLeast(0L)
                    }
                    bitmap = generateFrame(path, positionUs, rotationDegrees)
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

    /**
     * Loads a small set of sharper frames covering [startUs, endUs] for precision trimming.
     * Runs on its own worker so it is never queued behind full filmstrip generation.
     */
    fun loadRange(
        path: String,
        rotationDegrees: Int,
        startUs: Long,
        endUs: Long,
        count: Int,
        onLoaded: (index: Int, bitmap: Bitmap) -> Unit,
    ) {
        if (endUs <= startUs || count <= 0) return
        val myGeneration = ++rangeGeneration

        rangeExecutor.execute {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            if (myGeneration != rangeGeneration) return@execute
            val cacheDir = getRangeCacheDir(path, rotationDegrees, startUs, endUs, count)
            cacheDir.mkdirs()
            var retriever: MediaMetadataRetriever? = null
            var metaWidth: Int? = null
            var metaHeight: Int? = null
            try {
                for (index in 0 until count) {
                    if (myGeneration != rangeGeneration) return@execute
                    val file = File(cacheDir, "frame_$index.jpg")
                    var bitmap: Bitmap? = if (file.exists()) {
                        BitmapFactory.decodeFile(file.absolutePath)
                    } else {
                        if (retriever == null) {
                            retriever = createRetriever(path)
                            retriever?.let {
                                metaWidth = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                                metaHeight = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                            }
                        }
                        val activeRetriever = retriever ?: return@execute
                        val spanUs = endUs - startUs
                        val positionUs = startUs + spanUs * index / count + spanUs / (count * 2L)
                        extractFrame(
                            activeRetriever,
                            positionUs,
                            rotationDegrees,
                            metaWidth,
                            metaHeight,
                            longSide = RANGE_THUMB_LONG_SIDE,
                        )?.also { generated ->
                            runCatching {
                                FileOutputStream(file).use { stream ->
                                    generated.compress(Bitmap.CompressFormat.JPEG, 86, stream)
                                }
                            }
                        }
                    }
                    if (bitmap != null) {
                        val result = bitmap
                        mainHandler.post {
                            if (myGeneration == rangeGeneration) {
                                onLoaded(index, result)
                            }
                        }
                    }
                }
            } finally {
                runCatching { retriever?.release() }
            }
        }
    }

    fun cancel() {
        generation++
    }

    fun cancelRange() {
        rangeGeneration++
    }

    fun shutdown() {
        generation++
        rangeGeneration++
        executor.shutdownNow()
        rangeExecutor.shutdownNow()
    }

    private fun getCacheDir(path: String, count: Int): File {
        val stamp = runCatching { File(path).lastModified() }.getOrDefault(0L)
        val key = md5("$path|$stamp|$count")
        return File(File(context.cacheDir, "video_editor_thumbs"), key)
    }

    private fun getRangeCacheDir(
        path: String,
        rotationDegrees: Int,
        startUs: Long,
        endUs: Long,
        count: Int,
    ): File {
        val stamp = fileStamp(path)
        val key = md5("$path|$stamp|$rotationDegrees|$startUs|$endUs|$count")
        return File(File(context.cacheDir, "video_precision_thumbs"), key)
    }

    private fun fileStamp(path: String): Long {
        return if (path.startsWith("content://")) {
            runCatching {
                context.contentResolver.openFileDescriptor(Uri.parse(path), "r")?.use {
                    it.statSize.toString().hashCode().toLong()
                }
            }.getOrNull() ?: 0L
        } else {
            val filePath = if (path.startsWith("file://")) Uri.parse(path).path ?: path else path
            runCatching { File(filePath).lastModified() }.getOrDefault(0L)
        }
    }

    private fun createRetriever(source: String): MediaMetadataRetriever? {
        val retriever = MediaMetadataRetriever()
        return try {
            when {
                source.startsWith("content://") -> {
                    val afd = context.contentResolver.openFileDescriptor(Uri.parse(source), "r")
                        ?: return null
                    afd.use { retriever.setDataSource(it.fileDescriptor) }
                }
                source.startsWith("file://") -> {
                    retriever.setDataSource(Uri.parse(source).path ?: source)
                }
                else -> retriever.setDataSource(source)
            }
            retriever
        } catch (e: Exception) {
            runCatching { retriever.release() }
            null
        }
    }

    private fun generateFrame(path: String, positionUs: Long, rotationDegrees: Int): Bitmap? {
        val retriever = createRetriever(path) ?: return null
        return try {
            val metaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
            val metaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
            extractFrame(retriever, positionUs, rotationDegrees, metaWidth, metaHeight, THUMB_LONG_SIDE)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extractFrame(
        retriever: MediaMetadataRetriever,
        positionUs: Long,
        rotationDegrees: Int,
        metaWidth: Int?,
        metaHeight: Int?,
        longSide: Int,
    ): Bitmap? {
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        if (normalizedRotation != 0) {
            // A few Android versions already apply the container rotation. Compare the returned
            // bitmap against the raw track dimensions so we never rotate the frame twice.
            val fullFrame = retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return null
            val alreadyRotated = metaWidth != null && metaHeight != null && metaWidth > 0 && metaHeight > 0 &&
                fullFrame.width == metaHeight && fullFrame.height == metaWidth
            val scaled = scaleDown(fullFrame, longSide)
            return if (alreadyRotated) scaled else rotate(scaled, normalizedRotation)
        }

        val targetWidth: Int
        val targetHeight: Int
        if (metaWidth != null && metaHeight != null && metaWidth > 0 && metaHeight > 0) {
            if (metaWidth >= metaHeight) {
                targetWidth = longSide
                targetHeight = (longSide.toFloat() * metaHeight / metaWidth).roundToInt().coerceAtLeast(1)
            } else {
                targetHeight = longSide
                targetWidth = (longSide.toFloat() * metaWidth / metaHeight).roundToInt().coerceAtLeast(1)
            }
        } else {
            targetWidth = longSide
            targetHeight = longSide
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
        return scaled ?: retriever.getFrameAtTime(positionUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            ?.let { scaleDown(it, longSide) }
    }

    private fun scaleDown(original: Bitmap, longSide: Int): Bitmap {
        val maxSide = max(original.width, original.height)
        if (maxSide <= longSide) {
            return original
        }
        val scale = longSide.toFloat() / maxSide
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
        private const val RANGE_THUMB_LONG_SIDE = 340

    }
}
