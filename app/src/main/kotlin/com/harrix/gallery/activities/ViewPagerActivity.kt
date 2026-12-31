package com.harrix.gallery.activities

import android.animation.Animator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR
import android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.provider.MediaStore
import android.view.GestureDetector
import android.view.Gravity
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import java.util.Calendar
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.exifinterface.media.ExifInterface
import androidx.print.PrintHelper
import androidx.viewpager.widget.ViewPager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.google.android.material.appbar.AppBarLayout
import org.fossify.commons.dialogs.PropertiesDialog
import org.fossify.commons.dialogs.RenameItemDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.convertToBitmap
import org.fossify.commons.extensions.formatSize
import org.fossify.commons.extensions.formatDate
import org.fossify.commons.extensions.updateLastModified
import org.fossify.commons.extensions.getDataColumn
import org.fossify.commons.extensions.getDoesFilePathExist
import org.fossify.commons.extensions.getDuration
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getFinalUriFromPath
import org.fossify.commons.extensions.getImageResolution
import org.fossify.commons.extensions.getIsPathDirectory
import org.fossify.commons.extensions.getParentPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getResolution
import org.fossify.commons.extensions.getUriMimeType
import org.fossify.commons.extensions.handleDeletePasswordProtection
import org.fossify.commons.extensions.handleLockedFolderOpening
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.internalStoragePath
import org.fossify.commons.extensions.isAStorageRootFolder
import org.fossify.commons.extensions.isExternalStorageManager
import org.fossify.commons.extensions.isGif
import org.fossify.commons.extensions.isMediaFile
import org.fossify.commons.extensions.isPortrait
import org.fossify.commons.extensions.isRawFast
import org.fossify.commons.extensions.isSvg
import org.fossify.commons.extensions.isVideoFast
import org.fossify.commons.extensions.needsStupidWritePermissions
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.recycleBinPath
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.scanPathRecursively
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.tryGenericMimeType
import org.fossify.commons.extensions.updateBrightness
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.FAVORITES
import org.fossify.commons.helpers.IS_FROM_GALLERY
import org.fossify.commons.helpers.NOMEDIA
import org.fossify.commons.helpers.REAL_FILE_PATH
import org.fossify.commons.helpers.REQUEST_EDIT_IMAGE
import org.fossify.commons.helpers.REQUEST_SET_AS
import org.fossify.commons.helpers.SORT_BY_RANDOM
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isRPlus
import org.fossify.commons.models.FileDirItem
import com.harrix.gallery.BuildConfig
import com.harrix.gallery.R
import com.harrix.gallery.adapters.MyPagerAdapter
import com.harrix.gallery.asynctasks.GetMediaAsynctask
import com.harrix.gallery.databinding.ActivityMediumBinding
import com.harrix.gallery.dialogs.DeleteWithRememberDialog
import com.harrix.gallery.dialogs.SaveAsDialog
import com.harrix.gallery.dialogs.SlideshowDialog
import com.harrix.gallery.extensions.config
import com.harrix.gallery.extensions.favoritesDB
import com.harrix.gallery.extensions.fixDateTaken
import com.harrix.gallery.extensions.getFavoritePaths
import com.harrix.gallery.extensions.getShortcutImage
import com.harrix.gallery.extensions.handleMediaManagementPrompt
import com.harrix.gallery.extensions.hideSystemUI
import com.harrix.gallery.extensions.isCompressibleImage
import com.harrix.gallery.extensions.isDownloadsFolder
import com.harrix.gallery.extensions.launchCompressImagesDialog
import com.harrix.gallery.extensions.launchConvertImagesDialog
import com.harrix.gallery.extensions.launchResizeImageDialog
import com.harrix.gallery.extensions.launchSettings
import com.harrix.gallery.extensions.mediaDB
import com.harrix.gallery.extensions.movePathsInRecycleBin
import com.harrix.gallery.extensions.openEditor
import com.harrix.gallery.extensions.openPath
import com.harrix.gallery.extensions.restoreRecycleBinPath
import com.harrix.gallery.extensions.saveRotatedImageToFile
import com.harrix.gallery.extensions.setAs
import com.harrix.gallery.extensions.shareMediumPath
import com.harrix.gallery.extensions.showFileOnMap
import com.harrix.gallery.extensions.showSystemUI
import com.harrix.gallery.extensions.toggleFileVisibility
import com.harrix.gallery.extensions.tryCopyMoveFilesTo
import com.harrix.gallery.extensions.tryDeleteFileDirItem
import com.harrix.gallery.extensions.updateDBMediaPath
import com.harrix.gallery.extensions.updateFavorite
import com.harrix.gallery.extensions.updateFavoritePaths
import com.harrix.gallery.fragments.PhotoFragment
import com.harrix.gallery.fragments.VideoFragment
import com.harrix.gallery.fragments.ViewPagerFragment
import com.harrix.gallery.helpers.BOTTOM_ACTION_CHANGE_ORIENTATION
import com.harrix.gallery.helpers.BOTTOM_ACTION_COPY
import com.harrix.gallery.helpers.BOTTOM_ACTION_DELETE
import com.harrix.gallery.helpers.BOTTOM_ACTION_EDIT
import com.harrix.gallery.helpers.BOTTOM_ACTION_MOVE
import com.harrix.gallery.helpers.BOTTOM_ACTION_PROPERTIES
import com.harrix.gallery.helpers.BOTTOM_ACTION_RENAME
import com.harrix.gallery.helpers.BOTTOM_ACTION_RESIZE
import com.harrix.gallery.helpers.BOTTOM_ACTION_ROTATE
import com.harrix.gallery.helpers.BOTTOM_ACTION_SET_AS
import com.harrix.gallery.helpers.BOTTOM_ACTION_SHARE
import com.harrix.gallery.helpers.BOTTOM_ACTION_SHOW_ON_MAP
import com.harrix.gallery.helpers.BOTTOM_ACTION_SLIDESHOW
import com.harrix.gallery.helpers.BOTTOM_ACTION_TOGGLE_FAVORITE
import com.harrix.gallery.helpers.BOTTOM_ACTION_TOGGLE_VISIBILITY
import com.harrix.gallery.helpers.ColorModeHelper
import com.harrix.gallery.helpers.DefaultPageTransformer
import com.harrix.gallery.helpers.FadePageTransformer
import com.harrix.gallery.helpers.GO_TO_NEXT_ITEM
import com.harrix.gallery.helpers.GO_TO_PREV_ITEM
import com.harrix.gallery.helpers.applyHiddenMenuItems
import com.harrix.gallery.helpers.MediaDetails
import com.harrix.gallery.helpers.HIDE_SYSTEM_UI_DELAY
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.helpers.HxSharedElement
import com.harrix.gallery.helpers.HxVideoControlsStyle
import com.harrix.gallery.helpers.HxVideoControlsStyler
import com.harrix.gallery.helpers.HxVideoRealtimeBlur
import com.harrix.gallery.helpers.MediaProperty
import com.harrix.gallery.helpers.effectiveVideoControlsStyle
import com.harrix.gallery.helpers.isHarrixMediaFile
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.views.HxInfoSheetLayout
import com.harrix.gallery.helpers.rippleDrawable
import com.harrix.gallery.helpers.roundedDrawable
import com.harrix.gallery.helpers.IS_VIEW_INTENT
import com.harrix.gallery.helpers.MAX_PRINT_SIDE_SIZE
import com.harrix.gallery.helpers.PATH
import com.harrix.gallery.helpers.PORTRAIT_PATH
import com.harrix.gallery.helpers.RECYCLE_BIN
import com.harrix.gallery.helpers.ROTATE_BY_ASPECT_RATIO
import com.harrix.gallery.helpers.ROTATE_BY_DEVICE_ROTATION
import com.harrix.gallery.helpers.ROTATE_BY_SYSTEM_SETTING
import com.harrix.gallery.helpers.SHOW_ALL
import com.harrix.gallery.helpers.SHOW_FAVORITES
import com.harrix.gallery.helpers.SHOW_NEXT_ITEM
import com.harrix.gallery.helpers.SHOW_PREV_ITEM
import com.harrix.gallery.helpers.SHOW_RECYCLE_BIN
import com.harrix.gallery.helpers.SKIP_AUTHENTICATION
import com.harrix.gallery.helpers.SLIDESHOW_ANIMATION_FADE
import com.harrix.gallery.helpers.SLIDESHOW_ANIMATION_NONE
import com.harrix.gallery.helpers.SLIDESHOW_ANIMATION_SLIDE
import com.harrix.gallery.helpers.SLIDESHOW_DEFAULT_INTERVAL
import com.harrix.gallery.helpers.SLIDESHOW_FADE_DURATION
import com.harrix.gallery.helpers.SLIDESHOW_SLIDE_DURATION
import com.harrix.gallery.helpers.SLIDESHOW_START_ON_ENTER
import com.harrix.gallery.helpers.TYPE_GIFS
import com.harrix.gallery.helpers.TYPE_IMAGES
import com.harrix.gallery.helpers.TYPE_PORTRAITS
import com.harrix.gallery.helpers.TYPE_RAWS
import com.harrix.gallery.helpers.TYPE_SVGS
import com.harrix.gallery.helpers.TYPE_VIDEOS
import com.harrix.gallery.helpers.getPermissionToRequest
import com.harrix.gallery.helpers.applyPressScale
import com.harrix.gallery.helpers.swapIcon
import com.harrix.gallery.models.Medium
import com.harrix.gallery.models.ThumbnailItem
import java.io.File
import kotlin.math.min

@Suppress("UNCHECKED_CAST")
class ViewPagerActivity : BaseViewerActivity(), ViewPager.OnPageChangeListener, ViewPagerFragment.FragmentListener {
    companion object {
        private const val REQUEST_VIEW_VIDEO = 1
        private const val SAVED_PATH = "current_path"
    }

