package com.harrix.gallery.helpers

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore.Files
import android.provider.MediaStore.Images
import com.awxkee.jxlcoder.JxlCoder
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getResolution
import com.harrix.gallery.models.Medium
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Details shown in the swipe-up bottom sheet of the viewer, styled after Samsung Gallery:
 * date/time, filename and a single technical line split with vertical bars.
 */
data class MediaDetails(
    val timestamp: Long,
    val name: String,
    val infoLine: String
) {
    fun dateText(context: Context): String {
        if (timestamp <= 0L) return ""
        return timestamp.formatDate(context)
    }

    companion object {
        private data class VideoDetailsInfo(
            val width: Int,
            val height: Int,
            val bitrateBps: Int,
            val frameRate: Float,
        )

        fun build(context: Context, medium: Medium): MediaDetails {
            val file = File(medium.path)
            val timestamp = runCatching {
                file.lastModified().takeIf { it > 0L } ?: medium.modified
            }.getOrDefault(medium.modified)
            val name = runCatching {
                medium.name.ifEmpty { file.name }
            }.getOrDefault(medium.name)

            val parts = ArrayList<String>()
            val resolution = runCatching { getResolutionText(context, medium, file) }.getOrDefault("")
            if (resolution.isNotEmpty()) parts.add(resolution)

            val size = runCatching { file.length().takeIf { it > 0L } ?: medium.size }.getOrDefault(0L)
            if (size > 0L) parts.add(size.formatSize())

            if (medium.isVideo()) {
                runCatching { readVideoDetailsInfo(context, medium) }.getOrNull()?.let { info ->
                    if (info.bitrateBps > 0) parts.add(formatBitrate(info.bitrateBps))
                    if (info.frameRate > 0f) parts.add(formatFrameRate(info.frameRate))
                }
            }

            return MediaDetails(
                timestamp = timestamp,
                name = name,
                infoLine = parts.joinToString("  |  ")
            )
        }

        private fun getResolutionText(context: Context, medium: Medium, file: File): String {
            if (medium.isVideo()) {
                readVideoDetailsInfo(context, medium)?.let {
                    if (it.width > 0 && it.height > 0) {
                        return "${it.width} x ${it.height}"
                    }
                }
            }

            if (medium.name.endsWith(".jxl", ignoreCase = true)) {
                val resolution = try {
                    JxlCoder.getSize(file.readBytes())
                } catch (ignored: OutOfMemoryError) {
                    null
                } catch (ignored: Exception) {
                    null
                }
                resolution?.let {
                    if (it.width > 0 && it.height > 0) return "${it.width} x ${it.height}"
                }
            }

            return context.getResolution(file.absolutePath)?.let { "${it.x} x ${it.y}" }.orEmpty()
        }

        private fun readVideoDetailsInfo(context: Context, medium: Medium): VideoDetailsInfo? {
            if (!medium.path.startsWith("content://")) {
                readVideoFileInfo(medium.path)?.let { info ->
                    val sourceBitrate = if (info.sourceAverageBitrate > 0) {
                        info.sourceAverageBitrate
                    } else {
                        info.videoBitrate + info.audioBitrate
                    }
                    if (info.displayWidth > 0 && info.displayHeight > 0) {
                        return VideoDetailsInfo(info.displayWidth, info.displayHeight, sourceBitrate, info.frameRate)
                    }
                }
            }
            return readVideoDetailsViaRetriever(context, medium)
        }

        private fun readVideoDetailsViaRetriever(context: Context, medium: Medium): VideoDetailsInfo? {
            val retriever = MediaMetadataRetriever()
            return try {
                if (medium.path.startsWith("content://")) {
                    retriever.setDataSource(context, Uri.parse(medium.path))
                } else {
                    retriever.setDataSource(medium.path)
                }
                val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (width <= 0 || height <= 0) {
                    return null
                }
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val isRotated = rotation == 90 || rotation == 270
                val displayWidth = if (isRotated) height else width
                val displayHeight = if (isRotated) width else height
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val metadataBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                val fileSize = fileSizeForPath(medium.path).takeIf { it > 0L } ?: medium.size
                val averageBitrate = if (durationMs > 0L && fileSize > 0L) {
                    ((fileSize * 8.0) / (durationMs / 1000.0)).roundToInt()
                } else {
                    0
                }
                val bitrate = if (averageBitrate > 0) averageBitrate else metadataBitrate
                val captureFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toLongOrNull() ?: 0L
                val frameRate = captureFps?.takeIf { it > 0f }
                    ?: if (frameCount > 0L && durationMs > 0L) frameCount * 1000f / durationMs else 0f
                VideoDetailsInfo(displayWidth, displayHeight, bitrate, frameRate)
            } catch (e: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun fileSizeForPath(path: String): Long {
            return try {
                File(path).length()
            } catch (e: Exception) {
                0L
            }
        }

        private fun formatBitrate(bitrateBps: Int): String {
            val kbps = (bitrateBps / 1000f).roundToInt().coerceAtLeast(1)
            return "${kbps}kbps"
        }

        private fun formatFrameRate(frameRate: Float): String {
            val formatter = DecimalFormat("0.##", DecimalFormatSymbols(Locale.US))
            return "${formatter.format(frameRate)}fps"
        }
    }
}
