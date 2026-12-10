package org.fossify.gallery.helpers

import android.graphics.RectF
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * One split of the source video. A split always covers [splitStartUs, splitEndUs], while the
 * visible part is [trimStartUs, trimEndUs]. Keeping the split bounds separate lets each split be
 * trimmed without moving its neighbours.
 */
data class VideoEditSegment(
    val splitStartUs: Long,
    var splitEndUs: Long,
    var trimStartUs: Long,
    var trimEndUs: Long,
    var isDeleted: Boolean = false,
) {
    val keptDurationUs: Long
        get() = (trimEndUs - trimStartUs).coerceAtLeast(0L)

    val isKept: Boolean
        get() = !isDeleted && keptDurationUs > 0L
}

data class VideoCropRect(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 1f,
    var bottom: Float = 1f,
) {
    val width: Float
        get() = (right - left).coerceAtLeast(0f)

    val height: Float
        get() = (bottom - top).coerceAtLeast(0f)

    val isFull: Boolean
        get() = left <= 0.0001f && top <= 0.0001f && right >= 0.9999f && bottom >= 0.9999f

    fun copy(): VideoCropRect = VideoCropRect(left, top, right, bottom)

    fun setFull() {
        left = 0f
        top = 0f
        right = 1f
        bottom = 1f
    }

    fun rotateClockwise() {
        val oldLeft = left
        val oldTop = top
        val oldRight = right
        val oldBottom = bottom
        left = 1f - oldBottom
        top = oldLeft
        right = 1f - oldTop
        bottom = oldRight
    }

    fun flipHorizontally() {
        val oldLeft = left
        val oldRight = right
        left = 1f - oldRight
        right = 1f - oldLeft
    }

    fun toRectF(): RectF = RectF(left, top, right, bottom)
}

data class VideoFileInfo(
    val path: String,
    val durationUs: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val videoMimeType: String?,
    val audioMimeType: String?,
    val hasAudio: Boolean,
    val fileSize: Long,
    val frameRate: Float,
) {
    val displayWidth: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width

    val displayHeight: Int
        get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height

    val durationMs: Long
        get() = durationUs / 1000L

    val sourceAverageBitrate: Int
        get() {
            if (durationUs <= 0L || fileSize <= 0L) return 0
            return ((fileSize * 8.0) / (durationUs / 1_000_000.0)).roundToInt()
        }

    val isMp4Compatible: Boolean
        get() = path.substringAfterLast('.', "").lowercase() in setOf("mp4", "m4v", "mov")
}

data class CropBounds(
    val widthPx: Int,
    val heightPx: Int,
    val leftNdc: Float,
    val rightNdc: Float,
    val bottomNdc: Float,
    val topNdc: Float,
)

/**
 * Returns the size of the enclosing rectangle after rotating [width] x [height] by [degrees].
 */
fun rotatedBoundingSize(width: Int, height: Int, degrees: Float): Pair<Float, Float> {
    if (width <= 0 || height <= 0) return width.toFloat() to height.toFloat()
    val normalized = ((degrees % 360f) + 360f) % 360f
    if (normalized == 0f) return width.toFloat() to height.toFloat()
    val radians = Math.toRadians(normalized.toDouble())
    val cosValue = abs(cos(radians)).toFloat()
    val sinValue = abs(sin(radians)).toFloat()
    return (width * cosValue + height * sinValue) to (width * sinValue + height * cosValue)
}

/**
 * Calculates the exact crop passed to Media3's Crop effect. Media3 uses normalized device
 * coordinates with the y-axis pointing up, while the editor stores a top-left based rect.
 */
fun calculateCropBounds(
    videoWidth: Int,
    videoHeight: Int,
    quarterTurns: Int,
    straightenDegrees: Float,
    crop: VideoCropRect,
): CropBounds {
    val totalRotation = (quarterTurns * 90f + straightenDegrees)
    val (boundingWidth, boundingHeight) = rotatedBoundingSize(videoWidth, videoHeight, totalRotation)
    val outWidth = (boundingWidth * crop.width).roundToInt().coerceAtLeast(2)
    val outHeight = (boundingHeight * crop.height).roundToInt().coerceAtLeast(2)
    return CropBounds(
        widthPx = outWidth,
        heightPx = outHeight,
        leftNdc = -1f + 2f * crop.left,
        rightNdc = -1f + 2f * crop.right,
        bottomNdc = 1f - 2f * crop.bottom,
        topNdc = 1f - 2f * crop.top,
    )
}

fun readVideoFileInfo(path: String): VideoFileInfo? {
    val extractor = MediaExtractor()
    return try {
        extractor.setDataSource(path)
        var videoFormat: MediaFormat? = null
        var audioFormat: MediaFormat? = null
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("video/") && videoFormat == null) {
                videoFormat = format
            } else if (mime.startsWith("audio/") && audioFormat == null) {
                audioFormat = format
            }
        }

        val format = videoFormat ?: return null
        val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
            format.getInteger(MediaFormat.KEY_ROTATION)
        } else {
            0
        }
        val videoBitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
            format.getInteger(MediaFormat.KEY_BIT_RATE)
        } else {
            0
        }
        val frameRate = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            readFloat(format, MediaFormat.KEY_FRAME_RATE, 30f)
        } else {
            30f
        }
        val audioBitrate = if (audioFormat != null && audioFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
            audioFormat.getInteger(MediaFormat.KEY_BIT_RATE)
        } else {
            0
        }
        VideoFileInfo(
            path = path,
            durationUs = durationUs,
            width = width,
            height = height,
            rotationDegrees = ((rotation % 360) + 360) % 360,
            videoBitrate = videoBitrate,
            audioBitrate = audioBitrate,
            videoMimeType = format.getString(MediaFormat.KEY_MIME),
            audioMimeType = audioFormat?.getString(MediaFormat.KEY_MIME),
            hasAudio = audioFormat != null,
            fileSize = File(path).length(),
            frameRate = frameRate,
        )
    } catch (e: Exception) {
        null
    } finally {
        runCatching { extractor.release() }
    }
}

private fun readFloat(format: MediaFormat, key: String, defaultValue: Float): Float {
    return try {
        if (format.containsKey(key)) format.getFloat(key) else defaultValue
    } catch (e: Exception) {
        try {
            if (format.containsKey(key)) format.getInteger(key).toFloat() else defaultValue
        } catch (second: Exception) {
            defaultValue
        }
    }
}