    private var mPath = ""
    private var mDirectory = ""
    private var mIsFullScreen = false
    private var mPos = -1
    private var mShowAll = false
    private var mIsSlideshowActive = false
    private var mPrevHashcode = 0

    private var mSlideshowHandler = Handler()
    private var mSlideshowInterval = SLIDESHOW_DEFAULT_INTERVAL
    private var mSlideshowMoveBackwards = false
    private var mSlideshowMedia = mutableListOf<Medium>()
    private var mAreSlideShowMediaVisible = false
    private var mRandomSlideshowStopped = false

    private var mIsOrientationLocked = false

    private var mMediaFiles = ArrayList<Medium>()
    private var mFavoritePaths = ArrayList<String>()
    private var mIgnoredPaths = ArrayList<String>()
    private var mOriginalBrightness: Float? = null
    private var mDetailsSheetVisible = false
    private var mDetailsRequestId = 0
    private var mToolbarBlur: HxVideoRealtimeBlur? = null
    private var mToolbarVideoStyleActive = false

    private val binding by viewBinding(ActivityMediumBinding::inflate)
    private val infoSheet: HxInfoSheetLayout
        get() = binding.mediaDetailsSheet.root

    override val contentHolder: View
        get() = binding.fragmentHolder

    override val appBarLayout: AppBarLayout
        get() = binding.mediumViewerAppbar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge()
        applyBottomCapsuleInsets()
        setupDetailsSheet()
        mToolbarBlur = HxVideoRealtimeBlur(
            sourceProvider = { (getCurrentFragment() as? VideoFragment)?.getVideoTextureView() },
            activeProvider = {
                getCurrentMedium()?.isVideo() == true &&
                    !mIsFullScreen && !isFinishing && !isDestroyed &&
                    config.bottomActions &&
                    !infoSheet.isOpenOrAnimating &&
                    binding.bottomActions.root.alpha > 0.01f &&
                    binding.bottomActions.root.isAttachedToWindow &&
                    effectiveVideoControlsStyle(config.videoControlsStyle) == HxVideoControlsStyle.BLUR
            }
        )

        setupOptionsMenu()
        refreshMenuItems()

        window.decorView.setBackgroundColor(getProperBackgroundColor())
        (MediaActivity.mMedia.clone() as ArrayList<ThumbnailItem>).filterIsInstanceTo(mMediaFiles, Medium::class.java)

        requestMediaPermissions {
            initViewPager(
                savedPath = savedInstanceState?.getString(SAVED_PATH).orEmpty()
            )
        }

