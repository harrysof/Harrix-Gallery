package org.fossify.gallery.helpers

import android.content.Context
import android.media.MediaCodecList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import org.fossify.commons.extensions.getFileOutputStreamSync
import org.fossify.commons.extensions.rescanPath
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoExportPlan(
    val isFastPath: Boolean,
    val hasVisualEdits: Boolean,
    val durationUs: Long,
    val outputWidth: Int,
    val outputHeight: Int,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val estimatedBytes: Long,
    val canOverwrite: Boolean,
)

data class VideoExportRequest(
    val info: VideoFileInfo,
    val segments: List<VideoEditSegment>,
    val quarterTurns: Int,
    val flipHorizontal: Boolean,
    val straightenDegrees: Float,
    val crop: VideoCropRect,
    val muted: Boolean,
    val manualBitrate: Int,
    val manualHeight: Int,
)

@androidx.annotation.OptIn(markerClass = [UnstableApi::class, ExperimentalApi::class])
class VideoExporter(private val context: Context) {

    interface Listener {
        fun onProgress(progress: Int)
        fun onCompleted(outputPath: String)
        fun onError(message: String, exception: Exception?)
        fun onCancelled()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var transformer: Transformer? = null
    private var listener: Listener? = null
    private var workingFile: File? = null
    private var destinationPath: String? = null
    private var overwriteSourcePath: String? = null
    private var cancelled = false
    private var running = false
    private var lastProgress = -1
    @Volatile private var released = false

