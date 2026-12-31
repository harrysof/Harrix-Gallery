package com.harrix.gallery.helpers

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.StringRes
import androidx.exifinterface.media.ExifInterface
import com.awxkee.jxlcoder.JxlCoder
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getExifCameraModel
import org.fossify.commons.extensions.getExifDateTaken
import org.fossify.commons.extensions.getExifProperties
import org.fossify.commons.extensions.getResolution
import com.harrix.gallery.R
import com.harrix.gallery.extensions.getFormattedDuration
import com.harrix.gallery.models.Medium
import java.io.File
import java.io.InputStream
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt

data class MediaProperty(
    @StringRes val labelRes: Int,
    val value: String,
)

/**
 * Everything shown by the two-level viewer info sheet. Both levels are produced from the
 * same read so resolution, bitrate, FPS and property values can never disagree.
 */
data class MediaDetails(
    val timestamp: Long,
    val name: String,
    val infoLine: String,
    val properties: List<MediaProperty>,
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
            val durationMs: Long,
        )

        fun build(context: Context, medium: Medium): MediaDetails {
            val file = File(medium.path)
            val timestamp = runCatching {
                file.lastModified().takeIf { it > 0L } ?: medium.modified
            }.getOrDefault(medium.modified)
            val name = runCatching {
                medium.name.ifEmpty { file.name }
            }.getOrDefault(medium.name)
            val path = medium.path
            val parentPath = runCatching {
                if (path.startsWith("content://")) {
                    medium.parentPath.ifEmpty { path.substringBeforeLast('/', "") }
                } else {
                    file.parent ?: path.substringBeforeLast('/', "")
                }
            }.getOrDefault(path.substringBeforeLast('/', ""))
            val size = runCatching { file.length().takeIf { it > 0L } ?: medium.size }.getOrDefault(0L)

            val videoInfo = if (medium.isVideo()) {
                runCatching { readVideoDetailsInfo(context, medium) }.getOrNull()
            } else {
                null
            }
            val resolution = runCatching {
                resolveResolution(context, medium, file, videoInfo)
            }.getOrNull()

            val parts = ArrayList<String>()
            if (resolution != null && resolution.first > 0 && resolution.second > 0) {
                parts.add("${resolution.first} x ${resolution.second}")
            }
            if (size > 0L) parts.add(size.formatSize())
            if (videoInfo != null) {
                if (videoInfo.bitrateBps > 0) parts.add(formatBitrate(videoInfo.bitrateBps))
                if (videoInfo.frameRate > 0f) parts.add(formatFrameRate(videoInfo.frameRate))
            }

            val properties = ArrayList<MediaProperty>()
            if (name.isNotEmpty()) {
                properties.add(MediaProperty(org.fossify.commons.R.string.name, name))
            }
            if (parentPath.isNotEmpty()) {
                properties.add(MediaProperty(org.fossify.commons.R.string.path, parentPath))
            }
            if (size > 0L) {
                properties.add(MediaProperty(org.fossify.commons.R.string.size, size.formatSize()))
            }
            val durationMs = when {
                videoInfo != null && videoInfo.durationMs > 0L -> videoInfo.durationMs
                medium.isVideo() && medium.videoDuration > 0 -> medium.videoDuration * 1000L
                else -> 0L
            }
            if (durationMs > 0L) {
                properties.add(MediaProperty(org.fossify.commons.R.string.duration, durationMs.getFormattedDuration()))
            }
            if (resolution != null && resolution.first > 0 && resolution.second > 0) {
                val megapixels = formatMegapixels(resolution.first, resolution.second)
                properties.add(
                    MediaProperty(
                        org.fossify.commons.R.string.resolution,
                        "${resolution.first} x ${resolution.second} ($megapixels MP)"
                    )
                )
            }
            if (medium.isVideo()) {
                if (videoInfo != null && videoInfo.bitrateBps > 0) {
                    properties.add(MediaProperty(R.string.media_info_bitrate, formatBitrate(videoInfo.bitrateBps)))
                }
                if (videoInfo != null && videoInfo.frameRate > 0f) {
                    properties.add(MediaProperty(R.string.media_info_frame_rate, formatFrameRate(videoInfo.frameRate)))
                }
                val artist = readMetadata(context, medium, MediaMetadataRetriever.METADATA_KEY_ARTIST)
                if (!artist.isNullOrBlank()) {
                    properties.add(MediaProperty(org.fossify.commons.R.string.artist, artist))
                }
                val album = readMetadata(context, medium, MediaMetadataRetriever.METADATA_KEY_ALBUM)
                if (!album.isNullOrBlank()) {
                    properties.add(MediaProperty(org.fossify.commons.R.string.album, album))
                }
            }
            if (timestamp > 0L) {
                properties.add(
                    MediaProperty(
                        org.fossify.commons.R.string.last_modified,
                        timestamp.formatDate(context)
                    )
                )
            }
            appendExifProperties(context, path, properties)

            return MediaDetails(
                timestamp = timestamp,
                name = name,
                infoLine = parts.joinToString("  |  "),
                properties = properties,
            )
        }

        private fun resolveResolution(
            context: Context,
            medium: Medium,
            file: File,
            videoInfo: VideoDetailsInfo?
        ): Pair<Int, Int>? {
            if (medium.isVideo()) {
                if (videoInfo != null && videoInfo.width > 0 && videoInfo.height > 0) {
                    return videoInfo.width to videoInfo.height
                }
                return context.getResolution(file.absolutePath)?.let { it.x to it.y }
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
                    if (it.width > 0 && it.height > 0) return it.width to it.height
                }
            }
            if (medium.name.endsWith(".ico", ignoreCase = true) || medium.name.endsWith(".cur", ignoreCase = true)) {
                IcoDecoder.readSize(context, file.absolutePath)?.let {
                    if (it.x > 0 && it.y > 0) return it.x to it.y
                }
            }
            if (medium.name.endsWith(".tif", ignoreCase = true) || medium.name.endsWith(".tiff", ignoreCase = true)) {
                TiffDecoder.readSize(context, file.absolutePath)?.let {
                    if (it.x > 0 && it.y > 0) return it.x to it.y
                }
            }

            return context.getResolution(file.absolutePath)?.let { it.x to it.y }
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
                        return VideoDetailsInfo(
                            width = info.displayWidth,
                            height = info.displayHeight,
                            bitrateBps = sourceBitrate,
                            frameRate = info.frameRate,
                            durationMs = info.durationMs,
                        )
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
                val rawWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                val rawHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                if (rawWidth <= 0 || rawHeight <= 0) {
                    return null
                }
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val isRotated = rotation == 90 || rotation == 270
                val displayWidth = if (isRotated) rawHeight else rawWidth
                val displayHeight = if (isRotated) rawWidth else rawHeight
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
                VideoDetailsInfo(displayWidth, displayHeight, bitrate, frameRate, durationMs)
            } catch (e: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun readMetadata(context: Context, medium: Medium, key: Int): String? {
            val retriever = MediaMetadataRetriever()
            return try {
                if (medium.path.startsWith("content://")) {
                    retriever.setDataSource(context, Uri.parse(medium.path))
                } else {
                    retriever.setDataSource(medium.path)
                }
                retriever.extractMetadata(key)?.takeIf { it.isNotBlank() }
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private fun appendExifProperties(
            context: Context,
            path: String,
            properties: ArrayList<MediaProperty>
        ) {
            val stream: InputStream = try {
                if (path.startsWith("content://")) {
                    context.contentResolver.openInputStream(Uri.parse(path))
                } else {
                    File(path).takeIf { it.exists() && it.isFile }?.inputStream()
                }
            } catch (_: Exception) {
                null
            } ?: return

            try {
                stream.use { input ->
                    val exif = ExifInterface(input)
                    val dateTaken = runCatching { exif.getExifDateTaken(context) }.getOrDefault("")
                    if (dateTaken.isNotBlank()) {
                        properties.add(MediaProperty(org.fossify.commons.R.string.date_taken, dateTaken.trim()))
                    }
                    val camera = runCatching { exif.getExifCameraModel() }.getOrDefault("")
                    if (camera.isNotBlank()) {
                        properties.add(MediaProperty(org.fossify.commons.R.string.camera, camera))
                    }
                    val latLon = FloatArray(2)
                    if (runCatching { exif.getLatLong(latLon) }.getOrDefault(false)) {
                        properties.add(
                            MediaProperty(
                                org.fossify.commons.R.string.gps_coordinates,
                                "${latLon[0]}, ${latLon[1]}"
                            )
                        )
                    }
                    val altitude = runCatching { exif.getAltitude(0.0) }.getOrDefault(0.0)
                    if (altitude != 0.0) {
                        properties.add(MediaProperty(org.fossify.commons.R.string.altitude, "${altitude}m"))
                    }
                    val exifLine = runCatching { exif.getExifProperties() }.getOrDefault("")
                    if (exifLine.isNotBlank()) {
                        properties.add(MediaProperty(org.fossify.commons.R.string.exif, exifLine))
                    }
                }
            } catch (_: Exception) {
                // Non-EXIF media or inaccessible content: there is simply nothing to append.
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

        private fun formatMegapixels(width: Int, height: Int): String {
            val megapixels = (width.toDouble() * height.toDouble()) / 1_000_000.0
            val pattern = if (megapixels >= 10.0) "0.0" else "0.00"
            val formatter = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US))
            return formatter.format(megapixels)
        }
    }
}