        initFavorites()
    }

    override fun onResume() {
        super.onResume()
        if (!hasPermission(getPermissionToRequest())) {
            finish()
            return
        }

        initBottomActions()
        updateViewerChromeColors()
        applyViewerToolbarAppearance()
        mOriginalBrightness = window.updateBrightness(config.maxBrightness, mOriginalBrightness)
        setupOrientation()
        refreshMenuItems()
        ViewCompat.requestApplyInsets(infoSheet)

        val filename = getCurrentMedium()?.name ?: mPath.getFilenameFromPath()
        binding.mediumViewerToolbar.title = filename
    }

    override fun onPause() {
        super.onPause()
        mToolbarBlur?.stop()
        stopSlideshow()
    }

    override fun finish() {
        if (isFinishing || isDestroyed) {
            return
        }
        super.finish()
        overridePendingTransition(R.anim.fade_in_fast, R.anim.fade_out_fast)
    }

    override fun onDestroy() {
        mDetailsSheetVisible = false
        ++mDetailsRequestId
        infoSheet.apply {
            onVisualPositionChanged = null
            onLevelSettled = null
        }
        mToolbarBlur?.release()
        mToolbarBlur = null
        super.onDestroy()
        ColorModeHelper.resetColorMode(this)

        if (intent.extras?.containsKey(IS_VIEW_INTENT) == true) {
            config.temporarilyShowHidden = false
        }

        if (config.isThirdPartyIntent) {
            config.isThirdPartyIntent = false

            if (intent.extras == null || isExternalIntent()) {
                mMediaFiles.clear()
            }
        }
    }

    fun refreshMenuItems() {
        val currentMedium = getCurrentMedium() ?: return
        currentMedium.isFavorite = mFavoritePaths.contains(currentMedium.path)
        val isVideo = currentMedium.isVideo()
        val visibleBottomActions = if (config.bottomActions && !isVideo) config.visibleBottomActions else 0

        runOnUiThread {
            val rotationDegrees = getCurrentPhotoFragment()?.mCurrentRotationDegrees ?: 0
            binding.mediumViewerToolbar.menu.apply {
                findItem(R.id.menu_show_on_map).isVisible = visibleBottomActions and BOTTOM_ACTION_SHOW_ON_MAP == 0
                findItem(R.id.menu_slideshow).isVisible = visibleBottomActions and BOTTOM_ACTION_SLIDESHOW == 0
                findItem(R.id.menu_delete).isVisible = visibleBottomActions and BOTTOM_ACTION_DELETE == 0
                findItem(R.id.menu_share).isVisible = visibleBottomActions and BOTTOM_ACTION_SHARE == 0
                findItem(R.id.menu_edit).isVisible = visibleBottomActions and BOTTOM_ACTION_EDIT == 0 && !currentMedium.isSVG()
                findItem(R.id.menu_rename).isVisible = visibleBottomActions and BOTTOM_ACTION_RENAME == 0 && !currentMedium.getIsInRecycleBin()
                findItem(R.id.menu_rotate).isVisible = currentMedium.isImage() && visibleBottomActions and BOTTOM_ACTION_ROTATE == 0
                findItem(R.id.menu_set_as).isVisible = visibleBottomActions and BOTTOM_ACTION_SET_AS == 0
                findItem(R.id.menu_copy_to_clipboard).isVisible = currentMedium.isImage()
                findItem(R.id.menu_copy_to).isVisible = visibleBottomActions and BOTTOM_ACTION_COPY == 0
                findItem(R.id.menu_move_to).isVisible = visibleBottomActions and BOTTOM_ACTION_MOVE == 0
                findItem(R.id.menu_save_as).isVisible = rotationDegrees != 0
                findItem(R.id.menu_print).isVisible = currentMedium.isImage() || currentMedium.isRaw()
                findItem(R.id.menu_resize).isVisible = visibleBottomActions and BOTTOM_ACTION_RESIZE == 0 && currentMedium.isImage()
                val canConvert = !currentMedium.getIsInRecycleBin() && (currentMedium.isImage() || currentMedium.isGIF())
                findItem(R.id.menu_convert).isVisible = canConvert
                findItem(R.id.menu_compress).isVisible =
                    canConvert && currentMedium.isImage() &&
                            currentMedium.path.isCompressibleImage()
                findItem(R.id.menu_hide).isVisible =
                    (!isRPlus() || isExternalStorageManager()) && !currentMedium.isHidden() && visibleBottomActions and BOTTOM_ACTION_TOGGLE_VISIBILITY == 0 && !currentMedium.getIsInRecycleBin()

                findItem(R.id.menu_unhide).isVisible =
                    (!isRPlus() || isExternalStorageManager()) && currentMedium.isHidden() && visibleBottomActions and BOTTOM_ACTION_TOGGLE_VISIBILITY == 0 && !currentMedium.getIsInRecycleBin()

                findItem(R.id.menu_add_to_favorites).isVisible =
                    !currentMedium.isFavorite && visibleBottomActions and BOTTOM_ACTION_TOGGLE_FAVORITE == 0 && !currentMedium.getIsInRecycleBin()

                findItem(R.id.menu_remove_from_favorites).isVisible =
                    currentMedium.isFavorite && visibleBottomActions and BOTTOM_ACTION_TOGGLE_FAVORITE == 0 && !currentMedium.getIsInRecycleBin()

                findItem(R.id.menu_restore_file).isVisible = currentMedium.path.startsWith(recycleBinPath)
                findItem(R.id.menu_create_shortcut).isVisible = true
                findItem(R.id.menu_change_orientation).isVisible = rotationDegrees == 0 && visibleBottomActions and BOTTOM_ACTION_CHANGE_ORIENTATION == 0
                findItem(R.id.menu_playback_speed)?.isVisible = isVideo
                applyViewerMenuActions(isVideo, rotationDegrees)
            }
            binding.mediumViewerToolbar.menu.applyHiddenMenuItems(resources, config.hiddenViewerMenuItems)

            if (visibleBottomActions != 0) {
                updateBottomActionIcons(currentMedium)
            }
        }
    }

    private fun applyViewerMenuActions(isVideo: Boolean, rotationDegrees: Int) {
        binding.mediumViewerToolbar.menu.apply {
            findItem(R.id.menu_save_as)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_ALWAYS)
            findItem(R.id.menu_delete)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_ALWAYS)
            findItem(R.id.menu_share)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_ALWAYS)
            findItem(R.id.menu_rotate)?.setShowAsAction(
                when {
                    isVideo -> MenuItem.SHOW_AS_ACTION_NEVER
                    rotationDegrees != 0 -> MenuItem.SHOW_AS_ACTION_ALWAYS
                    else -> MenuItem.SHOW_AS_ACTION_IF_ROOM
                }
            )
            findItem(R.id.menu_hide)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_unhide)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_edit)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_add_to_favorites)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_remove_from_favorites)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_slideshow)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_settings)?.setShowAsAction(if (isVideo) MenuItem.SHOW_AS_ACTION_NEVER else MenuItem.SHOW_AS_ACTION_IF_ROOM)
            findItem(R.id.menu_playback_speed)?.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        }
    }

    private fun applyBottomCapsuleInsets() {
        val capsule = binding.bottomActions.bottomActionsWrapper
        val baseMargin = (16f * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(capsule) { view, insets ->
            val bottomInset = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            val params = view.layoutParams as? RelativeLayout.LayoutParams
            if (params != null) {
                val desired = baseMargin + bottomInset
                if (params.bottomMargin != desired) {
                    params.bottomMargin = desired
                    view.layoutParams = params
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(capsule)
    }

    private fun setupOptionsMenu() {
        binding.mediumViewerToolbar.apply {
            setTitleTextColor(Color.WHITE)
            overflowIcon = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_hx_more)
            navigationIcon = androidx.appcompat.content.res.AppCompatResources.getDrawable(context, R.drawable.ic_hx_back)
            setNavigationIconTint(Color.WHITE)
        }

        updateMenuItemColors(binding.mediumViewerToolbar.menu, forceWhiteIcons = true)
        binding.mediumViewerToolbar.setOnMenuItemClickListener { menuItem ->
            if (getCurrentMedium() == null) {
                return@setOnMenuItemClickListener true
            }

            when (menuItem.itemId) {
                R.id.menu_set_as -> setAs(getCurrentPath())
                R.id.menu_slideshow -> initSlideshow()
                R.id.menu_copy_to -> checkMediaManagementAndCopy(true)
                R.id.menu_move_to -> moveFileTo()
                R.id.menu_open_with -> openPath(getCurrentPath(), true)
                R.id.menu_hide -> toggleFileVisibility(true)
                R.id.menu_unhide -> toggleFileVisibility(false)
                R.id.menu_share -> shareMediumPath(getCurrentPath())
                R.id.menu_delete -> checkDeleteConfirmation()
                R.id.menu_rename -> checkMediaManagementAndRename()
                R.id.menu_print -> printFile()
                R.id.menu_edit -> openEditor(getCurrentPath())
                R.id.menu_show_on_map -> showFileOnMap(getCurrentPath())
                R.id.menu_rotate_right -> rotateImage(90)
                R.id.menu_rotate_left -> rotateImage(-90)
                R.id.menu_rotate_one_eighty -> rotateImage(180)
                R.id.menu_add_to_favorites -> toggleFavorite()
                R.id.menu_remove_from_favorites -> toggleFavorite()
                R.id.menu_restore_file -> restoreFile()
                R.id.menu_force_portrait -> toggleOrientation(SCREEN_ORIENTATION_PORTRAIT)
                R.id.menu_force_landscape -> toggleOrientation(SCREEN_ORIENTATION_LANDSCAPE)
                R.id.menu_force_landscape_reverse -> toggleOrientation(SCREEN_ORIENTATION_REVERSE_LANDSCAPE)
                R.id.menu_default_orientation -> toggleOrientation(SCREEN_ORIENTATION_UNSPECIFIED)
                R.id.menu_save_as -> saveImageAs()
                R.id.menu_create_shortcut -> createShortcut()
                R.id.menu_resize -> resizeImage()
                R.id.menu_convert -> convertImage()
                R.id.menu_compress -> compressImage()
                R.id.menu_playback_speed -> (getCurrentFragment() as? VideoFragment)?.showPlaybackSpeedPicker()
                R.id.menu_settings -> launchSettings()
                R.id.menu_copy_to_clipboard -> copyImageToClipboard()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }

        binding.mediumViewerToolbar.setNavigationOnClickListener {
            finish()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        if (requestCode == REQUEST_EDIT_IMAGE && resultCode == Activity.RESULT_OK && resultData != null) {
            mPos = -1
            mPrevHashcode = 0
            refreshViewPager()
        } else if (requestCode == VideoEditorActivity.REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            mPos = -1
            mPrevHashcode = 0
            refreshViewPager()
        } else if (requestCode == REQUEST_SET_AS && resultCode == Activity.RESULT_OK) {
            toast(R.string.wallpaper_set_successfully)
        } else if (requestCode == REQUEST_VIEW_VIDEO && resultCode == Activity.RESULT_OK && resultData != null) {
            if (resultData.getBooleanExtra(GO_TO_NEXT_ITEM, false)) {
                goToNextItem()
            } else if (resultData.getBooleanExtra(GO_TO_PREV_ITEM, false)) {
                goToPrevItem()
            }
        }
        super.onActivityResult(requestCode, resultCode, resultData)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        initBottomActionsLayout()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SAVED_PATH, getCurrentPath())
    }

    private fun initViewPager(savedPath: String) {
        val uri = intent.data
        if (uri != null) {
            mPath = savedPath.ifEmpty { getDataColumn(uri).orEmpty() }
        } else {
            try {
                mPath = savedPath.ifEmpty { intent.getStringExtra(PATH).orEmpty() }

                // make sure "Open Recycle Bin" works well with "Show all folders content"
                mShowAll = config.showAll && (mPath.isNotEmpty() && !mPath.startsWith(recycleBinPath))
            } catch (e: Exception) {
                showErrorToast(e)
                finish()
                return
            }
        }

        if (savedPath.isEmpty() && intent.extras?.containsKey(REAL_FILE_PATH) == true) {
            mPath = intent.extras!!.getString(REAL_FILE_PATH)!!
        }

        if (mPath.isEmpty()) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            finish()
            return
        }

        if (mPath.isPortrait() && getPortraitPath() == "") {
            val newIntent = Intent(this, ViewPagerActivity::class.java)
            newIntent.putExtras(intent!!.extras!!)
            newIntent.putExtra(PORTRAIT_PATH, mPath)
            newIntent.putExtra(PATH, "${mPath.getParentPath().getParentPath()}/${mPath.getFilenameFromPath()}")

            startActivity(newIntent)
            finish()
            return
        }

        if (!getDoesFilePathExist(mPath) && getPortraitPath() == "") {
            finish()
            return
        }

        showSystemUI()

        if (intent.getBooleanExtra(SKIP_AUTHENTICATION, false)) {
            initContinue()
        } else {
            handleLockedFolderOpening(mPath.getParentPath()) { success ->
                if (success) {
                    initContinue()
                } else {
                    finish()
                }
            }
        }
    }

    private fun initContinue() {
        if (intent.extras?.containsKey(IS_VIEW_INTENT) == true) {
            if (isShowHiddenFlagNeeded()) {
                if (!config.isHiddenPasswordProtectionOn) {
                    config.temporarilyShowHidden = true
                }
            }

            config.isThirdPartyIntent = true
        }

        val isShowingFavorites = intent.getBooleanExtra(SHOW_FAVORITES, false)
        val isShowingRecycleBin = intent.getBooleanExtra(SHOW_RECYCLE_BIN, false)
        mDirectory = when {
            isShowingFavorites -> FAVORITES
            isShowingRecycleBin -> RECYCLE_BIN
            else -> mPath.getParentPath()
        }
        binding.mediumViewerToolbar.title = mPath.getFilenameFromPath()
        startSharedElementIfAvailable()

        binding.viewPager.onGlobalLayout {
            if (!isDestroyed) {
                if (mMediaFiles.isNotEmpty()) {
                    gotMedia(mMediaFiles as ArrayList<ThumbnailItem>, refetchViewPagerPosition = true)
                    checkSlideshowOnEnter()
                }
            }
        }

        // show the selected image asap, while loading the rest in the background to allow swiping between them. Might be needed at third party intents
        if (mMediaFiles.isEmpty() && mPath.isNotEmpty() && mDirectory != FAVORITES) {
            val filename = mPath.getFilenameFromPath()
            val folder = mPath.getParentPath()
            val type = getTypeFromPath(mPath)
            val medium = Medium(null, filename, mPath, folder, 0, 0, 0, type, 0, false, 0L, 0L)
            mMediaFiles.add(medium)
            gotMedia(mMediaFiles as ArrayList<ThumbnailItem>, refetchViewPagerPosition = true)
        }

        refreshViewPager(true)
        binding.viewPager.offscreenPageLimit = 2

        if (config.blackBackground) {
            binding.fragmentHolder.background = Color.BLACK.toDrawable()
            binding.viewPager.background = Color.BLACK.toDrawable()
        }

        if (config.hideSystemUI) {
            binding.viewPager.onGlobalLayout {
                Handler().postDelayed({
                    fragmentClicked()
                }, HIDE_SYSTEM_UI_DELAY)
            }
        }

        if (
            intent.action == "com.android.camera.action.REVIEW"
            || intent.action == MediaStore.ACTION_REVIEW
        ) {
            ensureBackgroundThread {
                if (mediaDB.getMediaFromPath(mPath).isEmpty()) {
                    val filename = mPath.getFilenameFromPath()
                    val parent = mPath.getParentPath()
                    val type = getTypeFromPath(mPath)
                    val isFavorite = favoritesDB.isFavorite(mPath)
                    val duration = if (type == TYPE_VIDEOS) getDuration(mPath) ?: 0 else 0
                    val ts = System.currentTimeMillis()
                    val medium = Medium(null, filename, mPath, parent, ts, ts, File(mPath).length(), type, duration, isFavorite, 0, 0L)
                    mediaDB.insert(medium)
                }
            }
        }
    }

    private fun getTypeFromPath(path: String): Int {
        return when {
            path.isVideoFast() -> TYPE_VIDEOS
            path.isGif() -> TYPE_GIFS
            path.isSvg() -> TYPE_SVGS
            path.isRawFast() -> TYPE_RAWS
            path.isPortrait() -> TYPE_PORTRAITS
            else -> TYPE_IMAGES
        }
    }

    private fun initBottomActions() {
        initBottomActionButtons()
        initBottomActionsLayout()
    }

    private fun initFavorites() {
        ensureBackgroundThread {
            mFavoritePaths = getFavoritePaths()
        }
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

    private fun updatePagerItems(media: MutableList<Medium>) {
        val pagerAdapter = MyPagerAdapter(this, supportFragmentManager, media)
        if (!isDestroyed) {
            pagerAdapter.shouldInitFragment = mPos < 5
            binding.viewPager.apply {
                // must remove the listener before changing adapter, otherwise it might cause `mPos` to be set to 0
                removeOnPageChangeListener(this@ViewPagerActivity)
                adapter = pagerAdapter
                pagerAdapter.shouldInitFragment = true
                addOnPageChangeListener(this@ViewPagerActivity)
                currentItem = mPos
            }
        }
    }

    private fun checkSlideshowOnEnter() {
        if (intent.getBooleanExtra(SLIDESHOW_START_ON_ENTER, false)) {
            initSlideshow()
        }
    }

    private fun initSlideshow() {
        SlideshowDialog(this) {
            startSlideshow()
        }
    }

    private fun startSlideshow() {
        if (getMediaForSlideshow()) {
            binding.viewPager.onGlobalLayout {
                if (!isDestroyed) {
                    if (config.slideshowAnimation == SLIDESHOW_ANIMATION_FADE) {
                        binding.viewPager.setPageTransformer(false, FadePageTransformer())
                    }

                    hideSystemUI()
                    if (!mIsFullScreen) {
                        mIsFullScreen = true
                        fullscreenToggled()
                    }
                    mRandomSlideshowStopped = false
                    mSlideshowInterval = config.slideshowInterval
                    mSlideshowMoveBackwards = config.slideshowMoveBackwards
                    mIsSlideshowActive = true
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    scheduleSwipe()
                }
            }
        }
    }

    private fun goToNextMedium(forward: Boolean) {
        val oldPosition = binding.viewPager.currentItem
        val newPosition = if (forward) oldPosition + 1 else oldPosition - 1
        if (newPosition == -1 || newPosition > binding.viewPager.adapter!!.count - 1) {
            slideshowEnded(forward)
        } else {
            binding.viewPager.setCurrentItem(newPosition, false)
        }
    }

    private fun animatePagerTransition(forward: Boolean) {
        val oldPosition = binding.viewPager.currentItem
        val animator = ValueAnimator.ofInt(0, binding.viewPager.width)
        animator.addListener(object : Animator.AnimatorListener {
            override fun onAnimationEnd(animation: Animator) {
                if (binding.viewPager.isFakeDragging) {
                    try {
                        binding.viewPager.endFakeDrag()
                    } catch (ignored: Exception) {
                        stopSlideshow()
                    }

                    if (binding.viewPager.currentItem == oldPosition) {
                        slideshowEnded(forward)
                    }
                }
            }

            override fun onAnimationCancel(animation: Animator) {
                binding.viewPager.endFakeDrag()
            }

            override fun onAnimationStart(animation: Animator) {}

            override fun onAnimationRepeat(animation: Animator) {}
        })

        if (config.slideshowAnimation == SLIDESHOW_ANIMATION_SLIDE) {
            animator.interpolator = DecelerateInterpolator()
            animator.duration = SLIDESHOW_SLIDE_DURATION
        } else {
            animator.duration = SLIDESHOW_FADE_DURATION
        }

        animator.addUpdateListener(object : ValueAnimator.AnimatorUpdateListener {
            var oldDragPosition = 0
            override fun onAnimationUpdate(animation: ValueAnimator) {
                if (binding.viewPager.isFakeDragging == true) {
                    val dragPosition = animation.animatedValue as Int
                    val dragOffset = dragPosition - oldDragPosition
                    oldDragPosition = dragPosition
                    try {
                        binding.viewPager.fakeDragBy(dragOffset * (if (forward) -1f else 1f))
                    } catch (e: Exception) {
                        stopSlideshow()
                    }
                }
            }
        })

        binding.viewPager.beginFakeDrag()
        animator.start()
    }

    private fun slideshowEnded(forward: Boolean) {
        if (config.loopSlideshow) {
            if (forward) {
                binding.viewPager.setCurrentItem(0, false)
            } else {
                binding.viewPager.setCurrentItem(binding.viewPager.adapter!!.count - 1, false)
            }
        } else {
            stopSlideshow()
            toast(R.string.slideshow_ended)
        }
    }

    private fun stopSlideshow() {
        if (mIsSlideshowActive) {
            binding.viewPager.setPageTransformer(false, DefaultPageTransformer())
            mIsSlideshowActive = false
            showSystemUI()
            mSlideshowHandler.removeCallbacksAndMessages(null)
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            mAreSlideShowMediaVisible = false

            if (config.slideshowRandomOrder) {
                mRandomSlideshowStopped = true
            }
        }
    }

    private fun scheduleSwipe() {
        mSlideshowHandler.removeCallbacksAndMessages(null)
        if (mIsSlideshowActive) {
            if (getCurrentMedium()!!.isImage() || getCurrentMedium()!!.isGIF() || getCurrentMedium()!!.isPortrait()) {
                mSlideshowHandler.postDelayed({
                    if (mIsSlideshowActive && !isDestroyed) {
                        swipeToNextMedium()
                    }
                }, mSlideshowInterval * 1000L)
            } else {
                (getCurrentFragment() as? VideoFragment)!!.playVideo()
            }
        }
    }

    private fun swipeToNextMedium() {
        if (config.slideshowAnimation == SLIDESHOW_ANIMATION_NONE) {
            goToNextMedium(!mSlideshowMoveBackwards)
        } else {
            animatePagerTransition(!mSlideshowMoveBackwards)
        }
    }

    private fun getMediaForSlideshow(): Boolean {
        mSlideshowMedia = mMediaFiles.filter {
            it.isImage() || it.isPortrait() || (config.slideshowIncludeVideos && it.isVideo() || (config.slideshowIncludeGIFs && it.isGIF()))
        }.toMutableList()

        if (config.slideshowRandomOrder) {
            mSlideshowMedia.shuffle()
            mPos = 0
        } else {
            mPath = getCurrentPath()
            mPos = getPositionInList(mSlideshowMedia)
        }

        return if (mSlideshowMedia.isEmpty()) {
            toast(R.string.no_media_for_slideshow)
            false
        } else {
            updatePagerItems(mSlideshowMedia)
            mAreSlideShowMediaVisible = true
            true
        }
    }

    private fun moveFileTo() {
        handleDeletePasswordProtection {
            checkMediaManagementAndCopy(false)
        }
    }

    private fun checkMediaManagementAndCopy(isCopyOperation: Boolean) {
        handleMediaManagementPrompt {
            copyMoveTo(isCopyOperation)
        }
    }

    private fun copyMoveTo(isCopyOperation: Boolean) {
        val currPath = getCurrentPath()
        if (!isCopyOperation && currPath.startsWith(recycleBinPath)) {
            toast(org.fossify.commons.R.string.moving_recycle_bin_items_disabled, Toast.LENGTH_LONG)
            return
        }

        val fileDirItems = arrayListOf(FileDirItem(currPath, currPath.getFilenameFromPath()))
        tryCopyMoveFilesTo(fileDirItems, isCopyOperation) {
            val newPath = "$it/${currPath.getFilenameFromPath()}"
            rescanPaths(arrayListOf(newPath)) {
                fixDateTaken(arrayListOf(newPath), false)
            }

            config.tempFolderPath = ""
            if (!isCopyOperation) {
                refreshViewPager()
                updateFavoritePaths(fileDirItems, it)
            }
        }
    }

    private fun toggleFileVisibility(hide: Boolean, callback: (() -> Unit)? = null) {
        toggleFileVisibility(getCurrentPath(), hide) {
            val newFileName = it.getFilenameFromPath()
            binding.mediumViewerToolbar.title = newFileName

            getCurrentMedium()!!.apply {
                name = newFileName
                path = it
                getCurrentMedia()[mPos] = this
            }

            refreshMenuItems()
            callback?.invoke()
        }
    }

    private fun rotateImage(degrees: Int) {
        val currentPath = getCurrentPath()
        if (needsStupidWritePermissions(currentPath)) {
            handleSAFDialog(currentPath) {
                if (it) {
                    rotateBy(degrees)
                }
            }
        } else {
            rotateBy(degrees)
        }
    }

    private fun rotateBy(degrees: Int) {
        getCurrentPhotoFragment()?.rotateImageViewBy(degrees)
        refreshMenuItems()
    }

    private fun toggleOrientation(orientation: Int) {
        requestedOrientation = orientation
        mIsOrientationLocked = orientation != SCREEN_ORIENTATION_UNSPECIFIED
        refreshMenuItems()
    }

    private fun getChangeOrientationIcon(): Int {
        return if (mIsOrientationLocked) {
            if (requestedOrientation == SCREEN_ORIENTATION_PORTRAIT) {
                R.drawable.ic_orientation_portrait_vector
            } else {
                R.drawable.ic_orientation_landscape_vector
            }
        } else {
            R.drawable.ic_orientation_auto_vector
        }
    }

    private fun saveImageAs() {
        val currPath = getCurrentPath()
        SaveAsDialog(this, currPath, false) {
            val newPath = it
            handleSAFDialog(it) {
                if (!it) {
                    return@handleSAFDialog
                }

                toast(org.fossify.commons.R.string.saving)
                ensureBackgroundThread {
                    val photoFragment = getCurrentPhotoFragment() ?: return@ensureBackgroundThread
                    saveRotatedImageToFile(currPath, newPath, photoFragment.mCurrentRotationDegrees, true) {
                        toast(org.fossify.commons.R.string.file_saved)
                        getCurrentPhotoFragment()?.mCurrentRotationDegrees = 0
                        refreshMenuItems()
                    }
                }
            }
        }
    }

    private fun createShortcut() {
        val manager = getSystemService(ShortcutManager::class.java)
        if (manager.isRequestPinShortcutSupported) {
            val medium = getCurrentMedium() ?: return
            val path = medium.path
            val drawable = resources.getDrawable(R.drawable.shortcut_image).mutate()
            getShortcutImage(path, drawable) {
                val intent = Intent(this, ViewPagerActivity::class.java).apply {
                    putExtra(PATH, path)
                    putExtra(SHOW_ALL, config.showAll)
                    putExtra(SHOW_FAVORITES, path == FAVORITES)
                    putExtra(SHOW_RECYCLE_BIN, path == RECYCLE_BIN)
                    action = Intent.ACTION_VIEW
                    flags = flags or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }

                val shortcut = ShortcutInfo.Builder(this, path)
                    .setShortLabel(medium.name)
                    .setIcon(Icon.createWithBitmap(drawable.convertToBitmap()))
                    .setIntent(intent)
                    .build()

                manager.requestPinShortcut(shortcut, null)
            }
        }
    }

    private fun getCurrentPhotoFragment() = getCurrentFragment() as? PhotoFragment

    private fun getPortraitPath() = intent.getStringExtra(PORTRAIT_PATH) ?: ""

    private fun isShowHiddenFlagNeeded(): Boolean {
        val file = File(mPath)
        if (file.isHidden) {
            return true
        }

        var parent = file.parentFile ?: return false
        while (true) {
            if (parent.isHidden || parent.list()?.any { it.startsWith(NOMEDIA) } == true) {
                return true
            }

            if (parent.absolutePath == "/") {
                break
            }
            parent = parent.parentFile ?: return false
        }

        return false
    }

    private fun getCurrentFragment() = (binding.viewPager.adapter as? MyPagerAdapter)?.getCurrentFragment(binding.viewPager.currentItem)

    private fun showProperties() {
        if (getCurrentMedium() != null) {
            showDetailsSheet(HxInfoSheetLayout.Level.LEVEL_TWO)
        }
    }

    private fun initBottomActionsLayout() {
        val isVideo = getCurrentMedium()?.isVideo() == true
        if (config.bottomActions && !isVideo) {
            binding.bottomActions.root.beVisible()
        } else {
            binding.bottomActions.root.beGone()
        }
    }

    private fun initBottomActionButtons() {
        val currentMedium = getCurrentMedium()
        val visibleBottomActions = if (config.bottomActions) config.visibleBottomActions else 0
        binding.bottomActions.bottomFavorite.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_TOGGLE_FAVORITE != 0 && currentMedium?.getIsInRecycleBin() == false)
        binding.bottomActions.bottomFavorite.setOnLongClickListener { toast(R.string.toggle_favorite); true }
        binding.bottomActions.bottomFavorite.setOnClickListener {
            toggleFavorite()
        }

        binding.bottomActions.bottomEdit.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_EDIT != 0 && currentMedium?.isSVG() == false)
        binding.bottomActions.bottomEdit.setOnLongClickListener { toast(R.string.edit); true }
        binding.bottomActions.bottomEdit.setOnClickListener {
            openEditor(getCurrentPath())
        }

        binding.bottomActions.bottomShare.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_SHARE != 0)
        binding.bottomActions.bottomShare.setOnLongClickListener { toast(org.fossify.commons.R.string.share); true }
        binding.bottomActions.bottomShare.setOnClickListener {
            shareMediumPath(getCurrentPath())
        }

        binding.bottomActions.bottomDelete.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_DELETE != 0)
        binding.bottomActions.bottomDelete.setOnLongClickListener { toast(org.fossify.commons.R.string.delete); true }
        binding.bottomActions.bottomDelete.setOnClickListener {
            checkDeleteConfirmation()
        }

        binding.bottomActions.bottomRotate.beVisibleIf(config.visibleBottomActions and BOTTOM_ACTION_ROTATE != 0 && getCurrentMedium()?.isImage() == true)
        binding.bottomActions.bottomRotate.setOnLongClickListener { toast(R.string.rotate); true }
        binding.bottomActions.bottomRotate.setOnClickListener {
            rotateImage(90)
        }

        binding.bottomActions.bottomProperties.applyColorFilter(hxPalette().text)
        binding.bottomActions.bottomProperties.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_PROPERTIES != 0)
        binding.bottomActions.bottomProperties.setOnLongClickListener { toast(org.fossify.commons.R.string.properties); true }
        binding.bottomActions.bottomProperties.setOnClickListener {
            showProperties()
        }

        binding.bottomActions.bottomChangeOrientation.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_CHANGE_ORIENTATION != 0)
        binding.bottomActions.bottomChangeOrientation.setOnLongClickListener { toast(R.string.change_orientation); true }
        binding.bottomActions.bottomChangeOrientation.setOnClickListener {
            requestedOrientation = when (requestedOrientation) {
                SCREEN_ORIENTATION_PORTRAIT -> SCREEN_ORIENTATION_LANDSCAPE
                SCREEN_ORIENTATION_LANDSCAPE -> SCREEN_ORIENTATION_REVERSE_LANDSCAPE
                SCREEN_ORIENTATION_REVERSE_LANDSCAPE -> SCREEN_ORIENTATION_UNSPECIFIED
                else -> SCREEN_ORIENTATION_PORTRAIT
            }
            mIsOrientationLocked = requestedOrientation != SCREEN_ORIENTATION_UNSPECIFIED
            updateBottomActionIcons(currentMedium)
        }

        binding.bottomActions.bottomSlideshow.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_SLIDESHOW != 0)
        binding.bottomActions.bottomSlideshow.setOnLongClickListener { toast(R.string.slideshow); true }
        binding.bottomActions.bottomSlideshow.setOnClickListener {
            initSlideshow()
        }

        binding.bottomActions.bottomShowOnMap.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_SHOW_ON_MAP != 0)
        binding.bottomActions.bottomShowOnMap.setOnLongClickListener { toast(R.string.show_on_map); true }
        binding.bottomActions.bottomShowOnMap.setOnClickListener {
            showFileOnMap(getCurrentPath())
        }

        binding.bottomActions.bottomToggleFileVisibility.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_TOGGLE_VISIBILITY != 0)
        binding.bottomActions.bottomToggleFileVisibility.setOnLongClickListener {
            toast(if (currentMedium?.isHidden() == true) org.fossify.commons.R.string.unhide else org.fossify.commons.R.string.hide); true
        }

        binding.bottomActions.bottomToggleFileVisibility.setOnClickListener {
            currentMedium?.apply {
                toggleFileVisibility(!isHidden()) {
                    updateBottomActionIcons(currentMedium)
                }
            }
        }

        binding.bottomActions.bottomRename.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_RENAME != 0 && currentMedium?.getIsInRecycleBin() == false)
        binding.bottomActions.bottomRename.setOnLongClickListener { toast(org.fossify.commons.R.string.rename); true }
        binding.bottomActions.bottomRename.setOnClickListener {
            checkMediaManagementAndRename()
        }

        binding.bottomActions.bottomSetAs.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_SET_AS != 0)
        binding.bottomActions.bottomSetAs.setOnLongClickListener { toast(org.fossify.commons.R.string.set_as); true }
        binding.bottomActions.bottomSetAs.setOnClickListener {
            setAs(getCurrentPath())
        }

        binding.bottomActions.bottomCopy.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_COPY != 0)
        binding.bottomActions.bottomCopy.setOnLongClickListener { toast(org.fossify.commons.R.string.copy); true }
        binding.bottomActions.bottomCopy.setOnClickListener {
            checkMediaManagementAndCopy(true)
        }

        binding.bottomActions.bottomMove.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_MOVE != 0)
        binding.bottomActions.bottomMove.setOnLongClickListener { toast(org.fossify.commons.R.string.move); true }
        binding.bottomActions.bottomMove.setOnClickListener {
            moveFileTo()
        }

        binding.bottomActions.bottomResize.beVisibleIf(visibleBottomActions and BOTTOM_ACTION_RESIZE != 0 && currentMedium?.isImage() == true)
        binding.bottomActions.bottomResize.setOnLongClickListener { toast(org.fossify.commons.R.string.resize); true }
        binding.bottomActions.bottomResize.setOnClickListener {
            resizeImage()
        }

        listOf(
            binding.bottomActions.bottomFavorite,
            binding.bottomActions.bottomEdit,
            binding.bottomActions.bottomShare,
            binding.bottomActions.bottomDelete,
            binding.bottomActions.bottomRotate,
            binding.bottomActions.bottomProperties,
            binding.bottomActions.bottomChangeOrientation,
            binding.bottomActions.bottomSlideshow,
            binding.bottomActions.bottomShowOnMap,
            binding.bottomActions.bottomToggleFileVisibility,
            binding.bottomActions.bottomRename,
            binding.bottomActions.bottomSetAs,
            binding.bottomActions.bottomCopy,
            binding.bottomActions.bottomMove,
            binding.bottomActions.bottomResize
        ).forEach {
            it.applyColorFilter(hxPalette().text)
            it.applyPressScale()
        }
    }

    private fun updateViewerChromeColors() {
        val palette = hxPalette()
        val density = resources.displayMetrics.density
        binding.bottomActions.bottomActionsWrapper.background = palette.roundedDrawable(
            fillColor = palette.surfaceFill(0.92f),
            cornerRadiusPx = 999f * density,
            strokeColor = palette.border,
            strokeWidthPx = density,
        )
        infoSheet.background = palette.roundedDrawable(
            fillColor = palette.surfaceFill(0.96f),
            cornerRadiusPx = 28f * density,
            strokeColor = palette.border,
            strokeWidthPx = density,
            topOnly = true,
        )
        infoSheet.clipToOutline = true
        binding.mediaDetailsSheet.detailsDate.setTextColor(palette.text)
        binding.mediaDetailsSheet.detailsEdit.setTextColor(palette.accent)
        binding.mediaDetailsSheet.detailsName.setTextColor(palette.muted)
        binding.mediaDetailsSheet.detailsInfo.setTextColor(palette.muted)
        binding.mediaDetailsSheet.detailsHandle.backgroundTintList =
            android.content.res.ColorStateList.valueOf(palette.fill(palette.text, 0.35f))
        binding.mediaDetailsSheet.detailsEdit.background = palette.rippleDrawable(
            fillAlpha = 0.35f,
            bordered = false,
            density = density,
        )
    }

    private fun applyViewerToolbarAppearance() {
        mToolbarBlur?.setTargets(emptyList())
        mToolbarBlur?.refresh()
        if (mToolbarVideoStyleActive) {
            HxVideoControlsStyler.applyToolbar(
                context = this,
                binding = binding.bottomActions,
                style = HxVideoControlsStyle.TRANSPARENT,
                opacityPercent = 92,
                resetToPlain = true,
            )
            mToolbarVideoStyleActive = false
        }
        initBottomActionsLayout()
    }

    private fun updateBottomActionIcons(medium: Medium?) {
        if (medium == null) {
            return
        }

        val iconColor = if (medium.isVideo()) Color.WHITE else hxPalette().text
        val favoriteIcon =
            if (medium.isFavorite) R.drawable.ic_star_vector else R.drawable.ic_star_outline_vector
        binding.bottomActions.bottomFavorite.swapIcon(favoriteIcon, iconColor)

        val hideIcon =
            if (medium.isHidden()) R.drawable.ic_visibility_filled_vector else R.drawable.ic_visibility_off_vector
        binding.bottomActions.bottomToggleFileVisibility.swapIcon(hideIcon, iconColor)

        binding.bottomActions.bottomRotate.beVisibleIf(config.visibleBottomActions and BOTTOM_ACTION_ROTATE != 0 && getCurrentMedium()?.isImage() == true)
        binding.bottomActions.bottomChangeOrientation.swapIcon(getChangeOrientationIcon(), iconColor)
    }

    private fun toggleFavorite() {
        val medium = getCurrentMedium() ?: return
        medium.isFavorite = !medium.isFavorite
        ensureBackgroundThread {
            updateFavorite(medium.path, medium.isFavorite)
            if (medium.isFavorite) {
                mFavoritePaths.add(medium.path)
            } else {
                mFavoritePaths.remove(medium.path)
            }

            runOnUiThread {
                refreshMenuItems()
            }
        }
    }

    private fun printFile() {
        sendPrintIntent(getCurrentPath())
    }

    private fun sendPrintIntent(path: String) {
        val printHelper = PrintHelper(this)
        printHelper.scaleMode = PrintHelper.SCALE_MODE_FIT
        printHelper.orientation = SCREEN_ORIENTATION_PORTRAIT

        try {
            val resolution = path.getImageResolution(this)
            if (resolution == null) {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
                return
            }

            var requestedWidth = resolution.x
            var requestedHeight = resolution.y

            if (requestedWidth >= MAX_PRINT_SIDE_SIZE) {
                requestedHeight = (requestedHeight / (requestedWidth / MAX_PRINT_SIDE_SIZE.toFloat())).toInt()
                requestedWidth = MAX_PRINT_SIDE_SIZE
            } else if (requestedHeight >= MAX_PRINT_SIDE_SIZE) {
                requestedWidth = (requestedWidth / (requestedHeight / MAX_PRINT_SIDE_SIZE.toFloat())).toInt()
                requestedHeight = MAX_PRINT_SIDE_SIZE
            }

            val options = RequestOptions()
                .skipMemoryCache(true)
                .diskCacheStrategy(DiskCacheStrategy.NONE)

            Glide.with(this)
                .asBitmap()
                .load(path)
                .apply(options)
                .listener(object : RequestListener<Bitmap> {
                    override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Bitmap>, isFirstResource: Boolean): Boolean {
                        showErrorToast(e?.localizedMessage ?: "")
                        return false
                    }

                    override fun onResourceReady(
                        bitmap: Bitmap,
                        model: Any,
                        target: Target<Bitmap>,
                        dataSource: DataSource,
                        isFirstResource: Boolean,
                    ): Boolean {
                        printHelper.printBitmap(path.getFilenameFromPath(), bitmap)
                        return false
                    }
                }).submit(requestedWidth, requestedHeight)
        } catch (e: Exception) {
        }
    }

    private fun restoreFile() {
        restoreRecycleBinPath(getCurrentPath()) {
            refreshViewPager()
        }
    }

    private fun resizeImage() {
        val oldPath = getCurrentPath()
        launchResizeImageDialog(oldPath)
    }

    private fun convertImage() {
        val path = getCurrentPath()
        if (path.isEmpty()) return
        launchConvertImagesDialog(listOf(path)) {
            mPos = -1
            mPrevHashcode = 0
            refreshViewPager()
        }
    }

    private fun compressImage() {
        val medium = getCurrentMedium() ?: return
        if (!medium.path.isCompressibleImage()) {
            toast(R.string.unsupported_compression)
            return
        }
        launchCompressImagesDialog(listOf(medium.path)) {
            mPos = -1
            mPrevHashcode = 0
            refreshViewPager()
        }
    }

    private fun copyImageToClipboard() {
        val clipboard = getSystemService(ClipboardManager::class.java) as ClipboardManager

        val imagePath = getCurrentMedium()?.path ?: return
        val clip = ClipData.newUri(contentResolver, "Image", getFinalUriFromPath(imagePath, BuildConfig.APPLICATION_ID))
        clipboard.setPrimaryClip(clip)
    }

    private fun checkDeleteConfirmation() {
        if (getCurrentMedium() == null) {
            return
        }

        handleMediaManagementPrompt {
            if (config.isDeletePasswordProtectionOn) {
                handleDeletePasswordProtection {
                    deleteConfirmed()
                }
            } else if (config.skipDeleteConfirmation) {
                deleteConfirmed()
            } else {
                askConfirmDelete()
            }
        }
    }

    private fun askConfirmDelete() {
        val fileDirItem = getCurrentMedium()?.toFileDirItem() ?: return
        val size = fileDirItem.getProperSize(this, countHidden = true).formatSize()
        val filename = "\"${getCurrentPath().getFilenameFromPath()}\""
        val filenameAndSize = "$filename ($size)"
        val isInRecycleBin = getCurrentMedium()!!.getIsInRecycleBin()

        val baseString = if (config.useRecycleBin && !isInRecycleBin) {
            org.fossify.commons.R.string.move_to_recycle_bin_confirmation
        } else {
            org.fossify.commons.R.string.deletion_confirmation
        }

        val message = String.format(resources.getString(baseString), filenameAndSize)

        DeleteWithRememberDialog(this, message) {
            deleteConfirmed()
        }
    }

    private fun deleteConfirmed() {
        val currentMedium = getCurrentMedium()
        val path = currentMedium?.path ?: return
        if (getIsPathDirectory(path) || !path.isHarrixMediaFile()) {
            return
        }

        val fileDirItem = currentMedium.toFileDirItem()
        if (config.useRecycleBin && !getCurrentMedium()!!.getIsInRecycleBin()) {
            checkManageMediaOrHandleSAFDialogSdk30(fileDirItem.path) {
                if (!it) {
                    return@checkManageMediaOrHandleSAFDialogSdk30
                }

                mIgnoredPaths.add(fileDirItem.path)
                val media = mMediaFiles.filter { !mIgnoredPaths.contains(it.path) } as ArrayList<Medium>
                if (media.isNotEmpty()) {
                    runOnUiThread {
                        refreshUI(media, false)
                    }
                }

                if (media.size == 1) {
                    onPageSelected(0)
                }

                movePathsInRecycleBin(arrayListOf(path)) {
                    if (it) {
                        tryDeleteFileDirItem(fileDirItem, false, false) {
                            mIgnoredPaths.remove(fileDirItem.path)
                            if (media.isEmpty()) {
                                deleteDirectoryIfEmpty()
                                finish()
                            }
                        }
                    } else {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                    }
                }
            }
        } else {
            handleDeletion(fileDirItem)
        }
    }

    private fun handleDeletion(fileDirItem: FileDirItem) {
        checkManageMediaOrHandleSAFDialogSdk30(fileDirItem.path) {
            if (!it) {
                return@checkManageMediaOrHandleSAFDialogSdk30
            }

            mIgnoredPaths.add(fileDirItem.path)
            val media = mMediaFiles.filter { !mIgnoredPaths.contains(it.path) } as ArrayList<Medium>
            if (media.isNotEmpty()) {
                runOnUiThread {
                    refreshUI(media, false)
                }
            }

            if (media.size == 1) {
                onPageSelected(0)
            }

            tryDeleteFileDirItem(fileDirItem, false, true) {
                mIgnoredPaths.remove(fileDirItem.path)
                if (media.isEmpty()) {
                    deleteDirectoryIfEmpty()
                    finish()
                }
            }
        }
    }

    private fun isDirEmpty(media: ArrayList<Medium>): Boolean {
        return if (media.isEmpty()) {
            deleteDirectoryIfEmpty()
            finish()
            true
        } else {
            false
        }
    }

    private fun checkMediaManagementAndRename() {
        handleMediaManagementPrompt {
            renameFile()
        }
    }

    private fun renameFile() {
        val oldPath = getCurrentPath()

        val isSDOrOtgRootFolder = isAStorageRootFolder(oldPath.getParentPath()) && !oldPath.startsWith(internalStoragePath)
        if (isRPlus() && isSDOrOtgRootFolder && !isExternalStorageManager()) {
            toast(org.fossify.commons.R.string.rename_in_sd_card_system_restriction, Toast.LENGTH_LONG)
            return
        }

        RenameItemDialog(this, oldPath) { newPath ->
            val renamedMedium = getCurrentMedia().firstOrNull { it.path == oldPath }
            if (renamedMedium != null) {
                renamedMedium.path = newPath
                renamedMedium.name = newPath.getFilenameFromPath()
            }
            if (mPath == oldPath) {
                mPath = newPath
            }
            ensureBackgroundThread {
                updateDBMediaPath(oldPath, newPath)
            }
            updateActionbarTitle()
            refreshMenuItems()
            if (mDetailsSheetVisible) {
                refreshDetailsForCurrentMedium()
            }
        }
    }

    private fun refreshViewPager(refetchPosition: Boolean = false) {
        val isRandomSorting = config.getFolderSorting(mDirectory) and SORT_BY_RANDOM != 0
        if (!isRandomSorting || isExternalIntent()) {
            GetMediaAsynctask(applicationContext, mDirectory, isPickImage = false, isPickVideo = false, showAll = mShowAll) {
                gotMedia(it, refetchViewPagerPosition = refetchPosition)
            }.execute()
        }
    }

    private fun gotMedia(thumbnailItems: ArrayList<ThumbnailItem>, ignorePlayingVideos: Boolean = false, refetchViewPagerPosition: Boolean = false) {
        val media = thumbnailItems.asSequence().filter {
            it is Medium && !mIgnoredPaths.contains(it.path)
        }.map { it as Medium }.toMutableList() as ArrayList<Medium>

        if (isDirEmpty(media) || media.hashCode() == mPrevHashcode) {
            return
        }

        val isPlaying = (getCurrentFragment() as? VideoFragment)?.mIsPlaying == true
        if (!ignorePlayingVideos && isPlaying && !isExternalIntent()) {
            return
        }

        refreshUI(media, refetchViewPagerPosition)
    }

    private fun refreshUI(media: ArrayList<Medium>, refetchViewPagerPosition: Boolean) {
        mPrevHashcode = media.hashCode()
        mMediaFiles = media

        if (refetchViewPagerPosition || mPos == -1) {
            mPos = getPositionInList(media)
            if (mPos == -1) {
                min(mPos, media.lastIndex)
            }
        }

        updateActionbarTitle()
        updatePagerItems(mMediaFiles.toMutableList())

        refreshMenuItems()
        checkOrientation()
        initBottomActions()
        applyViewerToolbarAppearance()
        if (mDetailsSheetVisible) {
            refreshDetailsForCurrentMedium()
        }
    }

    private fun getPositionInList(items: MutableList<Medium>): Int {
        mPos = 0
        for ((i, medium) in items.withIndex()) {
            val portraitPath = getPortraitPath()
            if (portraitPath != "") {
                val portraitPaths = File(portraitPath).parentFile?.list()
                if (portraitPaths != null) {
                    for (path in portraitPaths) {
                        if (medium.name == path) {
                            return i
                        }
                    }
                }
            } else if (medium.path.equals(mPath, true)) {
                return i
            }
        }
        return mPos
    }

    private fun deleteDirectoryIfEmpty() {
        if (config.deleteEmptyFolders) {
            val fileDirItem = FileDirItem(mDirectory, mDirectory.getFilenameFromPath(), File(mDirectory).isDirectory)
            if (!fileDirItem.isDownloadsFolder() && fileDirItem.isDirectory) {
                ensureBackgroundThread {
                    if (fileDirItem.getProperFileCount(this, true) == 0) {
                        tryDeleteFileDirItem(fileDirItem, true, true)
                        scanPathRecursively(mDirectory)
                    }
                }
            }
        }
    }

    @SuppressLint("SourceLockedOrientationActivity")
    private fun checkOrientation() {
        if (!mIsOrientationLocked && config.screenRotation == ROTATE_BY_ASPECT_RATIO) {
            var flipSides = false
            try {
                val pathToLoad = getCurrentPath()
                val exif = ExifInterface(pathToLoad)
                val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, -1)
                flipSides = orientation == ExifInterface.ORIENTATION_ROTATE_90 || orientation == ExifInterface.ORIENTATION_ROTATE_270
            } catch (e: Exception) {
            }
            val resolution = applicationContext.getResolution(getCurrentPath()) ?: return
            val width = if (flipSides) resolution.y else resolution.x
            val height = if (flipSides) resolution.x else resolution.y
            if (width > height) {
                requestedOrientation = SCREEN_ORIENTATION_LANDSCAPE
            } else if (width < height) {
                requestedOrientation = SCREEN_ORIENTATION_PORTRAIT
            }
        }
    }

    override fun fragmentClicked() {
        if (isDetailsSheetVisible()) {
            hideDetailsSheet()
            return
        }
        mIsFullScreen = !mIsFullScreen
        checkSystemUI()
        fullscreenToggled()
    }

    override fun rotateCurrentMediaOrientation() {
        val toLandscape = resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        toggleOrientation(if (toLandscape) SCREEN_ORIENTATION_LANDSCAPE else SCREEN_ORIENTATION_PORTRAIT)
    }

    override fun shareCurrentMedia() {
        shareMediumPath(getCurrentPath())
    }

    override fun editCurrentMedia() {
        openEditor(getCurrentPath())
    }

    override fun deleteCurrentMedia() {
        checkDeleteConfirmation()
    }

    override fun moveCurrentMedia() {
        moveFileTo()
    }

    override fun isDetailsSheetVisible(): Boolean =
        mDetailsSheetVisible || infoSheet.isOpenOrAnimating

    override fun onSwipeDown(): Boolean = false

    override fun onDetailsSheetContentDragStart(): Boolean {
        if (isFinishing || isDestroyed || !infoSheet.isOpenOrAnimating) return false
        return infoSheet.beginContentSheetDrag()
    }

    override fun onDetailsSheetContentDrag(deltaY: Float) {
        if (isFinishing || isDestroyed) return
        infoSheet.dragContentSheetBy(deltaY)
    }

    override fun onDetailsSheetContentDragEnd(deltaY: Float, velocityY: Float, canceled: Boolean) {
        if (isFinishing || isDestroyed) return
        infoSheet.endContentSheetDrag(deltaY, velocityY, canceled)
    }

    override fun onDetailsSheetSwipeUpStart(): Boolean {
        if (!config.showExtendedDetails || isFinishing || isDestroyed) return false
        val sheet = infoSheet
        if (sheet.isOpenOrAnimating) return false
        val medium = getCurrentMedium() ?: return false
        updateViewerChromeColors()
        bindDetailsQuick(medium)
        sheet.beginExternalSwipeUp()
        mDetailsSheetVisible = true
        loadFullDetails(medium)
        return true
    }

    override fun onDetailsSheetSwipeUpDrag(distanceUp: Float, velocityUp: Float) {
        if (isFinishing || isDestroyed) return
        infoSheet.updateExternalSwipeUp(distanceUp)
    }

    override fun onDetailsSheetSwipeUpEnd(distanceUp: Float, velocityUp: Float, canceled: Boolean) {
        if (isFinishing || isDestroyed) return
        infoSheet.endExternalSwipeUp(distanceUp, velocityUp, canceled)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDetailsSheet() {
        val sheet = infoSheet
        val density = resources.displayMetrics.density
        val basePadStart = sheet.paddingStart
        val basePadEnd = sheet.paddingEnd
        val basePadBottom = sheet.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(sheet) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(
                basePadStart + bars.left,
                view.paddingTop,
                basePadEnd + bars.right,
                basePadBottom + bars.bottom,
            )
            sheet.topClearancePx = bars.top + (24f * density).toInt()
            insets
        }

        sheet.onVisualPositionChanged = { position ->
            if (!isFinishing && !isDestroyed) {
                mDetailsSheetVisible = position > 0.0001f ||
                    sheet.currentLevel != HxInfoSheetLayout.Level.CLOSED
                applySheetChromeFade(position)
            }
        }
        sheet.onLevelSettled = { level ->
            if (!isFinishing && !isDestroyed) {
                mDetailsSheetVisible = level != HxInfoSheetLayout.Level.CLOSED
                if (level == HxInfoSheetLayout.Level.CLOSED) {
                    applySheetChromeFade(0f)
                    mToolbarBlur?.refresh()
                }
            }
        }

        binding.mediaDetailsSheet.detailsEdit.setOnClickListener { editCurrentDateTime() }
        binding.mediaDetailsSheet.detailsDate.setOnClickListener { editCurrentDateTime() }

        val nameDoubleTapDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isDetailsSheetVisible()) {
                    checkMediaManagementAndRename()
                }
                return true
            }
        })
        binding.mediaDetailsSheet.detailsName.setOnTouchListener { _, event ->
            nameDoubleTapDetector.onTouchEvent(event)
            true
        }
    }

    private fun applySheetChromeFade(sheetPosition: Float) {
        val hidden = sheetPosition.coerceIn(0f, 1f)
        val reveal = 1f - hidden
        val actions = binding.bottomActions.root
        val isVideo = getCurrentMedium()?.isVideo() == true
        actions.animate().cancel()
        val baseAlpha = if (config.bottomActions && !mIsFullScreen && !isVideo) 1f else 0f
        actions.alpha = baseAlpha * reveal
        if (!mIsFullScreen && !isVideo) {
            actions.translationY = 0f
            if (reveal > 0.999f && config.bottomActions) {
                actions.visibility = View.VISIBLE
            }
        } else if (isVideo) {
            actions.visibility = View.GONE
        }
        actions.isClickable = baseAlpha > 0f && reveal > 0.99f
        (getCurrentFragment() as? VideoFragment)?.setSheetChromeFade(hidden)
        mToolbarBlur?.refresh()
    }

    private fun refreshDetailsForCurrentMedium() {
        if (!isDetailsSheetVisible()) return
        val medium = getCurrentMedium()
        if (medium == null) {
            hideDetailsSheet(true)
            return
        }
        bindDetailsQuick(medium)
        loadFullDetails(medium)
    }

    private fun showDetailsSheet(initialLevel: HxInfoSheetLayout.Level = HxInfoSheetLayout.Level.LEVEL_ONE) {
        if (isFinishing || isDestroyed) return
        val medium = getCurrentMedium() ?: return
        val sheet = infoSheet
        if (sheet.isOpenOrAnimating) {
            if (initialLevel == HxInfoSheetLayout.Level.LEVEL_TWO) {
                sheet.animateToLevel(HxInfoSheetLayout.Level.LEVEL_TWO)
            }
            loadFullDetails(medium)
            return
        }
        mDetailsSheetVisible = true
        updateViewerChromeColors()
        bindDetailsQuick(medium)
        populateDetailProperties(emptyList())
        sheet.animateToLevel(initialLevel)
        loadFullDetails(medium)
    }

    private fun hideDetailsSheet(immediate: Boolean = false) {
        val sheet = infoSheet
        if (!mDetailsSheetVisible && !sheet.isOpenOrAnimating) return
        ++mDetailsRequestId
        if (immediate || !HxMotion.animationsEnabled(this)) {
            sheet.setLevelImmediate(HxInfoSheetLayout.Level.CLOSED)
            mDetailsSheetVisible = false
            applySheetChromeFade(0f)
            return
        }
        sheet.animateToLevel(HxInfoSheetLayout.Level.CLOSED)
    }

    private fun formatDetailsDateTime(timestamp: Long): String {
        if (timestamp <= 0L) return ""
        return timestamp.formatDate(this)
    }

    private fun bindDetailsQuick(medium: Medium) {
        if (isFinishing || isDestroyed) return
        val file = File(medium.path)
        val timestamp = file.lastModified().takeIf { it > 0L } ?: medium.modified
        val size = file.length().takeIf { it > 0L } ?: medium.size
        binding.mediaDetailsSheet.apply {
            detailsDate.text = formatDetailsDateTime(timestamp)
            detailsName.text = medium.name.ifEmpty { file.name }
            detailsInfo.text = if (size > 0L) size.formatSize() else ""
        }
    }

    private fun populateDetailProperties(properties: List<MediaProperty>) {
        val container = binding.mediaDetailsSheet.detailsPropertiesContainer
        container.removeAllViews()
        val palette = hxPalette()
        val density = resources.displayMetrics.density
        val labelTypeface = ResourcesCompat.getFont(this, R.font.manrope_semibold)
        val valueTypeface = ResourcesCompat.getFont(this, R.font.manrope_regular)
        properties.forEachIndexed { index, property ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, (9f * density).toInt(), 0, (9f * density).toInt())
            }
            val label = TextView(this).apply {
                text = getString(property.labelRes)
                setTextColor(palette.muted)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
                letterSpacing = 0.05f
                typeface = labelTypeface
            }
            val value = TextView(this).apply {
                text = property.value
                setTextColor(palette.text)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(0f, 1.16f)
                typeface = valueTypeface
            }
            row.addView(label)
            row.addView(value)
            container.addView(row)
            if (index < properties.lastIndex) {
                val divider = View(this).apply {
                    setBackgroundColor(palette.fill(palette.text, 0.08f))
                }
                container.addView(
                    divider,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (1f * density).toInt().coerceAtLeast(1)
                    )
                )
            }
        }
        infoSheet.onContentChanged()
    }

    private fun loadFullDetails(medium: Medium) {
        if (isFinishing || isDestroyed) return
        val requestId = ++mDetailsRequestId
        val appContext = applicationContext
        ensureBackgroundThread {
            val details = runCatching { MediaDetails.build(appContext, medium) }.getOrNull()
                ?: return@ensureBackgroundThread
            runOnUiThread {
                if (isFinishing || isDestroyed || !mDetailsSheetVisible) return@runOnUiThread
                if (requestId != mDetailsRequestId) return@runOnUiThread
                if (getCurrentMedium()?.path != medium.path) return@runOnUiThread
                binding.mediaDetailsSheet.apply {
                    detailsDate.text = details.dateText(this@ViewPagerActivity)
                    detailsName.text = details.name
                    detailsInfo.text = details.infoLine
                }
                populateDetailProperties(details.properties)
            }
        }
    }

    private fun editCurrentDateTime() {
        if (isFinishing || isDestroyed) return
        val medium = getCurrentMedium() ?: return
        val file = File(medium.path)
        val currentTimestamp = file.lastModified().takeIf { it > 0L }
            ?: medium.modified.takeIf { it > 0L }
            ?: System.currentTimeMillis()
        val calendar = Calendar.getInstance().apply { timeInMillis = currentTimestamp }
        val datePicker = DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                val timePicker = TimePickerDialog(
                    this,
                    { _, hour, minute ->
                        val updated = Calendar.getInstance().apply {
                            timeInMillis = currentTimestamp
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hour)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        applyNewDateTime(medium, updated)
                    },
                    calendar.get(Calendar.HOUR_OF_DAY),
                    calendar.get(Calendar.MINUTE),
                    DateFormat.is24HourFormat(this)
                )
                timePicker.show()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        datePicker.setTitle(getString(R.string.edit_date_and_time))
        datePicker.show()
    }

    private fun applyNewDateTime(medium: Medium, timestamp: Long) {
        val path = medium.path
        val appContext = applicationContext
        ensureBackgroundThread {
            runCatching { appContext.updateLastModified(path, timestamp) }
            medium.modified = timestamp
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (getCurrentMedium()?.path == path && mDetailsSheetVisible) {
                    binding.mediaDetailsSheet.detailsDate.text = formatDetailsDateTime(timestamp)
                    loadFullDetails(medium)
                }
            }
        }
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (infoSheet.handleBack()) {
            return
        }
        super.onBackPressed()
    }

    override fun videoEnded(): Boolean {
        if (mIsSlideshowActive) {
            swipeToNextMedium()
        }
        return mIsSlideshowActive
    }

    override fun isSlideShowActive() = mIsSlideshowActive

    override fun isFullScreen() = mIsFullScreen

    override fun goToPrevItem() {
        binding.viewPager.setCurrentItem(binding.viewPager.currentItem - 1, false)
        checkOrientation()
    }

    override fun goToNextItem() {
        binding.viewPager.setCurrentItem(binding.viewPager.currentItem + 1, false)
        checkOrientation()
    }

    override fun launchViewVideoIntent(path: String) {
        hideKeyboard()
        ensureBackgroundThread {
            val newUri = getFinalUriFromPath(path, BuildConfig.APPLICATION_ID) ?: return@ensureBackgroundThread
            val mimeType = getUriMimeType(path, newUri)
            Intent().apply {
                action = Intent.ACTION_VIEW
                setDataAndType(newUri, mimeType)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(IS_FROM_GALLERY, true)
                putExtra(REAL_FILE_PATH, path)
                putExtra(SHOW_PREV_ITEM, binding.viewPager.currentItem != 0)
                putExtra(SHOW_NEXT_ITEM, binding.viewPager.currentItem != mMediaFiles.lastIndex)

                try {
                    startActivityForResult(this, REQUEST_VIEW_VIDEO)
                } catch (e: ActivityNotFoundException) {
                    if (!tryGenericMimeType(this, mimeType, newUri)) {
                        toast(org.fossify.commons.R.string.no_app_found)
                    }
                } catch (e: Exception) {
                    showErrorToast(e)
                }
            }
        }
    }

    private fun checkSystemUI() {
        if (mIsFullScreen) {
            hideSystemUI()
        } else {
            stopSlideshow()
            showSystemUI()
        }
    }

    private fun startSharedElementIfAvailable() {
        // The thumbnail snapshot only pre-warmed Glide's cache. Rendering it as a scaled
        // CENTER_CROP overlay made the viewer visibly zoom past the photo before fading
        // back, so opening now relies on the normal fast cross-fade into the loaded image.
        HxSharedElement.takeFor(mPath)
    }

    fun onViewerImageReady(path: String, isFirstResource: Boolean) {
        // Kept for the fragment callback; no shared-element overlay to fade anymore.
    }

    private fun fullscreenToggled() {
        binding.viewPager.adapter?.let {
            (it as MyPagerAdapter).toggleFullscreen(mIsFullScreen)
            val showChrome = !mIsFullScreen
            val isVideo = getCurrentMedium()?.isVideo() == true
            val density = resources.displayMetrics.density
            binding.topShadow.animate().cancel()
            binding.topShadow.animate()
                .alpha(if (showChrome) 1f else 0f)
                .setDuration(HxMotion.STANDARD)
                .start()
            val showBottomActions = showChrome && !isVideo && config.bottomActions
            HxMotion.reveal(binding.bottomActions.root, showBottomActions, translationY = 22f * density, duration = HxMotion.STANDARD)
            HxMotion.reveal(binding.mediumViewerAppbar, showChrome, translationY = -14f * density, duration = HxMotion.STANDARD)
            mToolbarBlur?.refresh()
            if (showChrome) {
                binding.bottomActions.root.postDelayed({ mToolbarBlur?.refresh() }, HxMotion.STANDARD + 48L)
            }
        }
    }

    private fun updateActionbarTitle() {
        runOnUiThread {
            val medium = getCurrentMedium()
            if (medium != null) {
                binding.mediumViewerToolbar.title = medium.path.getFilenameFromPath()
            }
        }
    }

    private fun getCurrentMedium(): Medium? {
        return if (getCurrentMedia().isEmpty() || mPos == -1) {
            null
        } else {
            getCurrentMedia()[min(mPos, getCurrentMedia().lastIndex)]
        }
    }

    private fun getCurrentMedia() = if (mAreSlideShowMediaVisible || mRandomSlideshowStopped) mSlideshowMedia else mMediaFiles

    private fun getCurrentPath() = getCurrentMedium()?.path ?: ""

    override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

    override fun onPageSelected(position: Int) {
        if (mPos != position) {
            mPos = position
            updateActionbarTitle()
            refreshMenuItems()
            applyViewerToolbarAppearance()
            applySheetChromeFade(if (mDetailsSheetVisible) 1f else 0f)
            if (mDetailsSheetVisible) {
                refreshDetailsForCurrentMedium()
            }
            scheduleSwipe()
        }
    }

    override fun onPageScrollStateChanged(state: Int) {
        if (state == ViewPager.SCROLL_STATE_IDLE && getCurrentMedium() != null) {
            checkOrientation()
        }
    }

    private fun isExternalIntent(): Boolean {
        return !intent.getBooleanExtra(IS_FROM_GALLERY, false)
    }
}