    private val progressRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val current = transformer ?: return
            val holder = ProgressHolder()
            val state = runCatching { current.getProgress(holder) }.getOrNull()
            val progress = if (state == Transformer.PROGRESS_STATE_AVAILABLE) holder.progress else -1
            if (progress != lastProgress) {
                lastProgress = progress
                listener?.onProgress(progress)
            }
            mainHandler.postDelayed(this, 250L)
        }
    }

    fun start(
        request: VideoExportRequest,
        destinationPath: String,
        overwriteSource: Boolean,
        listener: Listener,
    ) {
        check(!running) { "An export is already running." }
        val callback = listener
        this.listener = callback
        this.destinationPath = destinationPath
        this.overwriteSourcePath = if (overwriteSource) request.info.path else null
        this.cancelled = false
        this.lastProgress = -1
        this.running = true
        this.released = false
        val keptSegments = request.segments.filter { it.isKept }
        if (keptSegments.isEmpty() || request.info.durationUs <= 0L) {
            running = false
            callback.onError("The selected video has no exportable footage.", null)
            return
        }

        val preferredParent = if (overwriteSource) {
            File(request.info.path).parentFile
        } else {
            File(destinationPath).parentFile
        }
        val workingParent = if (preferredParent?.canWrite() == true) {
            preferredParent
        } else {
            context.cacheDir
        }
        val target = File(
            workingParent,
            ".harrix_edit_${System.currentTimeMillis()}_${(1000..9999).random()}.mp4",
        )
        workingFile = target
        target.parentFile?.mkdirs()
        if (target.exists()) target.delete()

        try {
            val plan = createExportPlan(request)
            val composition = buildComposition(request, plan)
            val builder = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .experimentalSetTrimOptimizationEnabled(plan.isFastPath)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cancelled || released) return
                        running = false
                        mainHandler.removeCallbacks(progressRunnable)
                        finishExport(callback)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (cancelled || released) return
                        running = false
                        mainHandler.removeCallbacks(progressRunnable)
                        target.delete()
                        workingFile = null
                        callback.onError(friendlyError(exportException), exportException)
                    }
                })

            choiceOfVideoMime(request, plan)?.let { builder.setVideoMimeType(it) }
            if (!request.muted && request.info.hasAudio &&
                request.info.audioMimeType != null &&
                request.info.audioMimeType != MimeTypes.AUDIO_AAC
            ) {
                builder.setAudioMimeType(MimeTypes.AUDIO_AAC)
            }

            if (!plan.isFastPath) {
                val encoderFactory = DefaultEncoderFactory.Builder(context)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder()
                            .setBitrate(plan.videoBitrate)
                            .setiFrameIntervalSeconds(1f)
                            .build(),
                    )
                if (!request.muted && request.info.hasAudio && request.info.audioMimeType != MimeTypes.AUDIO_AAC) {
                    encoderFactory.setRequestedAudioEncoderSettings(
                        AudioEncoderSettings.Builder()
                            .setBitrate(plan.audioBitrate.coerceAtLeast(96_000))
                            .build(),
                    )
                }
                builder.setEncoderFactory(encoderFactory.build())
            }

            transformer = builder.build()
            transformer?.start(composition, target.absolutePath)
            mainHandler.post(progressRunnable)
        } catch (e: Exception) {
            running = false
            target.delete()
            workingFile = null
            callback.onError(e.message ?: "Could not start export", e)
        }
    }

    fun cancel() {
        if (!running) return
        cancelled = true
        running = false
        mainHandler.removeCallbacks(progressRunnable)
        runCatching { transformer?.cancel() }
        transformer = null
        workingFile?.delete()
        workingFile = null
        listener?.onCancelled()
    }

    fun release() {
        released = true
        mainHandler.removeCallbacks(progressRunnable)
        if (running) {
            runCatching { transformer?.cancel() }
        }
        running = false
        transformer = null
        workingFile?.delete()
        workingFile = null
        listener = null
    }

    private fun finishExport(callback: Listener) {
        val target = workingFile ?: return
        val outputPath = overwriteSourcePath ?: destinationPath ?: target.absolutePath
        if (target.renameTo(File(outputPath))) {
            completeExport(outputPath, callback)
            return
        }

        // Renaming can fail on SAF-backed folders. Copy off the main thread so a long export
        // never blocks the UI while the file is being finalized.
        callback.onProgress(-1)
        Thread {
            val copied = try {
                context.getFileOutputStreamSync(outputPath, "video/mp4")?.use { output ->
                    FileInputStream(target).use { input ->
                        input.copyTo(output, DEFAULT_BUFFER_SIZE)
                    }
                } != null
            } catch (e: Exception) {
                false
            }
            mainHandler.post {
                if (released) return@post
                target.delete()
                if (copied) {
                    completeExport(outputPath, callback)
                } else {
                    workingFile = null
                    transformer = null
                    callback.onError("Could not save the edited video.", null)
                }
            }
        }.start()
    }

    private fun completeExport(outputPath: String, callback: Listener) {
        File(outputPath).setLastModified(System.currentTimeMillis())
        runCatching { context.rescanPath(outputPath) }
        workingFile = null
        transformer = null
        callback.onCompleted(outputPath)
    }

    private fun buildComposition(request: VideoExportRequest, plan: VideoExportPlan): Composition {
        val totalRotation = request.quarterTurns * 90f + request.straightenDegrees
        val videoEffects = mutableListOf<androidx.media3.common.Effect>()
        val hasScaleOrRotation = request.quarterTurns != 0 ||
            request.flipHorizontal ||
            abs(request.straightenDegrees) > 0.01f
        if (hasScaleOrRotation) {
            videoEffects += ScaleAndRotateTransformation.Builder()
                .setScale(if (request.flipHorizontal) -1f else 1f, 1f)
                .setRotationDegrees(-totalRotation)
                .build()
        }

        val cropBounds = calculateCropBounds(
            request.info.displayWidth,
            request.info.displayHeight,
            request.quarterTurns,
            request.straightenDegrees,
            request.crop,
        )
        if (!request.crop.isFull) {
            videoEffects += Crop(
                cropBounds.leftNdc,
                cropBounds.rightNdc,
                cropBounds.bottomNdc,
                cropBounds.topNdc,
            )
        }
        if (plan.hasVisualEdits) {
            val evenWidth = plan.outputWidth - (plan.outputWidth % 2)
            val evenHeight = plan.outputHeight - (plan.outputHeight % 2)
            videoEffects += Presentation.createForWidthAndHeight(
                evenWidth.coerceAtLeast(2),
                evenHeight.coerceAtLeast(2),
                Presentation.LAYOUT_SCALE_TO_FIT,
            )
        }

        val effects = Effects(emptyList(), videoEffects)
        val includeAudio = request.info.hasAudio && !request.muted
        val items = request.segments
            .filter { it.isKept }
            .sortedBy { it.splitStartUs }
            .map { segment ->
                val builder = MediaItem.Builder().setUri(Uri.fromFile(File(request.info.path)))
                if (segment.trimStartUs > 0L || segment.trimEndUs < request.info.durationUs) {
                    builder.setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionUs(segment.trimStartUs)
                            .setEndPositionUs(segment.trimEndUs)
                            .build(),
                    )
                }
                EditedMediaItem.Builder(builder.build())
                    .setRemoveAudio(!includeAudio)
                    .setEffects(effects)
                    .build()
            }

        val sequence = if (includeAudio) {
            EditedMediaItemSequence.withAudioAndVideoFrom(items)
        } else {
            EditedMediaItemSequence.withVideoFrom(items)
        }

        val compositionBuilder = Composition.Builder(sequence)
        if (items.size > 1 && plan.isFastPath) {
            compositionBuilder.setTransmuxVideo(true)
            if (includeAudio && request.info.audioMimeType == MimeTypes.AUDIO_AAC) {
                compositionBuilder.setTransmuxAudio(true)
            }
        } else if (items.size > 1 && includeAudio) {
            val audioCanBeTransmuxed = request.info.audioMimeType == MimeTypes.AUDIO_AAC
            compositionBuilder.setTransmuxAudio(audioCanBeTransmuxed)
        }
        if (plan.hasVisualEdits) {
            compositionBuilder.setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
        }
        return compositionBuilder.build()
    }

    private fun choiceOfVideoMime(request: VideoExportRequest, plan: VideoExportPlan): String? {
        val sourceMime = request.info.videoMimeType
        if (plan.isFastPath) {
            return sourceMime?.takeIf { it in SUPPORTED_CODECS && it.isSupportedEncoder() }
        }
        return when {
            sourceMime != null && sourceMime in SUPPORTED_CODECS && sourceMime.isSupportedEncoder() -> sourceMime
            MimeTypes.VIDEO_H264.isSupportedEncoder() -> MimeTypes.VIDEO_H264
            else -> null
        }
    }

    private fun friendlyError(exception: ExportException): String {
        val cause = exception.cause?.message ?: exception.message.orEmpty()
        return when {
            cause.isBlank() -> "Could not export the video."
            exception.errorCode == ExportException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The source video could not be read."
            exception.errorCode == ExportException.ERROR_CODE_MUXING_FAILED -> "The edited video could not be written."
            exception.errorCode == ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED -> "This video format is not supported by the device encoder."
            else -> cause
        }
    }

    private fun String?.isSupportedEncoder(): Boolean {
        if (this.isNullOrBlank()) return false
        return runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { codec ->
                codec.isEncoder && codec.supportedTypes.any { it.equals(this, ignoreCase = true) }
            }
        }.getOrDefault(false)
    }

    companion object {
        private val SUPPORTED_CODECS = setOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265)
        private const val DEFAULT_AUDIO_BITRATE = 128_000

        fun createExportPlan(request: VideoExportRequest): VideoExportPlan {
            val durationUs = request.segments.filter { it.isKept }.sumOf { it.keptDurationUs }
            val hasVisualEdits = request.quarterTurns != 0 ||
                request.flipHorizontal ||
                abs(request.straightenDegrees) > 0.01f ||
                !request.crop.isFull ||
                request.manualHeight > 0
            val sourceCodecCanRemux = request.info.videoMimeType != null &&
                request.info.videoMimeType in SUPPORTED_CODECS
            val sourceAudioCanRemux = !request.info.hasAudio ||
                request.info.audioMimeType == MimeTypes.AUDIO_AAC
            val isFastPath = !hasVisualEdits &&
                request.manualBitrate <= 0 &&
                request.manualHeight <= 0 &&
                request.info.isMp4Compatible &&
                sourceCodecCanRemux &&
                sourceAudioCanRemux

            val cropBounds = calculateCropBounds(
                request.info.displayWidth,
                request.info.displayHeight,
                request.quarterTurns,
                request.straightenDegrees,
                request.crop,
            )
            var outputWidth = cropBounds.widthPx
            var outputHeight = cropBounds.heightPx
            if (request.manualHeight > 0 && request.manualHeight < outputHeight) {
                val scale = request.manualHeight.toFloat() / outputHeight
                outputHeight = request.manualHeight
                outputWidth = (outputWidth * scale).roundToInt()
            }
            outputWidth = (outputWidth - (outputWidth % 2)).coerceAtLeast(2)
            outputHeight = (outputHeight - (outputHeight % 2)).coerceAtLeast(2)

            val sourceAverage = request.info.sourceAverageBitrate
            val sourceVideoBitrate = when {
                request.info.videoBitrate > 0 -> request.info.videoBitrate
                sourceAverage > 0 -> (sourceAverage - request.info.audioBitrate).coerceAtLeast(500_000)
                else -> suggestedBitrate(outputWidth, outputHeight)
            }
            val sourceAudioBitrate = if (request.info.hasAudio) {
                request.info.audioBitrate.takeIf { it > 0 } ?: DEFAULT_AUDIO_BITRATE
            } else {
                0
            }
            val audioBitrate = if (request.muted) 0 else sourceAudioBitrate
            val autoBitrate = if (sourceAverage > 0) {
                min(sourceVideoBitrate, (sourceAverage - sourceAudioBitrate).coerceAtLeast(300_000))
            } else {
                sourceVideoBitrate
            }
            val videoBitrate = if (request.manualBitrate > 0) {
                request.manualBitrate
            } else {
                (autoBitrate * 0.92f).roundToInt().coerceAtLeast(300_000)
            }

            val estimatedBytes = if (isFastPath && request.info.durationUs > 0L) {
                (request.info.fileSize.toDouble() * durationUs / request.info.durationUs).toLong()
            } else {
                val durationSeconds = durationUs / 1_000_000.0
                ((videoBitrate + audioBitrate) * durationSeconds / 8.0 * 1.04).toLong()
            }

            return VideoExportPlan(
                isFastPath = isFastPath,
                hasVisualEdits = hasVisualEdits,
                durationUs = durationUs,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
                videoBitrate = videoBitrate,
                audioBitrate = audioBitrate,
                estimatedBytes = estimatedBytes,
                canOverwrite = request.info.isMp4Compatible,
            )
        }

        fun suggestedBitrate(width: Int, height: Int): Int {
            val pixels = width.toLong() * height
            return when {
                pixels >= 3840L * 2160L -> 40_000_000
                pixels >= 2560L * 1440L -> 20_000_000
                pixels >= 1920L * 1080L -> 10_000_000
                pixels >= 1280L * 720L -> 5_000_000
                else -> 2_500_000
            }
        }

    }
}
