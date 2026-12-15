package org.fossify.gallery.fragments

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files
import android.provider.MediaStore.Images
import android.view.MotionEvent
import androidx.exifinterface.media.ExifInterface
import androidx.fragment.app.Fragment
import org.fossify.commons.extensions.*
import org.fossify.gallery.extensions.config
import org.fossify.gallery.helpers.*
import org.fossify.gallery.models.Medium
import java.io.File
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlin.math.roundToInt
import com.awxkee.jxlcoder.JxlCoder

abstract class ViewPagerFragment : Fragment() {
    var listener: FragmentListener? = null

    private var mTouchDownTime = 0L
    private var mTouchDownX = 0f
    private var mTouchDownY = 0f
    private var mCloseDownThreshold = 100f
    private var mIgnoreCloseDown = false

    abstract fun fullscreenToggled(isFullscreen: Boolean)

    interface FragmentListener {
        fun fragmentClicked()

        fun videoEnded(): Boolean

        fun goToPrevItem()

        fun goToNextItem()

        fun launchViewVideoIntent(path: String)

        fun isSlideShowActive(): Boolean

        fun isFullScreen(): Boolean
    }

    private data class VideoDetailsInfo(
        val width: Int,
        val height: Int,
        val bitrateBps: Int,
        val frameRate: Float,
    )

    fun getMediumExtendedDetails(medium: Medium): String {
        val context = context ?: return ""
        val file = File(medium.path)
        if (!context.getDoesFilePathExist(file.absolutePath)) {
            return ""
        }

        val path = "${file.parent.orEmpty().trimEnd('/')}/"
        val detailsFlag = context.config.extendedDetails
        val lines = arrayListOf<String>()

        if (detailsFlag and EXT_NAME != 0 && medium.name.isNotEmpty()) {
            lines.add(medium.name)
        }

        val videoInfo = if (medium.isVideo()) readVideoDetailsInfo(context, medium) else null
        val resolutionText = if (detailsFlag and EXT_RESOLUTION != 0) getResolutionText(medium, file, videoInfo) else null
        val sizeText = if (detailsFlag and EXT_SIZE != 0) file.length().formatSize() else null

        val technicalDetails = arrayListOf<String>()
        resolutionText?.takeIf { it.isNotEmpty() }?.let { technicalDetails.add(it) }
        sizeText?.takeIf { it.isNotEmpty() }?.let { technicalDetails.add(it) }
        if (videoInfo != null && (resolutionText != null || sizeText != null)) {
            if (videoInfo.bitrateBps > 0) {
                technicalDetails.add(formatBitrate(videoInfo.bitrateBps))
            }
            if (videoInfo.frameRate > 0f) {
                technicalDetails.add(formatFrameRate(videoInfo.frameRate))
            }
        }
        if (technicalDetails.isNotEmpty()) {
            lines.add(technicalDetails.joinToString(" "))
        }

        if (detailsFlag and EXT_PATH != 0 && path.isNotEmpty()) {
            lines.add(path)
        }

        if (detailsFlag and EXT_LAST_MODIFIED != 0) {
            getFileLastModified(file).takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        }

        val needsExif = detailsFlag and (EXT_DATE_TAKEN or EXT_CAMERA_MODEL or EXT_EXIF_PROPERTIES) != 0
        val exif = if (needsExif) {
            try {
                ExifInterface(medium.path)
            } catch (e: Exception) {
                null
            }
        } else {
            null
        }

        if (detailsFlag and EXT_DATE_TAKEN != 0) {
            exif?.getExifDateTaken(context)?.takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        }

        if (detailsFlag and EXT_CAMERA_MODEL != 0) {
            exif?.getExifCameraModel()?.takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        }

        if (detailsFlag and EXT_EXIF_PROPERTIES != 0) {
            exif?.getExifProperties()?.takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        }

        if (detailsFlag and EXT_GPS != 0) {
            getLatLonAltitude(medium.path).takeIf { it.isNotEmpty() }?.let { lines.add(it) }
        }
        return lines.joinToString("\n")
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

    fun getPathToLoad(medium: Medium): String {
        val context = context ?: return medium.path
        return if (context.isPathOnOTG(medium.path)) {
            medium.path.getOTGPublicPath(context)
        } else {
            medium.path
        }
    }

    private fun getResolutionText(medium: Medium, file: File, videoInfo: VideoDetailsInfo?): String? {
        if (videoInfo != null) {
            return "${videoInfo.width} x ${videoInfo.height}"
        }

        if (medium.name.endsWith(".jxl", ignoreCase = true)) {
            val resolution = try {
                JxlCoder.getSize(file.readBytes())
            } catch (ignored: OutOfMemoryError) {
                null
            } catch (ignored: Exception) {
                null
            }
            return resolution?.let { "${it.width} x ${it.height}" }
        }

        return context?.getResolution(file.absolutePath)?.let { "${it.x} x ${it.y}" }
    }

    private fun getFileLastModified(file: File): String {
        val context = context ?: return ""
        val projection = arrayOf(Images.Media.DATE_MODIFIED)
        val uri = Files.getContentUri("external")
        val selection = "${MediaStore.MediaColumns.DATA} = ?"
        val selectionArgs = arrayOf(file.absolutePath)
        val cursor = context.contentResolver.query(uri, projection, selection, selectionArgs, null)
        cursor?.use {
            return if (cursor.moveToFirst()) {
                val dateModified = cursor.getLongValue(Images.Media.DATE_MODIFIED) * 1000L
                dateModified.formatDate(context)
            } else {
                file.lastModified().formatDate(context)
            }
        }
        return ""
    }

    private fun getLatLonAltitude(path: String): String {
        var result = ""
        val exif = try {
            ExifInterface(path)
        } catch (e: Exception) {
            return ""
        }

        val latLon = FloatArray(2)

        if (exif.getLatLong(latLon)) {
            result = "${latLon[0]},  ${latLon[1]}"
        }

        val altitude = exif.getAltitude(0.0)
        if (altitude != 0.0) {
            result += ",  ${altitude}m"
        }

        return result.trimStart(',').trim()
    }

    protected fun handleEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mTouchDownTime = System.currentTimeMillis()
                mTouchDownX = event.rawX
                mTouchDownY = event.rawY
            }

            MotionEvent.ACTION_POINTER_DOWN -> mIgnoreCloseDown = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val diffX = mTouchDownX - event.rawX
                val diffY = mTouchDownY - event.rawY

                val downGestureDuration = System.currentTimeMillis() - mTouchDownTime
                if (!mIgnoreCloseDown && (Math.abs(diffY) > Math.abs(diffX)) && (diffY < -mCloseDownThreshold) && downGestureDuration < MAX_CLOSE_DOWN_GESTURE_DURATION && context?.config?.allowDownGesture == true) {
                    activity?.finish()
                    activity?.overridePendingTransition(0, org.fossify.commons.R.anim.slide_down)
                }
                mIgnoreCloseDown = false
            }
        }
    }
}
