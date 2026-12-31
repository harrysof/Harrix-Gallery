@file:androidx.annotation.OptIn(markerClass = [UnstableApi::class])

package com.harrix.gallery.fragments

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat.Type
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
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.fadeIn
import org.fossify.commons.extensions.fadeOut
import org.fossify.commons.extensions.getDuration
import org.fossify.commons.extensions.getFormattedDuration
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.isGone
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.harrix.gallery.R
import com.harrix.gallery.activities.BaseViewerActivity
import com.harrix.gallery.activities.VideoActivity
import com.harrix.gallery.databinding.PagerVideoItemBinding
import com.harrix.gallery.extensions.config
import com.harrix.gallery.extensions.getActionBarHeight
import com.harrix.gallery.extensions.getFormattedDuration
import com.harrix.gallery.extensions.getFriendlyMessage
import com.harrix.gallery.extensions.launchGesturePlayer
import com.harrix.gallery.extensions.parseFileChannel
import com.harrix.gallery.helpers.Config
import com.harrix.gallery.helpers.FAST_FORWARD_VIDEO_MS
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.helpers.MEDIUM
import com.harrix.gallery.helpers.SHOULD_INIT_FRAGMENT
import com.harrix.gallery.helpers.ScrubSeekQueue
import com.harrix.gallery.helpers.VideoScrubBubble
import com.harrix.gallery.helpers.VideoScreenshot
import com.harrix.gallery.helpers.VideoViewport
import com.harrix.gallery.helpers.VideoViewportGestures
import com.harrix.gallery.interfaces.PlaybackSpeedListener
import com.harrix.gallery.models.Medium
import com.harrix.gallery.views.MediaSideScroll
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs

