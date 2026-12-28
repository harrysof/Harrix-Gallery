package com.harrix.gallery.helpers

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.harrix.gallery.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.DecimalFormat

/**
 * Captures the current video frame (pure TextureView content or the decoded frame at the
 * current position) and stores it as a JPEG in DCIM/Screenshots. The file is named after
 * the video, appending _1, _2, ... when a file with that name already exists.
 */
object VideoScreenshot {
    private const val JPEG_QUALITY = 95

    fun captureTexture(textureView: android.view.TextureView?): Bitmap? {
        if (textureView == null) return null
        return try {
            if (textureView.isAvailable) textureView.bitmap else null
        } catch (e: Exception) {
            null
        }
    }

    fun extractFrame(context: Context, source: String, positionMs: Long): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (source.startsWith("content://") || source.startsWith("file://")) {
                retriever.setDataSource(context, Uri.parse(source))
            } else {
                retriever.setDataSource(source)
            }
            retriever.getFrameAtTime(positionMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun saveAsync(
        context: Context,
        preview: Bitmap?,
        source: String,
        videoName: String,
        positionMs: Long,
        onResult: (String?) -> Unit
    ) {
        val appContext = context.applicationContext
        org.fossify.commons.helpers.ensureBackgroundThread {
            var frame = preview
            if (frame == null) {
                frame = extractFrame(appContext, source, positionMs)
            }
            val saved = frame?.let { saveToGallery(appContext, it, videoName) }
            if (frame != null && frame !== preview) {
                runCatching { frame.recycle() }
            }
            Handler(Looper.getMainLooper()).post {
                onResult(saved)
            }
        }
    }

    fun saveToGallery(context: Context, bitmap: Bitmap, videoName: String): String? {
        val baseName = videoName.substringBeforeLast('.', videoName).ifBlank { "Screenshot" }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, bitmap, baseName)
        } else {
            saveViaFile(context, bitmap, baseName)
        }
    }

    private fun saveViaMediaStore(context: Context, bitmap: Bitmap, baseName: String): String? {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DCIM}/Screenshots/"
        var attempt = 0
        while (attempt < 10000) {
            val candidate = if (attempt == 0) "$baseName.jpg" else "${baseName}_$attempt.jpg"
            if (!existsInMediaStore(context, candidate)) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, candidate)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = try {
                    resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                } catch (e: Exception) {
                    null
                }
                if (uri != null) {
                    try {
                        resolver.openOutputStream(uri)?.use { out ->
                            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                                throw IOException("compress failed")
                            }
                        } ?: throw IOException("no output stream")
                        val done = ContentValues().apply {
                            put(MediaStore.Images.Media.IS_PENDING, 0)
                        }
                        resolver.update(uri, done, null, null)
                        return candidate
                    } catch (e: Exception) {
                        runCatching { resolver.delete(uri, null, null) }
                    }
                }
            }
            attempt++
        }
        return null
    }

    private fun existsInMediaStore(context: Context, displayName: String): Boolean {
        return try {
            val projection = arrayOf(MediaStore.Images.Media._ID)
            val selection = "${MediaStore.Images.Media.DISPLAY_NAME} = ? AND ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
            val args = arrayOf(displayName, "${Environment.DIRECTORY_DCIM}/Screenshots%")
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { it.moveToFirst() } ?: false
        } catch (e: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaFile(context: Context, bitmap: Bitmap, baseName: String): String? {
        return try {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots")
            if (!dir.exists() && !dir.mkdirs()) return null
            var attempt = 0
            var file: File? = null
            while (attempt < 10000) {
                val candidate = if (attempt == 0) "$baseName.jpg" else "${baseName}_$attempt.jpg"
                val candidateFile = File(dir, candidate)
                if (!candidateFile.exists()) {
                    file = candidateFile
                    break
                }
                attempt++
            }
            val target = file ?: return null
            FileOutputStream(target).use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                    return null
                }
            }
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("image/jpeg"), null)
            target.name
        } catch (e: Exception) {
            null
        }
    }
}

fun TextView.applyVideoSpeedButtonMode(screenshotMode: Boolean, speed: Float, isSlow: Boolean) {
    val drawableRes = when {
        screenshotMode -> R.drawable.ic_screenshot_vector
        isSlow -> R.drawable.ic_playback_speed_slow_vector
        else -> R.drawable.ic_playback_speed_vector
    }
    val drawable = AppCompatResources.getDrawable(context, drawableRes)
    setCompoundDrawablesRelativeWithIntrinsicBounds(drawable, null, null, null)
    if (screenshotMode) {
        // The screenshot action is icon-only and fully described for TalkBack.
        text = ""
        contentDescription = context.getString(R.string.screenshot)
    } else {
        text = "${DecimalFormat("#.##").format(speed)}x"
        contentDescription = context.getString(R.string.playback_speed)
    }
}
