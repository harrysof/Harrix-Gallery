@file:androidx.annotation.OptIn(markerClass = [UnstableApi::class])

package com.harrix.gallery.activities

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.bumptech.glide.Glide
import com.google.android.material.appbar.AppBarLayout
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.fadeOut
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.getDataColumn
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFilenameFromUri
import org.fossify.commons.extensions.handleDeletePasswordProtection
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.updateBrightness
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.REAL_FILE_PATH
import org.fossify.commons.models.FileDirItem
import com.harrix.gallery.R
import com.harrix.gallery.databinding.ActivityVideoPlayerBinding
import com.harrix.gallery.dialogs.DeleteWithRememberDialog
import com.harrix.gallery.extensions.config
import com.harrix.gallery.extensions.fixDateTaken
import com.harrix.gallery.extensions.getActionBarHeight
import com.harrix.gallery.extensions.getFormattedDuration
import com.harrix.gallery.extensions.getFriendlyMessage
import com.harrix.gallery.extensions.handleMediaManagementPrompt
import com.harrix.gallery.extensions.hideSystemUI
import com.harrix.gallery.extensions.launchSettings
import com.harrix.gallery.extensions.movePathsInRecycleBin
import com.harrix.gallery.extensions.openEditor
import com.harrix.gallery.extensions.openPath
import com.harrix.gallery.extensions.shareMediumPath
import com.harrix.gallery.extensions.showSystemUI
import com.harrix.gallery.extensions.tryCopyMoveFilesTo
import com.harrix.gallery.extensions.tryDeleteFileDirItem
import com.harrix.gallery.extensions.updateFavoritePaths
import com.harrix.gallery.fragments.PlaybackSpeedFragment
import com.harrix.gallery.helpers.DRAG_THRESHOLD
import com.harrix.gallery.helpers.FAST_FORWARD_VIDEO_MS
import com.harrix.gallery.helpers.GO_TO_NEXT_ITEM
import com.harrix.gallery.helpers.GO_TO_PREV_ITEM
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.helpers.MAX_CLOSE_DOWN_GESTURE_DURATION
import com.harrix.gallery.helpers.ROTATE_BY_ASPECT_RATIO
import com.harrix.gallery.helpers.ROTATE_BY_DEVICE_ROTATION
import com.harrix.gallery.helpers.ROTATE_BY_SYSTEM_SETTING
import com.harrix.gallery.helpers.ScrubSeekQueue
import com.harrix.gallery.helpers.SHOW_NEXT_ITEM
import com.harrix.gallery.helpers.SHOW_PREV_ITEM
import com.harrix.gallery.helpers.VideoGestureCallbacks
import com.harrix.gallery.helpers.VideoGestureHelper
import com.harrix.gallery.helpers.VideoScrubBubble
import com.harrix.gallery.helpers.VideoScreenshot
import com.harrix.gallery.helpers.VideoViewport
import com.harrix.gallery.helpers.VideoViewportGestures
import com.harrix.gallery.interfaces.PlaybackSpeedListener
import java.io.File
import kotlin.math.max
import kotlin.math.min