class VideoFragment : ViewPagerFragment(), TextureView.SurfaceTextureListener,
    SeekBar.OnSeekBarChangeListener, PlaybackSpeedListener {
    companion object {
        private const val PROGRESS = "progress"
        private const val UPDATE_INTERVAL_MS = 250L
        private const val TOUCH_HOLD_DURATION_MS = 500L
        private const val TOUCH_HOLD_SPEED_MULTIPLIER = 2.0f
        private const val TOUCH_SLOP_DIVIDER = 3
        private const val AUTO_HIDE_CONTROLS_DELAY_MS = 3000L
    }

    private var mIsFullscreen = false
    private var mControlsVisible = true
    private var mWasFragmentInit = false
    private var mIsPanorama = false
    private var mIsFragmentVisible = false
    private var mIsDragged = false
    private var mWasVideoStarted = false
    private var mWasPlayerInited = false
    private var mWasLastPositionRestored = false
    private var mPlayOnPrepared = false
    private var mIsPlayerPrepared = false
    private var mCurrTime = 0L
    private var mDuration = 0L
    private var mPositionWhenInit = 0L
    private var mPositionAtPause = 0L
    var mIsPlaying = false

    private var mExoPlayer: ExoPlayer? = null
    private var mVideoSurface: Surface? = null
    private var mSheetChromeFade = 0f
    private var mTimerHandler = Handler()
    private var mProgressTimerRunning = false
    private val mControlsHandler = Handler(Looper.getMainLooper())

    private var mScrubWasPlaying = false
    private val mScrubQueue = ScrubSeekQueue(Handler(Looper.getMainLooper())) { position ->
        mExoPlayer?.seekTo(position)
    }

    private val mProgressTimerRunnable = object : Runnable {
        override fun run() {
            if (!isAdded || view == null) {
                mProgressTimerRunning = false
                return
            }
            val player = mExoPlayer
            if (player != null && !mIsDragged && mIsPlaying) {
                mCurrTime = player.currentPosition
                mSeekBar.progress = mCurrTime.toInt()
                updateTimeText()
            }
            mTimerHandler.postDelayed(this, UPDATE_INTERVAL_MS)
        }
    }

    private var mStoredBottomActions = true
    private var mStoredRememberLastVideoPosition = false
    private var mOriginalPlaybackSpeed = 1f
    private var mIsLongPressActive = false
    private var mHasAudio = true

    private val mTouchHoldRunnable = Runnable {
        if (!::mView.isInitialized || !isAdded || activity == null || !::mPlaybackSpeedPill.isInitialized) {
            return@Runnable
        }
        val parent = mView.parent ?: return@Runnable
        parent.requestDisallowInterceptTouchEvent(true)
        // This code runs after the delay, only if the user is still holding down.
        mIsLongPressActive = true
        mOriginalPlaybackSpeed = mExoPlayer?.playbackParameters?.speed ?: mConfig.playbackSpeed
        mView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        updatePlaybackSpeed(TOUCH_HOLD_SPEED_MULTIPLIER)

        mPlaybackSpeedPill.fadeIn()
    }

    private val mHideControlsRunnable = Runnable {
        if (!mIsPlaying || !mControlsVisible || mIsDragged || mIsLongPressActive) return@Runnable
        if (listener?.isDetailsSheetVisible() == true) return@Runnable
        if (listener?.isFullScreen() == false) {
            listener?.fragmentClicked()
        } else {
            hideControls()
        }
    }

    private lateinit var mTimeHolder: View
    private lateinit var mBrightnessSideScroll: MediaSideScroll
    private lateinit var mVolumeSideScroll: MediaSideScroll
    private lateinit var binding: PagerVideoItemBinding
    private lateinit var mView: View
    private lateinit var mMedium: Medium
    private lateinit var mConfig: Config
    private lateinit var mTextureView: TextureView
    private lateinit var mPlayPauseButton: ImageView
    private lateinit var mSeekBar: SeekBar
    private lateinit var mPlaybackSpeedPill: TextView
    private lateinit var mViewport: VideoViewport
    private lateinit var mViewportGestures: VideoViewportGestures
    private var mTouchSlop = 0
    private var mInitialX = 0f
    private var mInitialY = 0f

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        val activity = requireActivity()
        val arguments = requireArguments()

        mMedium = arguments.getSerializable(MEDIUM) as Medium
        mConfig = context.config
        mTouchSlop = (ViewConfiguration.get(context).scaledTouchSlop) / TOUCH_SLOP_DIVIDER
        binding = PagerVideoItemBinding.inflate(inflater, container, false).apply {
            panoramaOutline.setOnClickListener { openPanorama() }
            videoPlayOutline.setOnClickListener {
                if (mConfig.gestureVideoPlayer) activity.launchGesturePlayer(mMedium.path) else togglePlayPause()
            }

            mPlayPauseButton = videoTogglePlayPause
            mPlayPauseButton.setOnClickListener {
                togglePlayPause()
                if (mIsPlaying) scheduleAutoHide()
            }

            mSeekBar = videoSeekbar
            mPlaybackSpeedPill = playbackSpeedPill
            mSeekBar.setOnSeekBarChangeListener(this@VideoFragment)
            // adding an empty click listener just to avoid ripple animation at toggling fullscreen
            mSeekBar.setOnClickListener { }

            mTimeHolder = videoControlsOverlay
            mBrightnessSideScroll = videoBrightnessController
            mVolumeSideScroll = videoVolumeController
            mBrightnessSideScroll.onVerticalScroll = {
                mTimerHandler.removeCallbacks(mTouchHoldRunnable)
            }
            mVolumeSideScroll.onVerticalScroll = {
                mTimerHandler.removeCallbacks(mTouchHoldRunnable)
            }
            mTextureView = videoSurface
            mTextureView.surfaceTextureListener = this@VideoFragment
            mViewport = VideoViewport(videoSurfaceFrame, videoSurface)
            mViewportGestures = VideoViewportGestures(context, mViewport)

            railSnapshot.setOnClickListener {
                takeScreenshot()
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }
            railMute.setOnClickListener {
                mConfig.muteVideos = !mConfig.muteVideos
                updatePlayerMuteState(showToast = true)
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }
            railRotate.setOnClickListener {
                listener?.rotateCurrentMediaOrientation()
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }
            railShare.setOnClickListener {
                listener?.shareCurrentMedia()
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }
            railEdit.setOnClickListener {
                listener?.editCurrentMedia()
            }
            railDelete.setOnClickListener {
                listener?.deleteCurrentMedia()
            }
            railMove.setOnClickListener {
                listener?.moveCurrentMedia()
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }

            val gestureDetector =
                GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                        handleVideoTap(e.rawX)
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        if (mConfig.videoDoubleTapZoom) {
                            mViewport.toggleFitFill()
                            return true
                        }
                        handleDoubleTap(e.rawX)
                        return true
                    }
                })

            videoSurfaceFrame.setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        cancelAutoHide()
                        if (mViewport.isZoomedIn()) {
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (mControlsVisible && mIsPlaying) scheduleAutoHide()
                    }
                }

                val consumed = mViewportGestures.onTouchEvent(event)
                if (consumed) {
                    if (event.actionMasked == MotionEvent.ACTION_MOVE ||
                        event.actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
                        event.actionMasked == MotionEvent.ACTION_UP ||
                        event.actionMasked == MotionEvent.ACTION_CANCEL
                    ) {
                        handleTouchHoldEvent(event)
                    }
                    gestureDetector.onTouchEvent(event)
                    return@setOnTouchListener true
                }
                if (event.pointerCount > 1) {
                    gestureDetector.onTouchEvent(event)
                    return@setOnTouchListener true
                }

                if (mViewport.isAtBaseZoom() || listener?.isDetailsSheetVisible() == true) {
                    handleEvent(event)
                }
                handleTouchHoldEvent(event)
                if (mIsLongPressActive) {
                    return@setOnTouchListener true
                }

                gestureDetector.onTouchEvent(event)
                true
            }
        }

        val bottomBarBasePadding = binding.videoBottomBar.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.videoHolder) { _, insets ->
            val system = insets.getInsetsIgnoringVisibility(Type.systemBars())

            val pillTopMargin = system.top + resources.getActionBarHeight(context) +
                resources.getDimension(org.fossify.commons.R.dimen.normal_margin).toInt()
            (mPlaybackSpeedPill.layoutParams as? RelativeLayout.LayoutParams)?.apply {
                setMargins(
                    0, pillTopMargin, 0, 0
                )
            }

            binding.videoBottomBar.setPadding(
                binding.videoBottomBar.paddingLeft,
                binding.videoBottomBar.paddingTop,
                binding.videoBottomBar.paddingRight,
                bottomBarBasePadding + system.bottom
            )
            insets
        }

        mView = binding.root

        if (!arguments.getBoolean(SHOULD_INIT_FRAGMENT, true)) {
            return mView
        }

        storeStateVariables()
        // Keep the cached video frame on screen until ExoPlayer renders its first frame.
        // The surface fades in over it, which removes the black gap when opening a video.
        if (!mIsPanorama) {
            binding.videoSurfaceFrame.alpha = 0f
        }
        Glide.with(context).load(mMedium.path).into(binding.videoPreview)

        // setMenuVisibility is not called at VideoActivity (third party intent)
        if (!mIsFragmentVisible && activity is VideoActivity) {
            mIsFragmentVisible = true
        }

        mIsFullscreen = listener?.isFullScreen() == true
        initTimeHolder()
        // checkIfPanorama() TODO: Implement panorama using a FOSS library

        if (mIsPanorama) {
            binding.apply {
                panoramaOutline.beVisible()
                videoPlayOutline.beGone()
                mVolumeSideScroll.beGone()
                mBrightnessSideScroll.beGone()
                Glide.with(context).load(mMedium.path).into(videoPreview)
            }
        }

        if (!mIsPanorama) {
            if (savedInstanceState != null) {
                mCurrTime = savedInstanceState.getLong(PROGRESS, 0L)
            }

            mWasFragmentInit = true

            binding.apply {
                mBrightnessSideScroll.initialize(
                    activity,
                    slideInfo,
                    true,
                    container,
                    singleTap = { x, y ->
                        if (!mControlsVisible) {
                            handleVideoTap()
                        } else if (mConfig.allowInstantChange) {
                            listener?.goToPrevItem()
                        } else {
                            toggleFullscreen()
                        }
                    },
                    doubleTap = { x, y ->
                        doSkip(false)
                    })
                mVolumeSideScroll.initialize(
                    activity,
                    slideInfo,
                    false,
                    container,
                    singleTap = { x, y ->
                        if (!mControlsVisible) {
                            handleVideoTap()
                        } else if (mConfig.allowInstantChange) {
                            listener?.goToNextItem()
                        } else {
                            toggleFullscreen()
                        }
                    },
                    doubleTap = { x, y ->
                        doSkip(true)
                    })

            }
        }

        setupVideoDuration()
        if (mStoredRememberLastVideoPosition) {
            restoreLastVideoSavedPosition()
        }
        binding.root.post { maybeAutoPlay() }

        return mView
    }

    private fun maybeAutoPlay() {
        if (!::binding.isInitialized || !mWasFragmentInit) return
        if (mIsFragmentVisible && mConfig.autoplayVideos && !mConfig.gestureVideoPlayer && !mIsPanorama) {
            playVideo()
        }
    }

    override fun onResume() {
        super.onResume()
        mConfig =
            requireContext().config      // make sure we get a new config, in case the user changed something in the app settings
        val allowVideoGestures = mConfig.allowVideoGestures
        mTextureView.beGoneIf(mConfig.gestureVideoPlayer || mIsPanorama)
        binding.videoSurfaceFrame.beGoneIf(mTextureView.isGone())

        mVolumeSideScroll.beVisibleIf(allowVideoGestures && !mIsPanorama)
        mBrightnessSideScroll.beVisibleIf(allowVideoGestures && !mIsPanorama)

        initTimeHolder()
        setSheetChromeFade(if (listener?.isDetailsSheetVisible() == true) 1f else 0f)
        if (mIsPlaying && mControlsVisible) scheduleAutoHide()
        storeStateVariables()
    }

    /** Fades the floating video controls as the info sheet rises, and restores them on close. */
    fun setSheetChromeFade(fade: Float) {
        mSheetChromeFade = fade.coerceIn(0f, 1f)
        if (!::mTimeHolder.isInitialized) return
        mTimeHolder.animate().cancel()
        mTimeHolder.alpha = if (mControlsVisible) 1f - mSheetChromeFade else 0f
        if (mSheetChromeFade > 0.02f) {
            cancelAutoHide()
        } else if (mIsPlaying && mControlsVisible) {
            scheduleAutoHide()
        }
    }

    fun getVideoTextureView(): TextureView? = if (::binding.isInitialized) binding.videoSurface else null

    override fun onPause() {
        super.onPause()
        cancelAutoHide()
        storeStateVariables()
        pauseVideo()
        if (mStoredRememberLastVideoPosition && mIsFragmentVisible && mWasVideoStarted) {
            saveVideoProgress()
        }
    }

    override fun onDestroyView() {
        mTimerHandler.removeCallbacksAndMessages(null)
        mProgressTimerRunning = false
        mControlsHandler.removeCallbacksAndMessages(null)
        mScrubQueue.cancel()
        cancelAutoHide()
        if (mIsLongPressActive && ::binding.isInitialized) {
            stopHoldSpeedMultiplierGesture()
        }
        if (::mViewport.isInitialized) {
            mViewport.release()
        }
        if (::mViewportGestures.isInitialized) {
            mViewportGestures.cancel()
        }
        super.onDestroyView()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activity?.isChangingConfigurations == false) {
            cleanup()
        }
    }

    override fun setMenuVisibility(menuVisible: Boolean) {
        super.setMenuVisibility(menuVisible)
        if (mIsFragmentVisible && !menuVisible) {
            pauseVideo()
        }

        mIsFragmentVisible = menuVisible
        if (!menuVisible) {
            cancelAutoHide()
        } else if (mIsPlaying && mControlsVisible) {
            scheduleAutoHide()
        }
        if (menuVisible) maybeAutoPlay()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong(PROGRESS, mCurrTime)
    }

    private fun storeStateVariables() {
        mConfig.apply {
            mStoredBottomActions = bottomActions
            mStoredRememberLastVideoPosition = rememberLastVideoPosition
        }
    }

    private fun saveVideoProgress() {
        if (!videoEnded()) {
            if (mExoPlayer != null) {
                mConfig.saveLastVideoPosition(
                    mMedium.path,
                    mExoPlayer!!.currentPosition.toInt() / 1000
                )
            } else {
                mConfig.saveLastVideoPosition(mMedium.path, mPositionAtPause.toInt() / 1000)
            }
        }
    }

    private fun restoreLastVideoSavedPosition() {
        val seconds = mConfig.getLastVideoPosition(mMedium.path)
        if (seconds > 0) {
            mPositionAtPause = seconds * 1000L
            setPosition(seconds * 1000L)
        }
    }

    private fun setupTimeHolder() {
        mSeekBar.max = mDuration.toInt()
        updateTimeText()
        ensureProgressTimer()
    }

    private fun ensureProgressTimer() {
        if (mProgressTimerRunning) return
        mProgressTimerRunning = true
        mTimerHandler.postDelayed(mProgressTimerRunnable, UPDATE_INTERVAL_MS)
    }

    private fun updateTimeText() {
        if (!::binding.isInitialized) return
        binding.videoTimeText.text =
            "${mCurrTime.getFormattedDuration()} / ${mDuration.getFormattedDuration()}"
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

    private fun initExoPlayer() {
        val shouldSkipInit = activity == null || mConfig.gestureVideoPlayer || mIsPanorama || mExoPlayer != null
        if (shouldSkipInit) return

        val isContentUri = mMedium.path.startsWith("content://")
        val uri = if (isContentUri) Uri.parse(mMedium.path) else Uri.fromFile(File(mMedium.path))
        val mediaSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(requireContext()))
            .createMediaSource(MediaItem.fromUri(uri))

        mPlayOnPrepared = true

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1000, 15000, 250, 1000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        mExoPlayer = ExoPlayer.Builder(requireContext())
            .setSeekParameters(SeekParameters.EXACT)
            .setLoadControl(loadControl)
            .build()
            .apply {
                if (mConfig.loopVideos && listener?.isSlideShowActive() == false) {
                    repeatMode = Player.REPEAT_MODE_ONE
                }
                setPlaybackSpeed(mConfig.playbackSpeed)
                setMediaSource(mediaSource)
                setAudioAttributes(
                    AudioAttributes
                        .Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(), false
                )
                initListeners()
                prepare()
                if (mTextureView.isAvailable) {
                    attachVideoSurface(this, mTextureView.surfaceTexture)
                }
            }

        updatePlayerMuteState()
    }

    private fun ExoPlayer.initListeners() {
        addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                @Player.DiscontinuityReason reason: Int,
            ) {
                // Reset progress views when video loops.
                if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    mCurrTime = 0L
                    mSeekBar.progress = 0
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
            }

            override fun onRenderedFirstFrame() {
                revealVideoSurface()
            }

            override fun onPlayerErrorChanged(error: PlaybackException?) {
                val ctx = context ?: return
                if (!::binding.isInitialized) return
                binding.errorMessageHolder.errorMessage.apply {
                    if (error != null) {
                        binding.videoPreview.beGone()
                        binding.videoPlayOutline.beGone()
                        text = error.getFriendlyMessage(ctx)
                        setTextColor(if (ctx.config.blackBackground) Color.WHITE else ctx.getProperTextColor())
                        fadeIn()
                    } else {
                        beGone()
                        binding.videoPlayOutline.beGone()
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

    private fun toggleFullscreen() {
        listener?.fragmentClicked()
    }

    private fun handleDoubleTap(x: Float) {
        val viewWidth = mView.width
        val instantWidth = viewWidth / 7
        when {
            x <= instantWidth -> doSkip(false)
            x >= viewWidth - instantWidth -> doSkip(true)
            else -> togglePlayPause()
        }
    }

    private fun initTimeHolder() {
        mControlsVisible = !mIsFullscreen
        mTimeHolder.animate().cancel()
        mTimeHolder.visibility = if (mControlsVisible) View.VISIBLE else View.GONE
        mTimeHolder.alpha = if (mControlsVisible) 1f - mSheetChromeFade else 0f
        (activity as? BaseViewerActivity)?.applyProperHorizontalInsets(mTimeHolder)
    }

    private fun showControls(animate: Boolean = true, scheduleHide: Boolean = mIsPlaying) {
        if (!::binding.isInitialized) return
        mControlsVisible = true
        mTimeHolder.animate().cancel()
        mTimeHolder.visibility = View.VISIBLE
        val targetAlpha = (1f - mSheetChromeFade).coerceIn(0f, 1f)
        if (animate && HxMotion.animationsEnabled(requireContext())) {
            mTimeHolder.alpha = 0f
            mTimeHolder.animate().alpha(targetAlpha).setDuration(HxMotion.STANDARD).start()
        } else {
            mTimeHolder.alpha = targetAlpha
        }
        if (scheduleHide && mIsPlaying) scheduleAutoHide() else cancelAutoHide()
    }

    private fun hideControls(animate: Boolean = true) {
        if (!::binding.isInitialized) return
        mControlsVisible = false
        cancelAutoHide()
        mTimeHolder.animate().cancel()
        if (animate && HxMotion.animationsEnabled(requireContext())) {
            mTimeHolder.animate()
                .alpha(0f)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    if (!mControlsVisible) mTimeHolder.visibility = View.GONE
                }
                .start()
        } else {
            mTimeHolder.alpha = 0f
            mTimeHolder.visibility = View.GONE
        }
    }

    private fun scheduleAutoHide() {
        cancelAutoHide()
        if (!mIsPlaying || !mControlsVisible || mIsDragged || mIsLongPressActive || mIsFullscreen) return
        mControlsHandler.postDelayed(mHideControlsRunnable, AUTO_HIDE_CONTROLS_DELAY_MS)
    }

    private fun cancelAutoHide() {
        mControlsHandler.removeCallbacks(mHideControlsRunnable)
    }

    private fun handleVideoTap(rawX: Float = -1f) {
        if (!::binding.isInitialized) return
        if (!mControlsVisible) {
            if (listener?.isFullScreen() == true) {
                listener?.fragmentClicked()
            } else {
                showControls(animate = true, scheduleHide = mIsPlaying)
            }
            return
        }
        if (mConfig.allowInstantChange && rawX >= 0f) {
            val viewWidth = mView.width
            val instantWidth = viewWidth / 7
            when {
                rawX <= instantWidth -> {
                    listener?.goToPrevItem()
                    return
                }
                rawX >= viewWidth - instantWidth -> {
                    listener?.goToNextItem()
                    return
                }
            }
        }
        toggleFullscreen()
    }

    private fun checkIfPanorama() {
        try {
            val fis = FileInputStream(File(mMedium.path))
            fis.use {
                requireContext().parseFileChannel(mMedium.path, it.channel, 0, 0, 0) {
                    mIsPanorama = true
                }
            }
        } catch (ignored: Exception) {
        } catch (ignored: OutOfMemoryError) {
        }
    }

    private fun openPanorama() {
        binding.panoramaOutline.isClickable = false
        binding.panoramaOutline.beGone()
        context?.toast(R.string.panorama_not_available)
    }

    override fun fullscreenToggled(isFullscreen: Boolean) {
        mIsFullscreen = isFullscreen
        mSeekBar.setOnSeekBarChangeListener(if (mIsFullscreen) null else this)
        if (isFullscreen) {
            hideControls(animate = true)
        } else {
            showControls(animate = true, scheduleHide = mIsPlaying)
        }
    }

    fun showPlaybackSpeedPicker() {
        val fragment = PlaybackSpeedFragment()
        childFragmentManager.beginTransaction().add(fragment, fragment::class.java.simpleName)
            .commit()
        fragment.setListener(this)
    }

    override fun updatePlaybackSpeed(speed: Float) {
        mExoPlayer?.setPlaybackSpeed(speed)
    }

    private fun takeScreenshot() {
        val host = activity ?: return
        val preview = if (binding.videoSurfaceFrame.alpha >= 1f) {
            VideoScreenshot.captureTexture(binding.videoSurface)
        } else {
            null
        }
        val position = mExoPlayer?.currentPosition ?: mCurrTime
        val source = mMedium.path
        val videoName = mMedium.name
        VideoScreenshot.saveAsync(
            requireContext().applicationContext,
            preview,
            source,
            videoName,
            position
        ) { saved ->
            if (host.isFinishing || host.isDestroyed) return@saveAsync
            if (saved != null) {
                host.toast(getString(R.string.screenshot_saved, saved))
            } else {
                host.toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun skip(forward: Boolean) {
        if (mIsPanorama) {
            return
        } else if (mExoPlayer == null) {
            playVideo()
            return
        }

        mPositionAtPause = 0L
        doSkip(forward)
    }

    private fun doSkip(forward: Boolean) {
        if (mExoPlayer == null) {
            return
        }

        val curr = mExoPlayer!!.currentPosition
        var newPosition =
            if (forward) curr + FAST_FORWARD_VIDEO_MS else curr - FAST_FORWARD_VIDEO_MS
        newPosition = newPosition.coerceIn(0, maxOf(mExoPlayer!!.duration, 0))
        setPosition(newPosition)
    }

    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
        if (!fromUser) return
        val newPosition = progress.toLong()
        val player = mExoPlayer
        if (player != null) {
            if (!mWasPlayerInited) {
                mPositionWhenInit = newPosition
            }
            val timeMs = newPosition.coerceIn(0L, player.duration.coerceAtLeast(0L))
            // Exact seeks while paused render the corresponding frame for live scrubbing.
            mScrubQueue.request(timeMs)
            mCurrTime = timeMs
            updateTimeText()
            val max = seekBar.max.coerceAtLeast(1)
            VideoScrubBubble.showAtSeekBar(
                binding.videoScrubBubble,
                binding.videoControlsOverlay,
                binding.videoBottomBar,
                seekBar,
                timeMs.toFloat() / max,
                timeMs.getFormattedDuration()
            )
        } else {
            mPositionAtPause = newPosition
            playVideo()
        }
    }

    override fun onStartTrackingTouch(seekBar: SeekBar) {
        val player = mExoPlayer ?: return
        cancelAutoHide()
        mIsDragged = true
        mScrubWasPlaying = mIsPlaying && player.playWhenReady
        player.playWhenReady = false
        mScrubQueue.start()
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

    override fun onStopTrackingTouch(seekBar: SeekBar) {
        if (mIsPanorama) {
            openPanorama()
            return
        }

        val player = mExoPlayer ?: return
        mScrubQueue.cancel()
        val target = seekBar.progress.toLong().coerceIn(0L, player.duration.coerceAtLeast(0L))
        player.seekTo(target)
        mSeekBar.progress = target.toInt()
        mCurrTime = target
        updateTimeText()
        if (!mIsPlaying) {
            mPositionAtPause = target
        }
        VideoScrubBubble.hide(binding.videoScrubBubble)
        if (mScrubWasPlaying) {
            player.playWhenReady = true
        }
        mScrubWasPlaying = false
        mIsDragged = false
        if (mIsPlaying && mControlsVisible) scheduleAutoHide()
    }

    private fun togglePlayPause() {
        if (activity == null || !isAdded) {
            return
        }

        if (mIsPlaying) {
            pauseVideo()
        } else {
            playVideo()
        }
    }

    private fun updatePlayerMuteState(showToast: Boolean = false) {
        val isMuted = mConfig.muteVideos
        if (mHasAudio) {
            if (isMuted) mExoPlayer?.mute() else mExoPlayer?.unmute()
        } else if (showToast && mWasVideoStarted) {
            activity?.toast(R.string.video_no_sound)
        }

        val muted = isMuted || !mHasAudio
        val drawableId = if (muted) R.drawable.ic_hx_volume_off else R.drawable.ic_hx_volume_on
        binding.railMute.setImageResource(drawableId)
        binding.railMute.contentDescription =
            getString(if (muted) R.string.unmute_playback else R.string.mute_playback)
    }

    fun playVideo() {
        if (mExoPlayer == null) {
            initExoPlayer()
            return
        }

        val wasEnded = videoEnded()
        if (wasEnded) {
            setPosition(0)
        }

        if (mStoredRememberLastVideoPosition && !mWasLastPositionRestored) {
            mWasLastPositionRestored = true
            restoreLastVideoSavedPosition()
        }

        if (!wasEnded || !mConfig.loopVideos) {
            mPlayPauseButton.setImageResource(R.drawable.ic_hx_pause)
            mPlayPauseButton.contentDescription = getString(R.string.pause_playback)
        }

        if (!mWasVideoStarted) {
            binding.videoPlayOutline.beGone()
        }

        mWasVideoStarted = true
        if (mIsPlayerPrepared) {
            mIsPlaying = true
        }
        mExoPlayer?.playWhenReady = true
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (mIsPlaying && mControlsVisible) scheduleAutoHide()
    }

    private fun revealVideoSurface() {
        val surface = binding.videoSurfaceFrame
        if (surface.isGone() || surface.alpha >= 1f) {
            return
        }

        surface.animate()
            .alpha(1f)
            .setDuration(160L)
            .withEndAction {
                if (::binding.isInitialized && view != null) {
                    binding.videoPreview.beGone()
                }
            }
            .start()
    }

    private fun pauseVideo() {
        if (mExoPlayer == null) {
            return
        }

        cancelAutoHide()
        mIsPlaying = false
        if (!videoEnded()) {
            mExoPlayer?.playWhenReady = false
        }

        mPlayPauseButton.setImageResource(R.drawable.ic_hx_play)
        mPlayPauseButton.contentDescription = getString(R.string.play)
        activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mPositionAtPause = mExoPlayer?.currentPosition ?: 0L
    }

    private fun videoEnded(): Boolean {
        val currentPos = mExoPlayer?.currentPosition ?: 0
        val duration = mExoPlayer?.duration ?: 0
        return currentPos != 0L && currentPos >= duration
    }

    private fun setPosition(milliseconds: Long) {
        mExoPlayer?.seekTo(milliseconds)
        mCurrTime = milliseconds
        mSeekBar.progress = milliseconds.toInt()
        updateTimeText()

        if (!mIsPlaying) {
            mPositionAtPause = milliseconds
        }
    }

    private fun setupVideoDuration() {
        ensureBackgroundThread {
            val duration = context?.getDuration(mMedium.path)?.times(1000L)?.coerceAtLeast(0L) ?: 0L
            if (duration <= 0L) return@ensureBackgroundThread
            activity?.runOnUiThread {
                if (!isAdded || view == null || !::binding.isInitialized) return@runOnUiThread
                if (mDuration == 0L) {
                    mDuration = duration
                    setupTimeHolder()
                }
            }
        }
    }

    private fun videoPrepared() {
        val player = mExoPlayer ?: return
        if (mDuration <= 0L) {
            mDuration = player.duration.coerceAtLeast(0L)
            setupTimeHolder()
        }

        if (mPositionWhenInit != 0L && !mWasPlayerInited) {
            val pending = mPositionWhenInit
            mPositionWhenInit = 0L
            setPosition(pending)
        } else if (mCurrTime > 0L && player.currentPosition != mCurrTime) {
            player.seekTo(mCurrTime)
        }

        mIsPlayerPrepared = true
        if (mPlayOnPrepared && !mIsPlaying && mIsFragmentVisible) {
            if (mPositionAtPause != 0L) {
                player.seekTo(mPositionAtPause)
                mPositionAtPause = 0L
            }
            updatePlaybackSpeed(mConfig.playbackSpeed)
            playVideo()
        }
        mWasPlayerInited = true
        mPlayOnPrepared = false
    }

    private fun videoCompleted() {
        if (!isAdded || mExoPlayer == null) {
            return
        }

        mCurrTime = mExoPlayer!!.duration
        if (listener?.videoEnded() == false && mConfig.loopVideos) {
            playVideo()
        } else {
            mSeekBar.progress = mSeekBar.max
            updateTimeText()
            pauseVideo()
            if (mIsFullscreen) {
                listener?.fragmentClicked()
            } else if (!mControlsVisible) {
                showControls(animate = true, scheduleHide = false)
            }
        }
    }

    private fun cleanup() {
        pauseVideo()
        releaseExoPlayer()

        if (mWasFragmentInit) {
            mCurrTime = 0L
            updateTimeText()
            mSeekBar.progress = 0
        }
        mTimerHandler.removeCallbacks(mProgressTimerRunnable)
        mProgressTimerRunning = false
    }

    private fun releaseExoPlayer() {
        mIsPlayerPrepared = false
        mExoPlayer?.apply {
            stop()
            release()
        }
        mExoPlayer = null
        mVideoSurface?.release()
        mVideoSurface = null
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = false

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        mExoPlayer?.let { attachVideoSurface(it, surface) }
    }

    private fun handleTouchHoldEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (mIsPlaying && event.pointerCount == 1) {
                    mInitialX = event.x
                    mInitialY = event.y
                    mTimerHandler.postDelayed(mTouchHoldRunnable, TOUCH_HOLD_DURATION_MS)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                val deltaX = abs(event.x - mInitialX)
                val deltaY = abs(event.y - mInitialY)
                if (!mIsLongPressActive && (deltaX > mTouchSlop || deltaY > mTouchSlop)) {
                    mTimerHandler.removeCallbacks(mTouchHoldRunnable)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (!mIsLongPressActive) {
                    mTimerHandler.removeCallbacks(mTouchHoldRunnable)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mTimerHandler.removeCallbacks(mTouchHoldRunnable)
                stopHoldSpeedMultiplierGesture()
                if (mControlsVisible && mIsPlaying) scheduleAutoHide()
            }
        }
    }

    private fun stopHoldSpeedMultiplierGesture() {
        if (mIsLongPressActive) {
            updatePlaybackSpeed(mOriginalPlaybackSpeed)
            mIsLongPressActive = false
            mPlaybackSpeedPill.fadeOut()
        }
    }
}
