package com.harrix.gallery.activities

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ensureBackgroundThread
import com.harrix.gallery.R
import com.harrix.gallery.databinding.ActivityVideoEditorBinding
import com.harrix.gallery.databinding.DialogVideoExportBinding
import com.harrix.gallery.extensions.ensureWriteAccessForPaths
import com.harrix.gallery.helpers.VideoCropRect
import com.harrix.gallery.helpers.VideoEditSegment
import com.harrix.gallery.helpers.VideoExportPlan
import com.harrix.gallery.helpers.VideoExportRequest
import com.harrix.gallery.helpers.VideoExporter
import com.harrix.gallery.helpers.VideoFileInfo
import com.harrix.gallery.helpers.VideoThumbnailLoader
import com.harrix.gallery.helpers.applyPressScale
import com.harrix.gallery.helpers.calculateCropBounds
import com.harrix.gallery.helpers.editorChipDrawable
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.readVideoFileInfo
import com.harrix.gallery.helpers.rotatedBoundingSize
import com.harrix.gallery.views.TrimTimelineView
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class VideoEditorActivity : SimpleActivity() {

    companion object {
        const val EXTRA_PATH = "video_editor_path"
        const val REQUEST_CODE = 4821
        private const val THUMBNAIL_COUNT = 14
        private const val MIN_SEGMENT_US = 200_000L
        private const val TICK_INTERVAL_MS = 40L
        private const val SCRUB_SEEK_THROTTLE_MS = 70L
        private const val RATIO_FREE = 100
        private const val RATIO_ORIGINAL = 101
        private const val RATIO_1_1 = 102
        private const val RATIO_9_16 = 103
        private const val RATIO_16_9 = 104
        private const val RATIO_4_3 = 105
        private const val RATIO_3_4 = 106
        private const val MENU_SPLIT = 200
        private const val MENU_EXPORT = 201
        private const val MENU_RESET_CROP = 202

        fun launch(activity: Activity, path: String) {
            activity.startActivityForResult(
                Intent(activity, VideoEditorActivity::class.java).putExtra(EXTRA_PATH, path),
                REQUEST_CODE,
            )
        }
    }

    private val binding by viewBinding(ActivityVideoEditorBinding::inflate)
    private lateinit var sourcePath: String
    private var videoInfo: VideoFileInfo? = null
    private var player: ExoPlayer? = null
    private var playerReady = false
    private var playerReleasedForExport = false
    private var pendingSeekUs = 0L
    private var durationUs = 0L
    private var playheadUs = 0L

    private var segments = mutableListOf<VideoEditSegment>()
    private var activeSegmentIndex = 0
    private var quarterTurns = 0
    private var flipHorizontal = false
    private var straightenDegrees = 0f
    private var crop = VideoCropRect()
    private var fixedAspectRatio: Float? = null
    private var ratioLabel = ""
    private var muted = false
    private var playbackSpeed = 1f

    private var isTrimMode = true
    private var isScrubbing = false
    private var scrubWasPlaying = false
    private var isSeekbarDragging = false
    private var lastLoopTime = 0L
    private var lastTrimStartUs = -1L
    private var lastTrimEndUs = -1L

    private val thumbnails = MutableList<Bitmap?>(THUMBNAIL_COUNT) { null }
    private var thumbnailsRequested = false
    private lateinit var thumbnailLoader: VideoThumbnailLoader
    private lateinit var exporter: VideoExporter
    private var isExporting = false
    private var resumeAfterExportUs = 0L
    private var exportDialog: AlertDialog? = null

    private var pendingScrubSeekUs = -1L
    private var scrubSeekScheduled = false
    private val scrubSeekRunnable = Runnable {
        scrubSeekScheduled = false
        val target = pendingScrubSeekUs
        pendingScrubSeekUs = -1L
        if (target >= 0L) {
            seekTo(target, exact = false)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tickRunnable = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    private val exportListener = object : VideoExporter.Listener {
        override fun onProgress(progress: Int) {
            if (progress < 0) {
                binding.editorExportProgress.isIndeterminate = true
                binding.editorExportPercent.text = ""
            } else {
                binding.editorExportProgress.isIndeterminate = false
                binding.editorExportProgress.progress = progress
                binding.editorExportPercent.text = getString(R.string.editor_export_percent, progress)
            }
        }

        override fun onCompleted(outputPath: String) {
            finishExportUi()
            toast(R.string.editor_export_complete)
            setResult(
                Activity.RESULT_OK,
                Intent().putExtra(EXTRA_PATH, outputPath),
            )
            finish()
        }

        override fun onError(message: String, exception: Exception?) {
            finishExportUi()
            toast(message.ifBlank { getString(R.string.editor_export_failed) })
            if (playerReleasedForExport) {
                playerReleasedForExport = false
                setupPlayer(resumeAfterExportUs)
            }
        }

        override fun onCancelled() {
            finishExportUi()
            toast(R.string.editor_export_cancelled)
            if (playerReleasedForExport) {
                playerReleasedForExport = false
                setupPlayer(resumeAfterExportUs)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setResult(Activity.RESULT_CANCELED)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
        insetsController.systemBarsBehavior =
            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.statusBars())
        ViewCompat.setOnApplyWindowInsetsListener(binding.editorContent) { view, insets ->
            val types = WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            val bars = insets.getInsets(types)
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }

        thumbnailLoader = VideoThumbnailLoader(this)
        exporter = VideoExporter(this)
        sourcePath = intent.getStringExtra(EXTRA_PATH)?.removePrefix("file://").orEmpty()
        if (sourcePath.isBlank()) {
            finish()
            return
        }

        setupListeners()
        setupBackHandling()
        applyStudioChrome()
        setEditorMode(trimMode = true)
        updateTopBarState()

        binding.editorLoading.beVisible()
        ensureBackgroundThread {
            val info = readVideoFileInfo(sourcePath)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (info == null) {
                    toast(R.string.editor_video_load_failed)
                    finish()
                    return@runOnUiThread
                }
                videoInfo = info
                binding.editorPreview.setVideoSize(info.displayWidth, info.displayHeight)
                if (info.durationUs > 0L) {
                    durationUs = info.durationUs
                    initializeSegments()
                    startThumbnailLoading()
                }
                setupPlayer(0L)
                refreshEditor()
            }
        }
    }

    private fun applyStudioChrome() {
        val palette = hxPalette()
        val accent = palette.accent
        val accentTint = ColorStateList.valueOf(accent)
        val contrast = accent.getContrastColor()
        binding.editorSave.backgroundTintList = accentTint
        binding.editorSave.setTextColor(contrast)
        binding.editorSpeedChip.backgroundTintList = accentTint
        binding.editorSpeedChip.setTextColor(contrast)
        binding.editorCropSeek.progressTintList = accentTint
        binding.editorCropSeek.thumbTintList = accentTint
        arrayOf(
            binding.editorClose,
            binding.editorRevert,
            binding.editorSave,
            binding.editorPlayPause,
            binding.editorSpeedChip,
            binding.editorTrim,
            binding.editorCrop,
            binding.editorMore,
        ).forEach { it.applyPressScale() }
    }

    private fun setupListeners() {
        binding.editorClose.setOnClickListener { handleClose() }
        binding.editorRevert.setOnClickListener { revertEdits() }
        binding.editorSave.setOnClickListener { openExportDialog() }
        binding.editorPlayPause.setOnClickListener { togglePlayback() }
        binding.editorSpeedChip.setOnClickListener { showSpeedMenu() }
        binding.editorVolume.setOnClickListener { toggleMute() }
        binding.editorTrim.setOnClickListener { setEditorMode(trimMode = true) }
        binding.editorCrop.setOnClickListener { setEditorMode(trimMode = false) }
        binding.editorMore.setOnClickListener { showMoreMenu() }

        binding.editorRotate.setOnClickListener { rotateVideo() }
        binding.editorFlip.setOnClickListener { flipVideo() }
        binding.editorRatio.setOnClickListener { showRatioMenu() }
        binding.editorResetCrop.setOnClickListener { resetCrop() }

        binding.editorStraighten.onValueChanged = { value, finished ->
            straightenDegrees = value
            binding.editorStraightenValue.text = getString(R.string.editor_straighten_value, value.roundToInt())
            binding.editorPreview.setTransform(quarterTurns, flipHorizontal, straightenDegrees)
            if (finished && fixedAspectRatio != null) {
                applyCropForRatio(fixedAspectRatio!!)
            }
            updateTopBarState()
        }

        binding.editorPreview.onCropChanged = { newCrop, _ ->
            crop = newCrop
            updateTopBarState()
        }

        binding.editorTimeline.onScrub = { timeUs, dragging ->
            if (dragging) {
                beginScrub()
                updatePlayhead(timeUs)
                scheduleScrubSeek(timeUs)
            } else {
                updatePlayhead(timeUs)
            }
        }
        binding.editorTimeline.onScrubFinished = { timeUs ->
            cancelScheduledScrubSeek()
            seekTo(timeUs, exact = true)
            endScrub()
        }
        binding.editorTimeline.onTrimChanged = { index, startUs, endUs, finished ->
            activeSegmentIndex = index
            val edge = if (startUs != lastTrimStartUs) startUs else endUs
            lastTrimStartUs = startUs
            lastTrimEndUs = endUs
            if (finished) {
                cancelScheduledScrubSeek()
                beginScrub()
                seekTo(edge, exact = true)
                endScrub()
                refreshTimelineAndSegments()
            } else {
                beginScrub()
                updatePlayhead(edge)
                scheduleScrubSeek(edge)
                updateTopBarState()
            }
        }
        binding.editorTimeline.onSegmentSelected = { index ->
            selectSegment(index, seek = true)
        }
        binding.editorTimeline.onZoomWindowChanged = { startUs, endUs ->
            loadPrecisionThumbnails(startUs, endUs)
        }

        binding.editorCropSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    beginScrub()
                    seekTo(progress * 1000L, exact = false)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeekbarDragging = true
                beginScrub()
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeekbarDragging = false
                seekTo((seekBar?.progress ?: 0) * 1000L, exact = true)
                endScrub()
            }
        })

        binding.editorExportCancel.setOnClickListener {
            if (isExporting) exporter.cancel()
        }
    }

    private fun setupBackHandling() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleClose()
            }
        })
    }

    private fun initializeSegments() {
        if (durationUs <= 0L) return
        segments = mutableListOf(VideoEditSegment(0L, durationUs, 0L, durationUs))
        activeSegmentIndex = 0
        playheadUs = 0L
        lastTrimStartUs = 0L
        lastTrimEndUs = durationUs
        binding.editorTimeline.durationUs = durationUs
        binding.editorTimeline.segments = segments
        binding.editorTimeline.activeSegmentIndex = activeSegmentIndex
        binding.editorCropSeek.max = (durationUs / 1000L).toInt().coerceAtLeast(1)
        refreshTimelineAndSegments()
        updateTimeLabels()
    }

    private fun setupPlayer(startUs: Long) {
        releasePlayer()
        pendingSeekUs = startUs
        binding.editorLoading.beVisible()
        playerReady = false

        val newPlayer = ExoPlayer.Builder(this)
            .setSeekParameters(SeekParameters.EXACT)
            .build()
        player = newPlayer
        newPlayer.setVideoTextureView(binding.editorPreview.videoView)
        newPlayer.setAudioAttributes(
            AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            false,
        )
        newPlayer.volume = if (muted) 0f else 1f
        newPlayer.setPlaybackSpeed(playbackSpeed)
        newPlayer.setMediaItem(MediaItem.fromUri(Uri.fromFile(File(sourcePath))))
        newPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    onPlayerReady()
                } else if (playbackState == Player.STATE_ENDED) {
                    loopToFirstSegment()
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayPauseIcon(isPlaying || newPlayer.playWhenReady)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                binding.editorPreview.setVideoSize(videoSize.width, videoSize.height)
                val current = videoInfo
                if (current != null && (current.displayWidth != videoSize.width || current.displayHeight != videoSize.height)) {
                    videoInfo = current.copy(
                        width = videoSize.width,
                        height = videoSize.height,
                        rotationDegrees = 0,
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                binding.editorLoading.beGone()
                toast(error.message ?: getString(R.string.editor_video_load_failed))
            }
        })
        newPlayer.prepare()
        newPlayer.seekTo(pendingSeekUs / 1000L)
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private fun onPlayerReady() {
        if (playerReady) return
        playerReady = true
        binding.editorLoading.beGone()
        val currentPlayer = player ?: return

        val playerDurationUs = currentPlayer.duration.takeIf { it > 0L }?.times(1000L)
        if (durationUs <= 0L && playerDurationUs != null) {
            durationUs = playerDurationUs
            videoInfo = videoInfo?.copy(durationUs = playerDurationUs)
            initializeSegments()
            startThumbnailLoading()
        }
        if (pendingSeekUs > 0L) {
            currentPlayer.seekTo(pendingSeekUs / 1000L)
            pendingSeekUs = 0L
        }
        updatePlayPauseIcon(currentPlayer.playWhenReady)
        updateTimeLabels()
    }

    private fun releasePlayer() {
        handler.removeCallbacks(tickRunnable)
        player?.let {
            it.setVideoTextureView(null)
            it.release()
        }
        player = null
        playerReady = false
    }

    private fun startThumbnailLoading() {
        if (thumbnailsRequested || durationUs <= 0L) return
        thumbnailsRequested = true
        val info = videoInfo ?: return
        thumbnailLoader.load(sourcePath, durationUs, info.rotationDegrees, THUMBNAIL_COUNT) { index, bitmap ->
            if (isFinishing || isDestroyed) return@load
            if (index in thumbnails.indices) {
                thumbnails[index] = bitmap
                binding.editorTimeline.thumbnails = thumbnails.toList()
            }
        }
    }

    private fun loadPrecisionThumbnails(startUs: Long, endUs: Long) {
        val info = videoInfo ?: return
        if (endUs <= startUs) return
        thumbnailLoader.loadRange(
            sourcePath,
            info.rotationDegrees,
            startUs,
            endUs,
            TrimTimelineView.ZOOM_FRAME_COUNT,
        ) { index, bitmap ->
            if (isFinishing || isDestroyed) return@loadRange
            binding.editorTimeline.setPrecisionThumbnail(startUs, endUs, index, bitmap)
        }
    }

    private fun scheduleScrubSeek(timeUs: Long) {
        pendingScrubSeekUs = timeUs
        if (!scrubSeekScheduled) {
            scrubSeekScheduled = true
            handler.postDelayed(scrubSeekRunnable, SCRUB_SEEK_THROTTLE_MS)
        }
    }

    private fun cancelScheduledScrubSeek() {
        handler.removeCallbacks(scrubSeekRunnable)
        scrubSeekScheduled = false
        pendingScrubSeekUs = -1L
    }

    private fun tick() {
        val currentPlayer = player
        if (currentPlayer != null && playerReady) {
            if (!isScrubbing && !isSeekbarDragging) {
                val positionUs = currentPlayer.currentPosition * 1000L
                if (isTrimMode && currentPlayer.playWhenReady && !isExporting) {
                    val active = segments.getOrNull(activeSegmentIndex)
                    if (active != null && !active.isDeleted &&
                        positionUs >= active.trimEndUs - 15_000L &&
                        System.currentTimeMillis() - lastLoopTime > 250L
                    ) {
                        lastLoopTime = System.currentTimeMillis()
                        advanceToNextSegment()
                    }
                }
                updatePlayhead(positionUs.coerceIn(0L, durationUs))
            }
        }
        updateTimeLabels()
    }

    private fun advanceToNextSegment() {
        val nextIndex = segments.indices.firstOrNull {
            it > activeSegmentIndex && segments[it].isKept
        }
        if (nextIndex != null) {
            selectSegment(nextIndex, seek = true, keepPlaying = true)
        } else {
            loopToFirstSegment()
        }
    }

    private fun loopToFirstSegment() {
        val first = segments.indexOfFirst { it.isKept }
        if (first < 0) return
        selectSegment(first, seek = true, keepPlaying = player?.playWhenReady == true)
    }

    private fun selectSegment(index: Int, seek: Boolean, keepPlaying: Boolean = false) {
        if (index !in segments.indices) return
        activeSegmentIndex = index
        binding.editorTimeline.activeSegmentIndex = index
        if (seek) {
            val segment = segments[index]
            val target = if (segment.isDeleted) segment.splitStartUs else segment.trimStartUs
            val wasPlaying = keepPlaying || player?.playWhenReady == true
            seekTo(target, exact = true)
            if (wasPlaying) {
                player?.playWhenReady = true
            } else if (!keepPlaying) {
                player?.playWhenReady = false
            }
        }
        updateSegmentRow()
        updatePlayPauseIcon(player?.playWhenReady == true)
    }

    private fun togglePlayback() {
        val currentPlayer = player ?: return
        if (!playerReady) return
        if (currentPlayer.playWhenReady) {
            currentPlayer.playWhenReady = false
            updatePlayPauseIcon(false)
            return
        }
        if (isTrimMode) {
            val active = segments.getOrNull(activeSegmentIndex)
            if (active != null) {
                if (playheadUs < active.trimStartUs || playheadUs >= active.trimEndUs - 30_000L) {
                    seekTo(active.trimStartUs, exact = true)
                }
            }
        } else if (playheadUs >= durationUs - 30_000L) {
            seekTo(0L, exact = true)
        }
        currentPlayer.playWhenReady = true
        updatePlayPauseIcon(true)
    }

    private fun beginScrub() {
        if (isScrubbing) return
        isScrubbing = true
        scrubWasPlaying = player?.playWhenReady == true
        if (scrubWasPlaying) player?.playWhenReady = false
        player?.setSeekParameters(SeekParameters.CLOSEST_SYNC)
    }

    private fun endScrub() {
        if (!isScrubbing) return
        isScrubbing = false
        player?.setSeekParameters(SeekParameters.EXACT)
        if (scrubWasPlaying) {
            player?.playWhenReady = true
            scrubWasPlaying = false
        }
    }

    private fun seekTo(timeUs: Long, exact: Boolean) {
        val currentPlayer = player ?: run {
            pendingSeekUs = timeUs
            updatePlayhead(timeUs)
            return
        }
        currentPlayer.setSeekParameters(if (exact) SeekParameters.EXACT else SeekParameters.CLOSEST_SYNC)
        currentPlayer.seekTo(timeUs.coerceIn(0L, durationUs) / 1000L)
        updatePlayhead(timeUs)
    }

    private fun updatePlayhead(timeUs: Long) {
        playheadUs = timeUs.coerceIn(0L, durationUs)
        binding.editorTimeline.playheadUs = playheadUs
        if (isTrimMode.not() && !isSeekbarDragging) {
            binding.editorCropSeek.progress = (playheadUs / 1000L).toInt()
        }
        updateTimeLabels()
    }

    private fun updateTimeLabels() {
        binding.editorTime.text = "${formatDuration(playheadUs)} / ${formatDuration(durationUs)}"
        if (!isSeekbarDragging) {
            binding.editorCropSeek.progress = (playheadUs / 1000L).toInt()
        }
    }

    private fun updatePlayPauseIcon(isPlaying: Boolean) {
        binding.editorPlayPause.setImageResource(if (isPlaying) R.drawable.ic_video_pause else R.drawable.ic_video_play)
        binding.editorPlayPause.contentDescription =
            getString(if (isPlaying) R.string.editor_pause else R.string.editor_play)
    }

    private fun setEditorMode(trimMode: Boolean) {
        isTrimMode = trimMode
        binding.editorTrimSection.beVisibleIf(trimMode)
        binding.editorCropSection.beVisibleIf(!trimMode)
        binding.editorSpeedChip.beVisibleIf(trimMode)
        binding.editorCropSeek.beVisibleIf(!trimMode)
        binding.editorPreview.setCropMode(!trimMode)
        binding.editorTimeline.activeSegmentIndex = activeSegmentIndex
        binding.editorPreview.setTransform(quarterTurns, flipHorizontal, straightenDegrees)
        binding.editorPreview.setCrop(crop)
        binding.editorPreview.setFixedAspectRatio(fixedAspectRatio)
        updateToolbarColors()
        if (!trimMode) {
            binding.editorCropSeek.max = (durationUs / 1000L).toInt().coerceAtLeast(1)
            binding.editorCropSeek.progress = (playheadUs / 1000L).toInt()
        }
        updateTopBarState()
    }

    private fun updateToolbarColors() {
        val palette = hxPalette()
        val accent = palette.accent
        val white = ContextCompat.getColor(this, R.color.video_editor_text)
        binding.editorSave.backgroundTintList = ColorStateList.valueOf(accent)
        binding.editorSave.setTextColor(accent.getContrastColor())
        binding.editorSpeedChip.backgroundTintList = ColorStateList.valueOf(accent)
        binding.editorSpeedChip.setTextColor(accent.getContrastColor())
        binding.editorTrim.imageTintList = ColorStateList.valueOf(if (isTrimMode) accent else white)
        binding.editorCrop.imageTintList = ColorStateList.valueOf(if (!isTrimMode) accent else white)
        binding.editorVolume.imageTintList = ColorStateList.valueOf(if (muted) accent else white)
        binding.editorVolume.setImageResource(
            if (muted) R.drawable.ic_video_volume_off else R.drawable.ic_video_volume_on,
        )
        binding.editorVolume.contentDescription =
            getString(if (muted) R.string.editor_unmute else R.string.editor_mute)
    }

    private fun updateTopBarState() {
        val dirty = hasChanges()
        binding.editorSave.alpha = if (dirty) 1f else 0.35f
        binding.editorRevert.alpha = if (dirty) 1f else 0.35f
        binding.editorSave.isEnabled = videoInfo != null
        binding.editorRevert.isEnabled = dirty
    }

    private fun updateSegmentRow() {
        val row = binding.editorSegmentRow
        row.removeAllViews()
        if (!isTrimMode || segments.isEmpty()) {
            binding.editorSegmentScroll.beGone()
            return
        }
        binding.editorSegmentScroll.beVisible()
        val palette = hxPalette()
        val density = resources.displayMetrics.density
        val white = ContextCompat.getColor(this, R.color.video_editor_text)
        val accent = palette.accent
        val onAccent = accent.getContrastColor()
        val selectedBg = palette.editorChipDrawable(selected = true, density = density, radiusDp = 18f)
        val chipBg = palette.editorChipDrawable(selected = false, density = density, radiusDp = 18f)

        segments.forEachIndexed { index, segment ->
            val chip = TextView(this).apply {
                text = (index + 1).toString()
                gravity = android.view.Gravity.CENTER
                textSize = 12f
                setTextColor(if (index == activeSegmentIndex) onAccent else white)
                background = if (index == activeSegmentIndex) selectedBg else chipBg
                alpha = if (segment.isDeleted) 0.45f else 1f
                minWidth = (48 * density).toInt()
                minHeight = (48 * density).toInt()
                setPadding(
                    (14 * density).toInt(),
                    0,
                    (14 * density).toInt(),
                    0,
                )
                setOnClickListener {
                    if (segment.isDeleted) {
                        segment.isDeleted = false
                        toast(R.string.editor_segment_restored)
                    }
                    selectSegment(index, seek = true)
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * density).toInt(),
            ).apply { marginEnd = (8 * density).toInt() }
            row.addView(chip, params)
        }

        val splitButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_video_add_split)
            imageTintList = ColorStateList.valueOf(white)
            background = palette.editorChipDrawable(selected = false, density = density, radiusDp = 18f)
            contentDescription = getString(R.string.editor_split)
            setPadding(12, 12, 12, 12)
            setOnClickListener { splitAtPlayhead() }
        }
        row.addView(
            splitButton,
            LinearLayout.LayoutParams(
                (48 * density).toInt(),
                (48 * density).toInt(),
            ).apply { marginEnd = (8 * density).toInt() },
        )

        val deleteButton = ImageButton(this).apply {
            setImageResource(R.drawable.ic_video_delete)
            imageTintList = ColorStateList.valueOf(if (segments.size > 1) white else accent.withAlpha(0.4f))
            background = palette.editorChipDrawable(selected = false, density = density, radiusDp = 18f)
            contentDescription = getString(R.string.editor_delete_segment)
            setPadding(12, 12, 12, 12)
            isEnabled = segments.size > 1
            setOnClickListener { deleteActiveSegment() }
        }
        row.addView(
            deleteButton,
            LinearLayout.LayoutParams(
                (48 * density).toInt(),
                (48 * density).toInt(),
            ),
        )
    }

    private fun splitAtPlayhead() {
        if (!isTrimMode) setEditorMode(trimMode = true)
        val segment = segments.getOrNull(activeSegmentIndex) ?: return
        if (segment.isDeleted) {
            toast(R.string.editor_keep_one_segment)
            return
        }
        if (playheadUs <= segment.trimStartUs + MIN_SEGMENT_US ||
            playheadUs >= segment.trimEndUs - MIN_SEGMENT_US
        ) {
            toast(R.string.editor_cannot_split_here)
            return
        }
        val splitUs = playheadUs
        val left = VideoEditSegment(
            splitStartUs = segment.splitStartUs,
            splitEndUs = splitUs,
            trimStartUs = segment.trimStartUs,
            trimEndUs = splitUs,
        )
        val right = VideoEditSegment(
            splitStartUs = splitUs,
            splitEndUs = segment.splitEndUs,
            trimStartUs = splitUs,
            trimEndUs = segment.trimEndUs,
        )
        segments[activeSegmentIndex] = left
        segments.add(activeSegmentIndex + 1, right)
        activeSegmentIndex += 1
        binding.editorTimeline.segments = segments
        binding.editorTimeline.activeSegmentIndex = activeSegmentIndex
        refreshTimelineAndSegments()
        seekTo(splitUs, exact = true)
        updateTopBarState()
    }

    private fun deleteActiveSegment() {
        if (segments.size <= 1) {
            toast(R.string.editor_keep_one_segment)
            return
        }
        val segment = segments.getOrNull(activeSegmentIndex) ?: return
        if (segment.isDeleted) {
            segment.isDeleted = false
            toast(R.string.editor_segment_restored)
            refreshTimelineAndSegments()
            updateTopBarState()
            return
        }
        segment.isDeleted = true
        val next = segments.indices.firstOrNull {
            it != activeSegmentIndex && segments[it].isKept
        }
        if (next == null) {
            segment.isDeleted = false
            toast(R.string.editor_keep_one_segment)
            return
        }
        activeSegmentIndex = next
        binding.editorTimeline.activeSegmentIndex = next
        refreshTimelineAndSegments()
        selectSegment(next, seek = true)
        updateTopBarState()
    }

    private fun refreshTimelineAndSegments() {
        binding.editorTimeline.durationUs = durationUs.coerceAtLeast(1L)
        binding.editorTimeline.segments = segments
        binding.editorTimeline.activeSegmentIndex = activeSegmentIndex
        binding.editorTimeline.playheadUs = playheadUs
        binding.editorTimeline.thumbnails = thumbnails.toList()
        updateSegmentRow()
        updateTopBarState()
    }

    private fun refreshEditor() {
        binding.editorTimeline.durationUs = durationUs.coerceAtLeast(1L)
        binding.editorTimeline.segments = segments
        binding.editorTimeline.activeSegmentIndex = activeSegmentIndex
        binding.editorTimeline.playheadUs = playheadUs
        binding.editorTimeline.thumbnails = thumbnails.toList()
        binding.editorPreview.setVideoSize(
            videoInfo?.displayWidth ?: binding.editorPreview.width,
            videoInfo?.displayHeight ?: binding.editorPreview.height,
        )
        binding.editorPreview.setTransform(quarterTurns, flipHorizontal, straightenDegrees)
        binding.editorPreview.setCrop(crop)
        binding.editorPreview.setFixedAspectRatio(fixedAspectRatio)
        binding.editorPreview.setCropMode(!isTrimMode)
        binding.editorCropSeek.max = (durationUs / 1000L).toInt().coerceAtLeast(1)
        binding.editorStraighten.valueDegrees = straightenDegrees
        binding.editorStraightenValue.text =
            getString(R.string.editor_straighten_value, straightenDegrees.roundToInt())
        binding.editorSpeedChip.text = getString(R.string.editor_speed_value, formatSpeed(playbackSpeed))
        ratioLabel = ratioLabel.ifBlank { getString(R.string.free_aspect_ratio) }
        binding.editorRatio.text = ratioLabel
        updateToolbarColors()
        updateSegmentRow()
        updateTimeLabels()
        updateTopBarState()
    }

    private fun rotateVideo() {
        quarterTurns = (quarterTurns + 1) % 4
        crop.rotateClockwise()
        if (fixedAspectRatio != null) {
            applyCropForRatio(fixedAspectRatio!!)
        }
        binding.editorPreview.setTransform(quarterTurns, flipHorizontal, straightenDegrees)
        binding.editorPreview.setCrop(crop)
        updateTopBarState()
    }

    private fun flipVideo() {
        flipHorizontal = !flipHorizontal
        crop.flipHorizontally()
        binding.editorPreview.setTransform(quarterTurns, flipHorizontal, straightenDegrees)
        binding.editorPreview.setCrop(crop)
        updateTopBarState()
    }

    private fun resetCrop() {
        if (fixedAspectRatio != null) {
            applyCropForRatio(fixedAspectRatio!!)
        } else {
            crop.setFull()
            binding.editorPreview.setCrop(crop)
        }
        updateTopBarState()
    }

    private fun createPopup(anchor: View): PopupMenu {
        return PopupMenu(ContextThemeWrapper(this, R.style.VideoEditorDialogTheme), anchor)
    }

    private fun showRatioMenu() {
        val popup = createPopup(binding.editorRatio)
        popup.menu.add(0, RATIO_FREE, 0, getString(R.string.free_aspect_ratio))
        popup.menu.add(0, RATIO_ORIGINAL, 1, getString(R.string.editor_ratio_original))
        popup.menu.add(0, RATIO_1_1, 2, "1:1")
        popup.menu.add(0, RATIO_9_16, 3, "9:16")
        popup.menu.add(0, RATIO_16_9, 4, "16:9")
        popup.menu.add(0, RATIO_4_3, 5, "4:3")
        popup.menu.add(0, RATIO_3_4, 6, "3:4")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                RATIO_FREE -> {
                    fixedAspectRatio = null
                    ratioLabel = getString(R.string.free_aspect_ratio)
                    binding.editorRatio.text = ratioLabel
                    binding.editorPreview.setFixedAspectRatio(null)
                }
                RATIO_ORIGINAL -> {
                    fixedAspectRatio = null
                    ratioLabel = getString(R.string.editor_ratio_original)
                    binding.editorRatio.text = ratioLabel
                    binding.editorPreview.setFixedAspectRatio(null)
                    resetCrop()
                }
                else -> {
                    val ratio = when (item.itemId) {
                        RATIO_1_1 -> 1f
                        RATIO_9_16 -> 9f / 16f
                        RATIO_16_9 -> 16f / 9f
                        RATIO_4_3 -> 4f / 3f
                        else -> 3f / 4f
                    }
                    fixedAspectRatio = ratio
                    ratioLabel = item.title.toString()
                    binding.editorRatio.text = ratioLabel
                    binding.editorPreview.setFixedAspectRatio(ratio)
                    applyCropForRatio(ratio)
                }
            }
            updateTopBarState()
            true
        }
        popup.show()
    }

    private fun applyCropForRatio(ratio: Float) {
        val info = videoInfo ?: return
        val totalRotation = quarterTurns * 90f + straightenDegrees
        val (width, height) = rotatedBoundingSize(info.displayWidth, info.displayHeight, totalRotation)
        val boundingAspect = width / height
        if (boundingAspect > ratio) {
            val cropWidth = ratio / boundingAspect
            crop.left = (1f - cropWidth) / 2f
            crop.right = 1f - crop.left
            crop.top = 0f
            crop.bottom = 1f
        } else {
            val cropHeight = boundingAspect / ratio
            crop.top = (1f - cropHeight) / 2f
            crop.bottom = 1f - crop.top
            crop.left = 0f
            crop.right = 1f
        }
        binding.editorPreview.setCrop(crop)
    }

    private fun showSpeedMenu() {
        val popup = createPopup(binding.editorSpeedChip)
        val speeds = listOf(0.5f, 1f, 1.5f, 2f)
        speeds.forEachIndexed { index, speed ->
            popup.menu.add(0, index + 1, index, "${formatSpeed(speed)}x")
        }
        popup.setOnMenuItemClickListener { item ->
            playbackSpeed = speeds[(item.itemId - 1).coerceIn(speeds.indices)]
            binding.editorSpeedChip.text = getString(R.string.editor_speed_value, formatSpeed(playbackSpeed))
            player?.setPlaybackSpeed(playbackSpeed)
            true
        }
        popup.show()
    }

    private fun showMoreMenu() {
        val popup = createPopup(binding.editorMore)
        popup.menu.add(0, MENU_SPLIT, 0, getString(R.string.editor_split))
        popup.menu.add(0, MENU_EXPORT, 1, getString(R.string.editor_export_settings))
        popup.menu.add(0, MENU_RESET_CROP, 2, getString(R.string.editor_reset_crop))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_SPLIT -> {
                    setEditorMode(trimMode = true)
                    splitAtPlayhead()
                }
                MENU_EXPORT -> openExportDialog()
                MENU_RESET_CROP -> resetCrop()
            }
            true
        }
        popup.show()
    }

    private fun toggleMute() {
        muted = !muted
        player?.volume = if (muted) 0f else 1f
        updateToolbarColors()
        updateTopBarState()
    }

    private fun revertEdits() {
        quarterTurns = 0
        flipHorizontal = false
        straightenDegrees = 0f
        crop = VideoCropRect()
        fixedAspectRatio = null
        ratioLabel = getString(R.string.free_aspect_ratio)
        muted = false
        playbackSpeed = 1f
        activeSegmentIndex = 0
        lastTrimStartUs = 0L
        lastTrimEndUs = durationUs
        segments = mutableListOf(VideoEditSegment(0L, durationUs, 0L, durationUs))
        player?.volume = 1f
        player?.setPlaybackSpeed(playbackSpeed)
        setEditorMode(trimMode = true)
        seekTo(0L, exact = true)
        refreshEditor()
        toast(R.string.editor_revert_done)
    }

    private fun hasChanges(): Boolean {
        if (quarterTurns != 0 || flipHorizontal || abs(straightenDegrees) > 0.01f || !crop.isFull || muted) {
            return true
        }
        if (segments.isEmpty()) return false
        return segments.any { segment ->
            segment.isDeleted ||
                segment.trimStartUs > segment.splitStartUs + 1_000L ||
                segment.trimEndUs < segment.splitEndUs - 1_000L
        }
    }

    private fun openExportDialog() {
        if (isExporting) {
            toast(R.string.editor_export_in_progress)
            return
        }
        if (exportDialog != null) return
        val info = videoInfo ?: return
        if (segments.none { it.isKept }) {
            toast(R.string.editor_keep_one_segment)
            return
        }
        if (!hasChanges()) {
            toast(R.string.editor_no_changes)
            return
        }
        player?.playWhenReady = false
        updatePlayPauseIcon(false)

        val dialogBinding = DialogVideoExportBinding.inflate(layoutInflater)
        val exportPalette = hxPalette()
        val exportAccent = exportPalette.accent
        val exportAccentTint = ColorStateList.valueOf(exportAccent)
        dialogBinding.exportSummaryMode.setTextColor(exportAccent)
        dialogBinding.exportStart.setTextColor(exportAccent)
        listOf(
            dialogBinding.exportDestinationCopy,
            dialogBinding.exportDestinationOverwrite,
            dialogBinding.exportQualityAuto,
            dialogBinding.exportQualityManual,
        ).forEach { it.buttonTintList = exportAccentTint }
        dialogBinding.exportBitrateSeek.progressTintList = exportAccentTint
        dialogBinding.exportBitrateSeek.thumbTintList = exportAccentTint
        val initialRequest = buildExportRequest(0, 0)
        var selectedHeight = 0
        var currentPlan: VideoExportPlan = VideoExporter.createExportPlan(initialRequest)

        val dialog = AlertDialog.Builder(ContextThemeWrapper(this, R.style.VideoEditorDialogTheme))
            .setView(dialogBinding.root)
            .create()
        exportDialog = dialog

        dialogBinding.exportSummary.text = File(sourcePath).name
        dialogBinding.exportDestinationOverwrite.isEnabled = currentPlan.canOverwrite
        dialogBinding.exportDestinationOverwrite.alpha = if (currentPlan.canOverwrite) 1f else 0.4f

        fun updateDestinationNote() {
            val overwrite = dialogBinding.exportDestinationOverwrite.isChecked
            dialogBinding.exportDestinationNote.text = when {
                overwrite && currentPlan.canOverwrite -> getString(R.string.editor_overwrite_note)
                overwrite -> getString(R.string.editor_overwrite_unsupported)
                else -> getString(R.string.editor_copy_note)
            }
        }

        fun currentManualBitrate(): Int {
            return if (dialogBinding.exportQualityManual.isChecked) {
                max(1, dialogBinding.exportBitrateSeek.progress) * 500_000
            } else {
                0
            }
        }

        fun currentManualHeight(): Int {
            return if (dialogBinding.exportQualityManual.isChecked) selectedHeight else 0
        }

        fun updateSummary() {
            val request = buildExportRequest(currentManualBitrate(), currentManualHeight())
            currentPlan = VideoExporter.createExportPlan(request)
            dialogBinding.exportSummaryDuration.text = getString(
                R.string.editor_duration_label,
                formatDuration(currentPlan.durationUs),
            )
            dialogBinding.exportSummaryResolution.text = getString(
                R.string.editor_output_resolution,
                currentPlan.outputWidth,
                currentPlan.outputHeight,
            )
            dialogBinding.exportSummarySize.text = getString(
                R.string.editor_estimated_size,
                currentPlan.estimatedBytes.formatSize(),
            )
            dialogBinding.exportSummaryMode.text = getString(
                if (currentPlan.isFastPath) R.string.editor_fast_badge else R.string.editor_reencode_badge,
            )
            dialogBinding.exportQualityNote.text = getString(
                if (currentPlan.isFastPath) R.string.editor_fast_export_note else R.string.editor_reencode_note,
            )
            updateDestinationNote()
        }

        fun updateResolutionChips() {
            val row = dialogBinding.exportResolutionRow
            row.removeAllViews()
            val density = resources.displayMetrics.density
            val onExportAccent = exportAccent.getContrastColor()
            val heights = mutableListOf(0)
            listOf(2160, 1440, 1080, 720, 480, 360).forEach { height ->
                if (height <= currentPlan.outputHeight) heights.add(height)
            }
            heights.forEach { height ->
                val selected = height == selectedHeight
                val chip = TextView(this).apply {
                    text = if (height == 0) getString(R.string.editor_resolution_original) else "${height}p"
                    textSize = 12f
                    gravity = android.view.Gravity.CENTER
                    setTextColor(if (selected) onExportAccent else Color.WHITE)
                    background = exportPalette.editorChipDrawable(
                        selected = selected,
                        density = density,
                        radiusDp = 999f,
                    )
                    setPadding(
                        (14 * density).toInt(),
                        0,
                        (14 * density).toInt(),
                        0,
                    )
                    setOnClickListener {
                        selectedHeight = height
                        updateResolutionChips()
                        updateSummary()
                    }
                }
                row.addView(
                    chip,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        (48 * density).toInt(),
                    ).apply { marginEnd = (8 * density).toInt() },
                )
            }
        }

        val maxMbps = max(10, ((info.videoBitrate.takeIf { it > 0 } ?: 10_000_000) / 1_000_000f + 6).roundToInt())
            .coerceAtMost(80)
        val initialMbps = (currentPlan.videoBitrate / 1_000_000f).coerceIn(0.5f, maxMbps.toFloat())
        dialogBinding.exportBitrateSeek.max = maxMbps * 2
        dialogBinding.exportBitrateSeek.progress = (initialMbps * 2).roundToInt().coerceIn(1, maxMbps * 2)
        dialogBinding.exportBitrateValue.text = getString(
            R.string.editor_bitrate,
            String.format(Locale.US, "%.1f", dialogBinding.exportBitrateSeek.progress / 2f),
        )

        dialogBinding.exportBitrateSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = max(1, progress)
                dialogBinding.exportBitrateValue.text = getString(
                    R.string.editor_bitrate,
                    String.format(Locale.US, "%.1f", value / 2f),
                )
                if (fromUser) updateSummary()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        dialogBinding.exportDestinationGroup.setOnCheckedChangeListener { _, _ -> updateDestinationNote() }
        dialogBinding.exportQualityGroup.setOnCheckedChangeListener { _, _ ->
            val manual = dialogBinding.exportQualityManual.isChecked
            dialogBinding.exportManualSection.beVisibleIf(manual)
            updateSummary()
        }
        dialogBinding.exportCancel.setOnClickListener { dialog.dismiss() }
        dialogBinding.exportStart.setOnClickListener {
            val overwrite = dialogBinding.exportDestinationOverwrite.isChecked
            if (overwrite && !currentPlan.canOverwrite) {
                toast(R.string.editor_overwrite_unsupported)
                return@setOnClickListener
            }
            val manualBitrate = currentManualBitrate()
            val manualHeight = currentManualHeight()
            dialog.dismiss()
            startExport(manualBitrate, manualHeight, overwrite)
        }

        updateResolutionChips()
        updateSummary()
        dialog.setOnDismissListener { exportDialog = null }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.92f).toInt(),
            FrameLayout.LayoutParams.WRAP_CONTENT,
        )
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setDimAmount(0.7f)
    }

    private fun buildExportRequest(manualBitrate: Int, manualHeight: Int): VideoExportRequest {
        return VideoExportRequest(
            info = requireNotNull(videoInfo),
            segments = segments.map { it.copy() },
            quarterTurns = quarterTurns,
            flipHorizontal = flipHorizontal,
            straightenDegrees = straightenDegrees,
            crop = crop.copy(),
            muted = muted,
            manualBitrate = manualBitrate,
            manualHeight = manualHeight,
        )
    }

    private fun startExport(manualBitrate: Int, manualHeight: Int, overwrite: Boolean) {
        if (isExporting) return
        val info = videoInfo ?: return
        val request = buildExportRequest(manualBitrate, manualHeight)
        val plan = VideoExporter.createExportPlan(request)
        if (overwrite && !plan.canOverwrite) {
            toast(R.string.editor_overwrite_unsupported)
            return
        }
        val parentPath = File(sourcePath).parent.orEmpty()
        val destination = if (overwrite) sourcePath else buildCopyPath()

        ensureWriteAccessForPaths(listOf(parentPath)) { granted ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (!granted) {
                    toast(R.string.editor_export_failed)
                    return@runOnUiThread
                }
                resumeAfterExportUs = playheadUs
                if (overwrite) {
                    playerReleasedForExport = true
                    releasePlayer()
                }
                isExporting = true
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                showExportOverlay()
                exporter.start(request, destination, overwrite, exportListener)
            }
        }
    }

    private fun buildCopyPath(): String {
        val source = File(sourcePath)
        val parent = source.parent ?: filesDir.absolutePath
        val name = source.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        var candidate = File(parent, "${base}_edited.mp4")
        var index = 2
        while (candidate.exists()) {
            candidate = File(parent, "${base}_edited_$index.mp4")
            index++
        }
        return candidate.absolutePath
    }

    private fun showExportOverlay() {
        binding.editorExportProgress.isIndeterminate = true
        binding.editorExportProgress.progress = 0
        binding.editorExportPercent.text = ""
        binding.editorExportOverlay.beVisible()
        binding.editorExportCancel.isEnabled = true
    }

    private fun finishExportUi() {
        isExporting = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding.editorExportOverlay.beGone()
        binding.editorExportProgress.isIndeterminate = false
        binding.editorExportProgress.progress = 0
    }

    private fun handleClose() {
        if (isExporting) {
            toast(R.string.editor_export_in_progress)
            return
        }
        if (!hasChanges()) {
            finish()
            return
        }
        AlertDialog.Builder(ContextThemeWrapper(this, R.style.VideoEditorDialogTheme))
            .setTitle(R.string.editor_discard_title)
            .setMessage(R.string.editor_discard_message)
            .setPositiveButton(R.string.editor_discard) { _, _ -> finish() }
            .setNegativeButton(R.string.editor_cancel, null)
            .show()
    }

    override fun onPause() {
        super.onPause()
        if (!isExporting) {
            player?.playWhenReady = false
            updatePlayPauseIcon(false)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cancelScheduledScrubSeek()
        handler.removeCallbacksAndMessages(null)
        if (::thumbnailLoader.isInitialized) {
            thumbnailLoader.shutdown()
        }
        if (::exporter.isInitialized) {
            exporter.release()
        }
        releasePlayer()
        exportDialog?.dismiss()
        exportDialog = null
    }

    private fun formatDuration(durationUs: Long): String {
        val totalSeconds = (durationUs / 1_000_000L).coerceAtLeast(0L)
        val seconds = totalSeconds % 60L
        val minutes = (totalSeconds / 60L) % 60L
        val hours = totalSeconds / 3600L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun formatSpeed(speed: Float): String {
        return if (speed == speed.toInt().toFloat()) {
            speed.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", speed)
        }
    }

}

private fun Int.withAlpha(alpha: Float): Int {
    return Color.argb(
        (alpha * 255).toInt(),
        Color.red(this),
        Color.green(this),
        Color.blue(this),
    )
}