open class VideoPlayerActivity : BaseViewerActivity(), SeekBar.OnSeekBarChangeListener,
    TextureView.SurfaceTextureListener, PlaybackSpeedListener {
    companion object {
        private const val UPDATE_INTERVAL_MS = 250L
        private const val TOUCH_SLOP_DIVIDER = 3
        private const val AUTO_HIDE_CONTROLS_DELAY_MS = 3000L
    }

    private var mControlsVisible = false
    private var mIsPlaying = false
    private var mWasVideoStarted = false
    private var mIsDragged = false
    private var mIsOrientationLocked = false
    private var mIsResumed = false
    private var mHasAudio = true
    private var mScreenWidth = 0
    private var mCurrTime = 0L
    private var mDuration = 0L
    private var mDragThreshold = 0f
    private var mTouchDownX = 0f
    private var mTouchDownY = 0f
    private var mTouchDownTime = 0L
    private var mProgressAtDown = 0L
    private var mCloseDownThreshold = 100f

    private var mUri: Uri? = null
    private var mFilePath = ""
    private var mExoPlayer: ExoPlayer? = null
    private var mVideoSurface: Surface? = null
    private var mTimerHandler = Handler()
    private var mProgressTimerRunning = false
    private val mControlsHandler = Handler(Looper.getMainLooper())

    private var mIgnoreCloseDown = false
    private var mTouchSlop = 0
    private var mOriginalBrightness: Float? = null
    private lateinit var mPlaybackSpeedPill: TextView
    private lateinit var videoGestureHelper: VideoGestureHelper
    private lateinit var mGestureDetector: GestureDetector
    private lateinit var mViewport: VideoViewport
    private lateinit var mViewportGestures: VideoViewportGestures

    private var mScrubWasPlaying = false
    private var mSeekGestureActive = false
    private val mScrubQueue = ScrubSeekQueue(Handler(Looper.getMainLooper())) { position ->
        mExoPlayer?.seekTo(position)
    }

    private val mProgressTimerRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) {
                mProgressTimerRunning = false
                return
            }
            val player = mExoPlayer
            if (player != null && !mIsDragged && mIsPlaying) {
                mCurrTime = player.currentPosition
                binding.videoSeekbar.progress = mCurrTime.toInt()
                updateTimeText()
            }
            mTimerHandler.postDelayed(this, UPDATE_INTERVAL_MS)
        }
    }

    private val mHideControlsRunnable = Runnable {
        if (mIsPlaying && mControlsVisible && !mIsDragged) {
            hideControls()
        }
    }

    private val binding by viewBinding(ActivityVideoPlayerBinding::inflate)

    override val contentHolder: View
        get() = binding.videoPlayerHolder

    override val appBarLayout: AppBarLayout
        get() = binding.videoAppbar

    public override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        mPlaybackSpeedPill = binding.playbackSpeedPill
        mViewport = VideoViewport(binding.videoSurfaceFrame, binding.videoSurface)
        mViewportGestures = VideoViewportGestures(this, mViewport)
        mTouchSlop = (ViewConfiguration.get(this).scaledTouchSlop) / TOUCH_SLOP_DIVIDER
        videoGestureHelper = VideoGestureHelper(
            touchSlop = mTouchSlop,
            callbacks = VideoGestureCallbacks(
                isPlaying = { mIsPlaying },
                getCurrentSpeed = { config.playbackSpeed },
                setPlaybackSpeed = { speed ->
                    mExoPlayer?.setPlaybackSpeed(speed)
                    updatePlaybackSpeed(speed)
                },
                showPill = { mPlaybackSpeedPill.fadeIn() },
                hidePill = { mPlaybackSpeedPill.fadeOut() },
                performHaptic = { contentHolder.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) },
                disallowParentIntercept = { contentHolder.parent.requestDisallowInterceptTouchEvent(true) })
        )
        setupEdgeToEdge(
            padBottomSystem = listOf(binding.videoBottomBar),
        )
        setupOptionsMenu()
        setupOrientation()
        initPlayer()
    }

    override fun onResume() {
        super.onResume()
        mIsResumed = true
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        binding.videoPlayerHolder.background = ColorDrawable(Color.BLACK)
        mOriginalBrightness = window.updateBrightness(config.maxBrightness, mOriginalBrightness)
        updatePlayerMuteState()
        if (mIsPlaying) scheduleAutoHide() else if (!mControlsVisible) showControls()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(R.anim.fade_in_fast, R.anim.fade_out_fast)
    }

    override fun onPause() {
        super.onPause()
        mIsResumed = false
        cancelAutoHide()
        pauseVideo()
        if (config.rememberLastVideoPosition && mWasVideoStarted) {
            saveVideoProgress()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!isChangingConfigurations) {
            cancelAutoHide()
            pauseVideo()
            releaseExoPlayer()
            mTimerHandler.removeCallbacksAndMessages(null)
            mProgressTimerRunning = false
            mScrubQueue.cancel()
            mViewport.release()
            mViewportGestures.cancel()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == VideoEditorActivity.REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            setResult(Activity.RESULT_OK)
            finish()
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun setupOptionsMenu() {
        binding.videoToolbar.apply {
            setTitleTextColor(Color.WHITE)
            overflowIcon = AppCompatResources.getDrawable(context, R.drawable.ic_hx_more)
            navigationIcon = AppCompatResources.getDrawable(context, R.drawable.ic_hx_back)
            setNavigationIconTint(Color.WHITE)
        }

        binding.videoToolbar.menu.findItem(R.id.menu_previous_file)?.isVisible =
            intent.getBooleanExtra(SHOW_PREV_ITEM, false)
        binding.videoToolbar.menu.findItem(R.id.menu_next_file)?.isVisible =
            intent.getBooleanExtra(SHOW_NEXT_ITEM, false)

        updateMenuItemColors(binding.videoToolbar.menu, forceWhiteIcons = true)
        binding.videoToolbar.setOnMenuItemClickListener { menuItem ->
            cancelAutoHide()
            when (menuItem.itemId) {
                R.id.menu_playback_speed -> showPlaybackSpeedPicker()
                R.id.menu_force_portrait -> toggleOrientation(SCREEN_ORIENTATION_PORTRAIT)
                R.id.menu_force_landscape -> toggleOrientation(SCREEN_ORIENTATION_LANDSCAPE)
                R.id.menu_force_landscape_reverse -> toggleOrientation(SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                R.id.menu_default_orientation -> toggleOrientation(SCREEN_ORIENTATION_UNSPECIFIED)
                R.id.menu_previous_file -> handlePrevFile()
                R.id.menu_next_file -> handleNextFile()
                R.id.menu_open_with -> mUri?.let { openPath(it.toString(), true) }
                R.id.menu_settings -> launchSettings()
                else -> return@setOnMenuItemClickListener false
            }
            if (mIsPlaying) scheduleAutoHide()
            return@setOnMenuItemClickListener true
        }

        binding.videoToolbar.setNavigationOnClickListener {
            finish()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateScreenWidth()
        initTimeHolder()
    }

    private fun setupOrientation() {
        if (!mIsOrientationLocked) {
            if (config.screenRotation == ROTATE_BY_DEVICE_ROTATION) {
                requestedOrientation = SCREEN_ORIENTATION_SENSOR
            } else if (config.screenRotation == ROTATE_BY_SYSTEM_SETTING) {
                requestedOrientation = SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    private fun initPlayer() {
        mUri = intent.data ?: return
        mFilePath = resolveFilePath(mUri!!)
        binding.videoToolbar.title = getFilenameFromUri(mUri!!)
        // Show the cached frame while the decoder warms up, then fade the video surface in.
        binding.videoSurfaceFrame.alpha = 0f
        Glide.with(this).load(mUri).into(binding.videoPreview)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val pillTopMargin = systemBars.top + resources.getActionBarHeight(this) +
                resources.getDimension(org.fossify.commons.R.dimen.normal_margin).toInt()
            (mPlaybackSpeedPill.layoutParams as? RelativeLayout.LayoutParams)?.apply {
                setMargins(0, pillTopMargin, 0, 0)
            }
            insets
        }
        initTimeHolder()
        setupControls()
        updateScreenWidth()
        binding.videoSurface.surfaceTextureListener = this
        initExoPlayer()

        showControls()
    }

    private fun setupControls() {
        binding.videoTogglePlayPause.setOnClickListener { togglePlayPause() }
        binding.videoSeekbar.setOnSeekBarChangeListener(this)

        binding.railSnapshot.setOnClickListener { takeScreenshot() }
        binding.railMute.setOnClickListener {
            config.muteVideos = !config.muteVideos
            updatePlayerMuteState(showToast = true)
            scheduleAutoHide()
        }
        binding.railRotate.setOnClickListener {
            val toLandscape = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            toggleOrientation(if (toLandscape) SCREEN_ORIENTATION_LANDSCAPE else SCREEN_ORIENTATION_PORTRAIT)
            scheduleAutoHide()
        }
        binding.railShare.setOnClickListener {
            mUri?.let { shareMediumPath(it.toString()) }
            scheduleAutoHide()
        }
        binding.railEdit.setOnClickListener { editVideo() }
        binding.railDelete.setOnClickListener { deleteVideo() }
        binding.railMove.setOnClickListener { moveVideo() }

        mGestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                toggleControls()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (config.videoDoubleTapZoom) {
                    mViewport.toggleFitFill()
                    return true
                }
                handleDoubleTap(e.rawX)
                return true
            }
        })
        binding.videoSurfaceFrame.setOnTouchListener { view, event ->
            videoGestureHelper.onTouchEvent(event)

            if (videoGestureHelper.isLongPressActive) {
                return@setOnTouchListener true
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (mViewport.isZoomedIn()) {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    view.parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            val consumed = mViewportGestures.onTouchEvent(event)
            if (!consumed && event.pointerCount == 1 && mViewport.isAtBaseZoom()) {
                handleEvent(event)
            }
            mGestureDetector.onTouchEvent(event)
            true
        }

        if (config.allowVideoGestures) {
            binding.videoBrightnessController.initialize(
                this,
                binding.slideInfo,
                true,
                binding.videoPlayerHolder,
                singleTap = { _, _ -> toggleControls() },
                doubleTap = { _, _ -> doSkip(false) })
            binding.videoVolumeController.initialize(
                this,
                binding.slideInfo,
                false,
                binding.videoPlayerHolder,
                singleTap = { _, _ -> toggleControls() },
                doubleTap = { _, _ -> doSkip(true) })
        } else {
            binding.videoBrightnessController.beGone()
            binding.videoVolumeController.beGone()
        }

        mDragThreshold = DRAG_THRESHOLD * resources.displayMetrics.density
    }

    private fun resolveFilePath(uri: Uri): String {
        intent.getStringExtra(REAL_FILE_PATH)?.let {
            if (it.isNotEmpty() && File(it).exists()) return it
        }
        val path = uri.path.orEmpty()
        val candidates = ArrayList<String>()
        if (path.isNotEmpty()) candidates.add(path)
        val storageIndex = path.indexOf("/storage/")
        if (storageIndex >= 0) candidates.add(path.substring(storageIndex))
        val sdcardIndex = path.indexOf("/sdcard/")
        if (sdcardIndex >= 0) candidates.add(path.substring(sdcardIndex))
        val marker = "external_files"
        val markerIndex = path.indexOf(marker)
        if (markerIndex >= 0) {
            val tail = path.substring(markerIndex + marker.length).trimStart('/')
            if (tail.isNotEmpty()) {
                candidates.add("/$tail")
                candidates.add(tail)
            }
        }
        return candidates.firstOrNull { it.isNotEmpty() && File(it).exists() } ?: path
    }

    private fun ensureFilePath(): String {
        if (mFilePath.isNotEmpty() && File(mFilePath).exists()) return mFilePath
        val uri = mUri ?: return ""
        try {
            val fromColumn = getDataColumn(uri)
            if (!fromColumn.isNullOrEmpty() && File(fromColumn).exists()) {
                mFilePath = fromColumn
                return fromColumn
            }
        } catch (_: Exception) {
        }
        val resolved = resolveFilePath(uri)
        if (resolved.isNotEmpty() && File(resolved).exists()) {
            mFilePath = resolved
        }
        return mFilePath
    }

    private fun initExoPlayer() {
        val uri = mUri ?: return
        val mediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(applicationContext))
            .createMediaSource(MediaItem.fromUri(uri))

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1000, 15000, 250, 1000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        mExoPlayer = ExoPlayer.Builder(this)
            .setSeekParameters(SeekParameters.EXACT)
            .setLoadControl(loadControl)
            .build()
            .apply {
                setPlaybackSpeed(config.playbackSpeed)
                setMediaSource(mediaSource)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(), false
                )
                if (config.loopVideos) {
                    repeatMode = Player.REPEAT_MODE_ONE
                }
                initListeners()
                prepare()
                if (binding.videoSurface.isAvailable) {
                    attachVideoSurface(this, binding.videoSurface.surfaceTexture)
                }
            }

        updatePlayerMuteState()
    }

    private fun attachVideoSurface(player: ExoPlayer, surfaceTexture: SurfaceTexture?) {
        val st = surfaceTexture ?: return
        val surface = Surface(st)
        val previous = mVideoSurface
        mVideoSurface = surface
        player.setVideoSurface(surface)
        if (previous != null && previous !== surface) {
            previous.release()
        }
    }

    private fun revealVideoSurface() {
        val surface = binding.videoSurfaceFrame
        if (surface.alpha >= 1f) return
        surface.animate()
            .alpha(1f)
            .setDuration(160L)
            .withEndAction { binding.videoPreview.beGone() }
            .start()
    }

    private fun ExoPlayer.initListeners() {
        addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                @Player.DiscontinuityReason reason: Int
            ) {
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    mCurrTime = 0L
                    binding.videoSeekbar.progress = 0
                    updateTimeText()
                }
            }

            override fun onPlaybackStateChanged(@Player.State playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> videoPrepared()
                    Player.STATE_ENDED -> videoCompleted()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                val ratio = if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f
                mViewport.setVideoSize(videoSize.width, (videoSize.height / ratio).toInt())
                if (config.screenRotation == ROTATE_BY_ASPECT_RATIO) {
                    if (videoSize.width > videoSize.height) {
                        requestedOrientation = SCREEN_ORIENTATION_LANDSCAPE
                    } else if (videoSize.width < videoSize.height) {
                        requestedOrientation = SCREEN_ORIENTATION_PORTRAIT
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                revealVideoSurface()
            }

            override fun onPlayerErrorChanged(error: PlaybackException?) {
                binding.errorMessageHolder.errorMessage.apply {
                    if (error != null) {
                        text = error.getFriendlyMessage(context)
                        setTextColor(Color.WHITE)
                        fadeIn()
                    } else {
                        beGone()
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                super.onTracksChanged(tracks)
                mHasAudio = tracks.containsType(C.TRACK_TYPE_AUDIO)
                updatePlayerMuteState()
            }
        })
    }

    private fun videoPrepared() {
        if (!mWasVideoStarted) {
            mDuration = mExoPlayer!!.duration
            binding.videoSeekbar.max = mDuration.toInt()
            setPosition(mCurrTime)
            if (config.rememberLastVideoPosition) {
                setLastVideoSavedPosition()
            }
            if (config.autoplayVideos) {
                resumeVideo()
            } else {
                setPlayPauseIcon(isPlaying = false)
                updateTimeText()
                showControls()
            }
        }
    }

    private fun handleDoubleTap(x: Float) {
        val instantWidth = mScreenWidth / 7
        when {
            x <= instantWidth -> doSkip(false)
            x >= mScreenWidth - instantWidth -> doSkip(true)
            else -> togglePlayPause()
        }
    }

    private fun setPlayPauseIcon(isPlaying: Boolean) {
        binding.videoTogglePlayPause.setImageResource(
            if (isPlaying) R.drawable.ic_hx_pause else R.drawable.ic_hx_play
        )
        binding.videoTogglePlayPause.contentDescription =
            getString(if (isPlaying) R.string.pause_playback else R.string.play)
    }

    private fun resumeVideo() {
        setPlayPauseIcon(isPlaying = true)
        if (mExoPlayer == null) return
        val wasEnded = didVideoEnd()
        if (wasEnded) {
            setPosition(0)
        }
        mWasVideoStarted = true
        mIsPlaying = true
        mExoPlayer?.playWhenReady = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        scheduleAutoHide()
    }

    private fun pauseVideo() {
        setPlayPauseIcon(false)
        if (mExoPlayer == null) return
        mIsPlaying = false
        if (!didVideoEnd()) {
            mExoPlayer?.playWhenReady = false
        }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (mControlsVisible) {
            cancelAutoHide()
        } else if (!isFinishing && !isDestroyed && mIsResumed) {
            showControls()
        }
    }

    private fun togglePlayPause() {
        mIsPlaying = !mIsPlaying
        if (mIsPlaying) resumeVideo() else pauseVideo()
    }

    private fun updatePlayerMuteState(showToast: Boolean = false) {
        val isMuted = config.muteVideos
        if (mHasAudio) {
            if (isMuted) mExoPlayer?.mute() else mExoPlayer?.unmute()
        } else if (showToast && mWasVideoStarted) {
            toast(R.string.video_no_sound)
        }
        val muted = isMuted || !mHasAudio
        binding.railMute.setImageResource(if (muted) R.drawable.ic_hx_volume_off else R.drawable.ic_hx_volume_on)
        binding.railMute.contentDescription =
            getString(if (muted) R.string.unmute_playback else R.string.mute_playback)
    }

    private fun setPosition(milliseconds: Long) {
        mExoPlayer?.seekTo(milliseconds)
        mCurrTime = milliseconds.coerceAtLeast(0L)
        binding.videoSeekbar.progress = mCurrTime.toInt()
        updateTimeText()
    }

    private fun setLastVideoSavedPosition() {
        val seconds = config.getLastVideoPosition(mUri.toString())
        if (seconds > 0) {
            setPosition(seconds * 1000L)
        }
    }

    private fun videoCompleted() {
        if (mExoPlayer == null) return
        clearLastVideoSavedProgress()
        mCurrTime = mExoPlayer!!.duration
        binding.videoSeekbar.progress = binding.videoSeekbar.max
        updateTimeText()
        pauseVideo()
        showControls()
    }

    private fun didVideoEnd(): Boolean {
        val currentPos = mExoPlayer?.currentPosition ?: 0
        val duration = mExoPlayer?.duration ?: 0
        return currentPos != 0L && currentPos >= duration
    }

    private fun saveVideoProgress() {
        if (!didVideoEnd()) {
            config.saveLastVideoPosition(
                mUri.toString(),
                mExoPlayer!!.currentPosition.toInt() / 1000
            )
        }
    }

    private fun clearLastVideoSavedProgress() {
        config.removeLastVideoPosition(mUri.toString())
    }

    private fun updateScreenWidth() {
        val realMetrics = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(realMetrics)
        val multiplier = if (realMetrics.widthPixels > realMetrics.heightPixels) 0.5 else 0.8
        mScreenWidth = (realMetrics.widthPixels * multiplier).toInt()
    }

    private fun toggleOrientation(orientation: Int) {
        mIsOrientationLocked = orientation != SCREEN_ORIENTATION_UNSPECIFIED
        requestedOrientation = orientation
    }

    private fun toggleControls() {
        if (videoGestureHelper.wasLongPressHandled()) {
            videoGestureHelper.updateLongPressHandled()
            return
        }
        if (mControlsVisible) hideControls() else showControls()
    }

    private fun showControls() {
        if (isFinishing || isDestroyed) return
        if (mControlsVisible) {
            scheduleAutoHide()
            return
        }
        mControlsVisible = true
        cancelAutoHide()
        binding.videoControlsOverlay.animate().cancel()
        binding.videoAppbar.animate().cancel()
        binding.videoControlsOverlay.visibility = View.VISIBLE
        binding.videoAppbar.visibility = View.VISIBLE
        if (HxMotion.animationsEnabled(this)) {
            binding.videoControlsOverlay.alpha = 0f
            binding.videoAppbar.alpha = 0f
            binding.videoControlsOverlay.animate().alpha(1f).setDuration(HxMotion.STANDARD).start()
            binding.videoAppbar.animate().alpha(1f).setDuration(HxMotion.STANDARD).start()
        } else {
            binding.videoControlsOverlay.alpha = 1f
            binding.videoAppbar.alpha = 1f
        }
        showSystemUI()
        if (mIsPlaying) scheduleAutoHide()
    }

    private fun hideControls() {
        if (!mControlsVisible) return
        mControlsVisible = false
        cancelAutoHide()
        if (HxMotion.animationsEnabled(this)) {
            binding.videoControlsOverlay.animate().cancel()
            binding.videoAppbar.animate().cancel()
            binding.videoControlsOverlay.animate()
                .alpha(0f)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    if (!mControlsVisible) binding.videoControlsOverlay.visibility = View.GONE
                }
                .start()
            binding.videoAppbar.animate()
                .alpha(0f)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    if (!mControlsVisible) binding.videoAppbar.visibility = View.GONE
                }
                .start()
        } else {
            binding.videoControlsOverlay.alpha = 0f
            binding.videoAppbar.alpha = 0f
            binding.videoControlsOverlay.visibility = View.GONE
            binding.videoAppbar.visibility = View.GONE
        }
        hideSystemUI()
    }

    private fun scheduleAutoHide() {
        cancelAutoHide()
        if (mIsPlaying && mControlsVisible) {
            mControlsHandler.postDelayed(mHideControlsRunnable, AUTO_HIDE_CONTROLS_DELAY_MS)
        }
    }

    private fun cancelAutoHide() {
        mControlsHandler.removeCallbacks(mHideControlsRunnable)
    }

    private fun showPlaybackSpeedPicker() {
        cancelAutoHide()
        val fragment = PlaybackSpeedFragment()
        fragment.show(supportFragmentManager, PlaybackSpeedFragment::class.java.simpleName)
        fragment.setListener(this)
    }

    override fun updatePlaybackSpeed(speed: Float) {
        mExoPlayer?.setPlaybackSpeed(speed)
        if (mControlsVisible) scheduleAutoHide()
    }

    private fun takeScreenshot() {
        val uri = mUri ?: return
        val preview = if (binding.videoSurfaceFrame.alpha >= 1f) {
            VideoScreenshot.captureTexture(binding.videoSurface)
        } else {
            null
        }
        val position = mExoPlayer?.currentPosition ?: mCurrTime
        val videoName = getFilenameFromUri(uri)
        VideoScreenshot.saveAsync(
            applicationContext,
            preview,
            uri.toString(),
            videoName,
            position
        ) { saved ->
            if (isFinishing || isDestroyed) return@saveAsync
            if (saved != null) {
                toast(getString(R.string.screenshot_saved, saved))
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
            scheduleAutoHide()
        }
    }

    private fun editVideo() {
        val path = ensureFilePath()
        if (path.isEmpty() || !File(path).exists()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        cancelAutoHide()
        openEditor(path)
    }

    private fun deleteVideo() {
        val path = ensureFilePath()
        if (path.isEmpty() || !File(path).exists()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        handleMediaManagementPrompt {
            if (config.isDeletePasswordProtectionOn) {
                handleDeletePasswordProtection { deleteConfirmed(path) }
            } else if (config.skipDeleteConfirmation) {
                deleteConfirmed(path)
            } else {
                askConfirmDelete(path)
            }
        }
    }

    private fun askConfirmDelete(path: String) {
        val size = File(path).length().formatSize()
        val filename = "\"${path.getFilenameFromPath()}\""
        val filenameAndSize = "$filename ($size)"
        val baseString = if (config.useRecycleBin) {
            org.fossify.commons.R.string.move_to_recycle_bin_confirmation
        } else {
            org.fossify.commons.R.string.deletion_confirmation
        }
        val message = String.format(resources.getString(baseString), filenameAndSize)
        DeleteWithRememberDialog(this, message) {
            deleteConfirmed(path)
        }
    }

    private fun deleteConfirmed(path: String) {
        val fileDirItem = FileDirItem(path, path.getFilenameFromPath())
        if (config.useRecycleBin) {
            checkManageMediaOrHandleSAFDialogSdk30(path) { granted ->
                if (!granted) return@checkManageMediaOrHandleSAFDialogSdk30
                movePathsInRecycleBin(arrayListOf(path)) { success ->
                    if (success) {
                        tryDeleteFileDirItem(fileDirItem, false, false) {
                            runOnUiThread {
                                setResult(Activity.RESULT_OK)
                                finish()
                            }
                        }
                    } else {
                        runOnUiThread { toast(org.fossify.commons.R.string.unknown_error_occurred) }
                    }
                }
            }
        } else {
            checkManageMediaOrHandleSAFDialogSdk30(path) { granted ->
                if (!granted) return@checkManageMediaOrHandleSAFDialogSdk30
                tryDeleteFileDirItem(fileDirItem, false, true) {
                    runOnUiThread {
                        setResult(Activity.RESULT_OK)
                        finish()
                    }
                }
            }
        }
    }

    private fun moveVideo() {
        val path = ensureFilePath()
        if (path.isEmpty() || !File(path).exists()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }
        if (path.startsWith(recycleBinPath)) {
            toast(org.fossify.commons.R.string.moving_recycle_bin_items_disabled)
            return
        }
        handleDeletePasswordProtection {
            handleMediaManagementPrompt {
                val fileDirItem = FileDirItem(path, path.getFilenameFromPath())
                val items = arrayListOf(fileDirItem)
                tryCopyMoveFilesTo(items, false) { destinationPath ->
                    val newPath = "$destinationPath/${fileDirItem.name}"
                    rescanPaths(arrayListOf(newPath)) {
                        fixDateTaken(arrayListOf(newPath), false)
                    }
                    updateFavoritePaths(items, destinationPath)
                    config.tempFolderPath = ""
                    runOnUiThread {
                        setResult(Activity.RESULT_OK)
                        finish()
                    }
                }
            }
        }
    }

    private fun initTimeHolder() {
        binding.videoSeekbar.max = mDuration.toInt()
        updateTimeText()
        ensureProgressTimer()
    }

    private fun ensureProgressTimer() {
        if (mProgressTimerRunning) return
        mProgressTimerRunning = true
        mTimerHandler.postDelayed(mProgressTimerRunnable, UPDATE_INTERVAL_MS)
    }

    private fun updateTimeText() {
        val duration = if (mDuration > 0L) mDuration else 0L
        binding.videoTimeText.text =
            "${mCurrTime.getFormattedDuration()} / ${duration.getFormattedDuration()}"
    }

    private fun doSkip(forward: Boolean) {
        val player = mExoPlayer ?: return
        val curr = player.currentPosition
        var newPosition =
            if (forward) curr + FAST_FORWARD_VIDEO_MS else curr - FAST_FORWARD_VIDEO_MS
        newPosition = newPosition.coerceIn(0, player.duration.coerceAtLeast(0L))
        setPosition(newPosition)
        if (mIsPlaying) scheduleAutoHide()
    }

    private fun handleEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mTouchDownX = event.rawX
                mTouchDownY = event.rawY
                mTouchDownTime = System.currentTimeMillis()
                mProgressAtDown = mExoPlayer?.currentPosition ?: 0L
                mSeekGestureActive = false
                mIgnoreCloseDown = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                mIgnoreCloseDown = true
                if (mIsDragged || mSeekGestureActive) {
                    finishSeekGesture(resume = true)
                }
                mIsDragged = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount > 1) return
                val diffX = event.rawX - mTouchDownX
                val diffY = event.rawY - mTouchDownY
                if (mIgnoreCloseDown && !mIsDragged) return
                val player = mExoPlayer ?: return
                if (mIsDragged || (!mIgnoreCloseDown &&
                            Math.abs(diffX) > mDragThreshold &&
                            Math.abs(diffX) > Math.abs(diffY) &&
                            mViewport.isAtBaseZoom())
                ) {
                    if (!mIsDragged) {
                        showControls()
                        cancelAutoHide()
                        mIsDragged = true
                        mSeekGestureActive = true
                        mScrubWasPlaying = mIsPlaying && player.playWhenReady
                        player.playWhenReady = false
                        mScrubQueue.start()
                        mIgnoreCloseDown = true
                    }
                    var percent = ((diffX / mScreenWidth) * 100).toInt()
                    percent = min(100, max(-100, percent))
                    val skipLength = mDuration * (percent.toDouble() / 100)
                    var newProgress = mProgressAtDown + skipLength
                    newProgress = newProgress.coerceIn(0.0, player.duration.coerceAtLeast(0L).toDouble())
                    val timeMs = newProgress.toLong()
                    mScrubQueue.request(timeMs)
                    mCurrTime = timeMs
                    binding.videoSeekbar.progress = timeMs.toInt()
                    updateTimeText()
                    val fraction = if (mDuration > 0L) timeMs.toFloat() / mDuration else 0f
                    VideoScrubBubble.showAtSeekBar(
                        binding.videoScrubBubble,
                        binding.videoControlsOverlay,
                        binding.videoBottomBar,
                        binding.videoSeekbar,
                        fraction,
                        timeMs.getFormattedDuration()
                    )
                }
            }

            MotionEvent.ACTION_UP -> {
                val diffX = mTouchDownX - event.rawX
                val diffY = mTouchDownY - event.rawY
                val downGestureDuration = System.currentTimeMillis() - mTouchDownTime
                if (config.allowDownGesture && !mIgnoreCloseDown &&
                    Math.abs(diffY) > Math.abs(diffX) &&
                    diffY < -mCloseDownThreshold &&
                    downGestureDuration < MAX_CLOSE_DOWN_GESTURE_DURATION &&
                    mViewport.isAtBaseZoom()
                ) {
                    supportFinishAfterTransition()
                }
                mIgnoreCloseDown = false
                if (mIsDragged || mSeekGestureActive) {
                    finishSeekGesture(resume = true)
                }
                mIsDragged = false
            }

            MotionEvent.ACTION_CANCEL -> {
                mIgnoreCloseDown = false
                if (mIsDragged || mSeekGestureActive) {
                    finishSeekGesture(resume = true)
                }
                mIsDragged = false
            }
        }
    }

    private fun finishSeekGesture(resume: Boolean) {
        mScrubQueue.cancel()
        val player = mExoPlayer
        if (player != null) {
            val target = mCurrTime.coerceIn(0L, player.duration.coerceAtLeast(0L))
            player.seekTo(target)
            if (resume && mScrubWasPlaying) {
                player.playWhenReady = true
            }
        }
        mScrubWasPlaying = false
        mSeekGestureActive = false
        mIsDragged = false
        VideoScrubBubble.hide(binding.videoScrubBubble)
        if (mIsPlaying) scheduleAutoHide()
    }

    private fun handleNextFile() {
        Intent().apply {
            putExtra(GO_TO_NEXT_ITEM, true)
            setResult(RESULT_OK, this)
        }
        finish()
    }

    private fun handlePrevFile() {
        Intent().apply {
            putExtra(GO_TO_PREV_ITEM, true)
            setResult(RESULT_OK, this)
        }
        finish()
    }

    private fun releaseExoPlayer() {
        mExoPlayer?.apply {
            stop()
            release()
        }
        mExoPlayer = null
        mVideoSurface?.release()
        mVideoSurface = null
    }

    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
        val player = mExoPlayer
        if (player != null && fromUser) {
            val timeMs = progress.toLong().coerceIn(0L, player.duration.coerceAtLeast(0L))
            // Exact seeks while paused render the corresponding frame for live scrubbing.
            mScrubQueue.request(timeMs)
            mCurrTime = timeMs
            updateTimeText()
            if (seekBar != null) {
                val max = seekBar.max.coerceAtLeast(1)
                VideoScrubBubble.showAtSeekBar(
                    binding.videoScrubBubble,
                    binding.videoControlsOverlay,
                    binding.videoBottomBar,
                    seekBar,
                    timeMs.toFloat() / max,
                    timeMs.getFormattedDuration()
                )
            }
        }
    }

    override fun onStartTrackingTouch(seekBar: SeekBar?) {
        val player = mExoPlayer ?: return
        cancelAutoHide()
        mIsDragged = true
        mSeekGestureActive = true
        mScrubWasPlaying = mIsPlaying && player.playWhenReady
        player.playWhenReady = false
        mScrubQueue.start()
        if (seekBar != null) {
            val progress = seekBar.progress.toLong()
            val max = seekBar.max.coerceAtLeast(1)
            VideoScrubBubble.showAtSeekBar(
                binding.videoScrubBubble,
                binding.videoControlsOverlay,
                binding.videoBottomBar,
                seekBar,
                progress.toFloat() / max,
                progress.getFormattedDuration()
            )
        }
    }

    override fun onStopTrackingTouch(seekBar: SeekBar?) {
        val player = mExoPlayer ?: return
        mScrubQueue.cancel()
        val target = (seekBar?.progress?.toLong() ?: mCurrTime)
            .coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        binding.videoSeekbar.progress = target.toInt()
        mCurrTime = target
        updateTimeText()
        if (mScrubWasPlaying) {
            player.playWhenReady = true
        }
        mScrubWasPlaying = false
        mSeekGestureActive = false
        mIsDragged = false
        VideoScrubBubble.hide(binding.videoScrubBubble)
        if (mIsPlaying) scheduleAutoHide()
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = false

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        mExoPlayer?.let { attachVideoSurface(it, surface) }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
}
