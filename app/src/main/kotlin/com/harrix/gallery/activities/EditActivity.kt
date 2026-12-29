package com.harrix.gallery.activities

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.provider.MediaStore
import android.util.Log
import android.view.View
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.exifinterface.media.ExifInterface
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.zomato.photofilters.FilterPack
import com.zomato.photofilters.imageprocessors.Filter
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.setFillWithStroke
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getCompressionFormat
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getFileOutputStream
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getRealPathFromURI
import org.fossify.commons.extensions.isGone
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.onSeekBarChangeListener
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.sharePathIntent
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.REAL_FILE_PATH
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.FileDirItem
import com.harrix.gallery.BuildConfig
import com.harrix.gallery.R
import com.harrix.gallery.adapters.FiltersAdapter
import com.harrix.gallery.databinding.ActivityEditBinding
import com.harrix.gallery.dialogs.EditorLayersDialog
import com.harrix.gallery.dialogs.OtherAspectRatioDialog
import com.harrix.gallery.dialogs.ResizeDialog
import com.harrix.gallery.dialogs.SaveAsDialog
import com.harrix.gallery.extensions.config
import com.harrix.gallery.extensions.ensureWritablePath
import com.harrix.gallery.extensions.fixDateTaken
import com.harrix.gallery.extensions.getCompressionFormatFromUri
import com.harrix.gallery.extensions.openEditor
import com.harrix.gallery.extensions.proposeNewFilePath
import com.harrix.gallery.extensions.readExif
import com.harrix.gallery.extensions.resolveUriScheme
import com.harrix.gallery.extensions.showContentDescriptionOnLongClick
import com.harrix.gallery.extensions.writeBitmapToCache
import com.harrix.gallery.extensions.writeExif
import com.harrix.gallery.helpers.ASPECT_RATIO_FOUR_THREE
import com.harrix.gallery.helpers.ASPECT_RATIO_FREE
import com.harrix.gallery.helpers.ASPECT_RATIO_ONE_ONE
import com.harrix.gallery.helpers.ASPECT_RATIO_OTHER
import com.harrix.gallery.helpers.ASPECT_RATIO_SIXTEEN_NINE
import com.harrix.gallery.helpers.ColorModeHelper
import com.harrix.gallery.helpers.FilterThumbnailsManager
import com.harrix.gallery.helpers.applyPressScale
import com.harrix.gallery.helpers.editorChipDrawable
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.LayerImageLoader
import com.harrix.gallery.helpers.getPermissionToRequest
import com.harrix.gallery.models.FilterItem
import com.harrix.gallery.views.EditorLayersView
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

class EditActivity : SimpleActivity() {
    companion object {
        init {
            System.loadLibrary("NativeImageProcessor")
        }

        private const val ASPECT_X = "aspectX"
        private const val ASPECT_Y = "aspectY"
        private const val CROP = "crop"

        // constants for bottom primary action groups
        private const val PRIMARY_ACTION_NONE = 0
        private const val PRIMARY_ACTION_FILTER = 1
        private const val PRIMARY_ACTION_CROP_ROTATE = 2
        private const val PRIMARY_ACTION_DRAW = 3
        private const val PRIMARY_ACTION_LAYERS = 4

        private const val CROP_ROTATE_NONE = 0
        private const val CROP_ROTATE_ASPECT_RATIO = 1

        private const val LAYERS_PREVIEW_MAX_SIZE = 2048
        private const val LAYERS_TAG = "HarrixLayers"

        private enum class LayersBaseSource {
            FILTER, CROP, DRAW
        }
    }

    private lateinit var saveUri: Uri
    private var uri: Uri? = null
    private var resizeWidth = 0
    private var resizeHeight = 0
    private var drawColor = 0
    private var lastOtherAspectRatio: Pair<Float, Float>? = null
    private var currPrimaryAction = PRIMARY_ACTION_NONE
    private var currCropRotateAction = CROP_ROTATE_ASPECT_RATIO
    private var currAspectRatio = ASPECT_RATIO_FREE
    private var isCropIntent = false
    private var isEditingWithThirdParty = false
    private var isSharingBitmap = false
    private var wasDrawCanvasPositioned = false
    private var oldExif: ExifInterface? = null
    private var filterInitialBitmap: Bitmap? = null
    private var originalUri: Uri? = null
    private var layersBaseSource = LayersBaseSource.CROP
    private var layersDialog: EditorLayersDialog? = null
    private var layersBaseRequestId = 0
    private val binding by viewBinding(ActivityEditBinding::inflate)

    private val pickLayerImage = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            addLayerFromUri(uri)
        }
    }

    private var overwriteRequested = false
    private var cropSourceBitmap: Bitmap? = null
    private var cropImageLoading = false

    private val studioPalette by lazy { hxPalette() }
    private val studioAccentColor by lazy { studioPalette.accent }
    private val studioAccentContrast by lazy { studioAccentColor.getContrastColor() }
    private val studioTextColor by lazy { ContextCompat.getColor(this, R.color.video_editor_text) }
    private val studioBackgroundColor by lazy { ContextCompat.getColor(this, R.color.video_editor_background) }
    private val studioMistColor by lazy { ContextCompat.getColor(this, R.color.atelier_mist) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        isCropIntent = intent.extras?.get(CROP) == "true"
        setupStudioWindow()
        setupCropViewCallbacks()
        setupOptionsMenu()
        handlePermission(getPermissionToRequest()) {
            if (!it) {
                toast(org.fossify.commons.R.string.no_storage_permissions)
                finish()
            }
            initEditActivity()
        }
    }

    override fun onResume() {
        super.onResume()
        isEditingWithThirdParty = false
        binding.bottomEditorDrawActions.bottomDrawWidth.setColors(
            studioTextColor,
            studioAccentColor,
            ContextCompat.getColor(this, R.color.atelier_surface_high)
        )
        updateRevertButton()
    }

    override fun onStop() {
        super.onStop()
        if (isEditingWithThirdParty) {
            finish()
        }
    }

    private fun setupStudioWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.statusBars())
        ViewCompat.setOnApplyWindowInsetsListener(binding.editorRoot) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupCropViewCallbacks() {
        binding.editorCropView.onCropStateChanged = {
            updateCropUiState()
            updateRevertButton()
        }
    }

    private fun setupOptionsMenu() {
        binding.editorBack.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.editorSave.setOnClickListener {
            startSaveFlow(overwrite = false)
        }
        binding.editorRevert.setOnClickListener {
            revertCurrentTool()
        }
        binding.editorOverflow.setOnClickListener {
            showOverflowMenu()
        }
    }

    private fun showOverflowMenu() {
        val popup = androidx.appcompat.widget.PopupMenu(this, binding.editorOverflow)
        popup.menuInflater.inflate(R.menu.menu_editor, popup.menu)
        popup.menu.findItem(R.id.save_as)?.isVisible = false
        if (isCropIntent) {
            popup.menu.findItem(R.id.overwrite_original)?.isVisible = false
        }
        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.save_as -> startSaveFlow(overwrite = false)
                R.id.overwrite_original -> startSaveFlow(overwrite = true)
                R.id.edit -> editWith()
                R.id.share -> shareImage()
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        popup.show()
    }

    private fun initEditActivity() {
        if (intent.data == null) {
            toast(R.string.invalid_image_path)
            finish()
            return
        }

        uri = intent.data!!
        originalUri = uri
        if (uri!!.scheme != "file" && uri!!.scheme != "content") {
            toast(R.string.unknown_file_location)
            finish()
            return
        }

        val extras = intent.extras
        if (extras?.containsKey(REAL_FILE_PATH) == true) {
            val realPath = intent.extras!!.getString(REAL_FILE_PATH)
            uri = when {
                isPathOnOTG(realPath!!) -> uri
                realPath.startsWith("file:/") -> realPath.toUri()
                else -> Uri.fromFile(File(realPath))
            }
        } else {
            (getRealPathFromURI(uri!!))?.apply {
                uri = Uri.fromFile(File(this))
            }
        }

        saveUri = when {
            extras?.containsKey(MediaStore.EXTRA_OUTPUT) == true
                    && extras.get(MediaStore.EXTRA_OUTPUT) is Uri -> extras.get(MediaStore.EXTRA_OUTPUT) as Uri
            else -> uri!!
        }

        if (isCropIntent) {
            binding.bottomEditorPrimaryActions.root.beGone()
            binding.editorToolRailDivider.beGone()
        }

        loadDefaultImageView()
        setupBottomActions()
        applyStudioChrome()

        if (config.lastEditorCropAspectRatio == ASPECT_RATIO_OTHER) {
            if (config.lastEditorCropOtherAspectRatioX == 0f) {
                config.lastEditorCropOtherAspectRatioX = 1f
            }

            if (config.lastEditorCropOtherAspectRatioY == 0f) {
                config.lastEditorCropOtherAspectRatioY = 1f
            }

            lastOtherAspectRatio = Pair(config.lastEditorCropOtherAspectRatioX, config.lastEditorCropOtherAspectRatioY)
        }
        if (isCropIntent && shouldCropSquare()) {
            currAspectRatio = ASPECT_RATIO_ONE_ONE
            updateAspectRatioButtons()
            binding.bottomEditorCropRotateActions.bottomAspectRatio.beGone()
        } else {
            updateAspectRatio(config.lastEditorCropAspectRatio)
        }
        updateCropRotateActionButtons()
    }

    override fun onDestroy() {
        super.onDestroy()
        layersDialog?.dismiss()
        binding.editorLayersView.clear()
        binding.editorCropView.setImageBitmap(null)
        cropSourceBitmap = null
        ColorModeHelper.resetColorMode(this)
    }

    private fun loadDefaultImageView() {
        binding.defaultImageView.beVisible()
        binding.editorCropView.beGone()
        binding.editorDrawCanvas.beGone()
        binding.editorLayersView.beGone()

        val options = RequestOptions()
            .skipMemoryCache(true)
            .diskCacheStrategy(DiskCacheStrategy.NONE)

        Glide.with(this)
            .asBitmap()
            .load(uri)
            .apply(options)
            .listener(object : RequestListener<Bitmap> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Bitmap>, isFirstResource: Boolean): Boolean {
                    ColorModeHelper.resetColorMode(this@EditActivity)
                    if (uri != originalUri) {
                        uri = originalUri
                        Handler().post {
                            loadDefaultImageView()
                        }
                    }
                    return false
                }

                override fun onResourceReady(
                    bitmap: Bitmap,
                    model: Any,
                    target: Target<Bitmap>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    ColorModeHelper.setColorModeForImage(this@EditActivity, bitmap, config.ultraHdrRendering)
                    val currentFilter = getFiltersAdapter()?.getCurrentFilter()
                    if (filterInitialBitmap == null) {
                        loadCropView()
                        bottomCropRotateClicked()
                    }

                    if (filterInitialBitmap != null && currentFilter != null && currentFilter.filter.name != getString(org.fossify.commons.R.string.none)) {
                        binding.defaultImageView.onGlobalLayout {
                            applyFilter(currentFilter)
                        }
                    } else {
                        filterInitialBitmap = bitmap
                        if (binding.editorLayersView.hasVisibleLayers()) {
                            val filterItem = currentFilter ?: getFiltersAdapter()?.getCurrentFilter()
                            if (filterItem != null) {
                                applyFilter(filterItem)
                            } else {
                                binding.defaultImageView.setImageBitmap(
                                    EditorLayersView.compositeOn(bitmap, binding.editorLayersView.layerSnapshot())
                                )
                            }
                        }
                    }

                    return false
                }
            }).into(binding.defaultImageView)
    }

    private fun loadCropView() {
        binding.defaultImageView.beGone()
        binding.editorDrawCanvas.beGone()
        binding.editorLayersView.beGone()
        binding.editorCropView.beVisible()

        val existing = cropSourceBitmap
        if (existing != null) {
            if (!binding.editorCropView.hasImage()) {
                binding.editorCropView.setImageBitmap(existing)
                applyAspectRatioToCropView()
            }
            updateCropUiState()
            return
        }
        if (cropImageLoading) return
        cropImageLoading = true
        binding.editorBusy.beVisible()
        ensureBackgroundThread {
            val bitmap = try {
                getOriginalBitmap()
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                cropImageLoading = false
                binding.editorBusy.beGone()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (bitmap == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return@runOnUiThread
                }
                cropSourceBitmap = bitmap
                binding.editorCropView.setImageBitmap(bitmap)
                applyAspectRatioToCropView()
                updateCropUiState()
            }
        }
    }

    private fun loadDrawCanvas() {
        binding.defaultImageView.beGone()
        binding.editorCropView.beGone()
        binding.editorLayersView.beGone()
        binding.editorDrawCanvas.beVisible()

        if (!wasDrawCanvasPositioned) {
            wasDrawCanvasPositioned = true
            binding.editorDrawCanvas.onGlobalLayout {
                ensureBackgroundThread {
                    fillCanvasBackground()
                }
            }
        }
    }

    private fun fillCanvasBackground() {
        val size = Point()
        windowManager.defaultDisplay.getSize(size)
        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .skipMemoryCache(true)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .fitCenter()

        try {
            val builder = Glide.with(applicationContext)
                .asBitmap()
                .load(uri)
                .apply(options)
                .into(binding.editorDrawCanvas.width, binding.editorDrawCanvas.height)

            val bitmap = builder.get()
            runOnUiThread {
                binding.editorDrawCanvas.apply {
                    updateBackgroundBitmap(bitmap)
                    layoutParams.width = bitmap.width
                    layoutParams.height = bitmap.height
                    requestLayout()
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun setOldExif() {
        oldExif = readExif(uri!!)
    }

    private fun startSaveFlow(overwrite: Boolean) {
        overwriteRequested = overwrite
        setOldExif()
        when {
            binding.editorLayersView.isVisible() -> saveLayersImage()
            binding.editorCropView.isVisible() -> cropImage()
            binding.editorDrawCanvas.isVisible() -> saveDrawnImage()
            else -> saveFilteredImage(overwrite)
        }
    }

    private fun cropImage() {
        if (!binding.editorCropView.hasImage()) {
            onImageCropped(null, Exception(getString(R.string.image_editing_failed)))
            return
        }
        binding.editorCropView.stopAnimations()
        binding.editorCropView.isEnabled = false
        binding.editorBusy.beVisible()
        ensureBackgroundThread {
            val result = try {
                binding.editorCropView.getCroppedBitmap()
            } catch (e: OutOfMemoryError) {
                null
            } catch (e: Exception) {
                null
            }
            runOnUiThread {
                binding.editorCropView.isEnabled = true
                binding.editorBusy.beGone()
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result == null) {
                    onImageCropped(null, Exception(getString(R.string.image_editing_failed)))
                } else {
                    onImageCropped(result, null)
                }
            }
        }
    }

    private fun saveDrawnImage() {
        saveBitmap(
            overwrite = overwriteRequested,
            bitmap = composeLayers(binding.editorDrawCanvas.getBitmap())
        )
    }

    private fun onImageCropped(bitmap: Bitmap?, error: Exception?) {
        if (isFinishing || isDestroyed) return
        if (error != null || bitmap == null) {
            toast("${getString(R.string.image_editing_failed)}: ${error?.message}")
            return
        }

        setOldExif()

        if (isSharingBitmap) {
            isSharingBitmap = false
            ensureBackgroundThread {
                shareBitmap(composeLayers(bitmap))
            }
            return
        }

        if (isCropIntent) {
            resolveUriScheme(
                uri = saveUri,
                onPath = { saveBitmapToPath(bitmap, it, true) },
                onContentUri = {
                    saveBitmapToContentUri(bitmap, it, showSavingToast = true, isCropCommit = true)
                }
            )
            return
        }

        ensureBackgroundThread {
            saveBitmap(overwriteRequested, composeLayers(bitmap), showSavingToast = true)
        }
    }

    private fun getOriginalBitmap(): Bitmap {
        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .disallowHardwareConfig()
        return Glide.with(applicationContext)
            .asBitmap()
            .load(uri)
            .apply(options)
            .submit(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
            .get()
    }

    private fun withFilteredImage(callback: (Bitmap) -> Unit) {
        val currentFilter = getFiltersAdapter()?.getCurrentFilter()?.filter ?: return
        freeMemory()
        ensureBackgroundThread {
            try {
                val original = getOriginalBitmap()
                currentFilter.processFilter(original)
                callback(original)
            } catch (_: OutOfMemoryError) {
                toast(org.fossify.commons.R.string.out_of_memory_error)
            }
        }
    }

    private fun saveFilteredImage(overwrite: Boolean) {
        if (overwrite) {
            withFilteredImage {
                saveBitmap(true, composeLayers(it))
            }
        } else {
            resolveSaveAsPath { path ->
                withFilteredImage {
                    saveBitmapToPath(composeLayers(it), path, showSavingToast = true)
                }
            }
        }
    }

    private fun shareImage() {
        val layersFilter = if (binding.editorLayersView.isVisible() && layersBaseSource == LayersBaseSource.FILTER) {
            getFiltersAdapter()?.getCurrentFilter()?.filter
        } else {
            null
        }
        ensureBackgroundThread {
            when {
                binding.editorLayersView.isVisible() -> {
                    val base = getLayersFullResBase(layersFilter)
                    if (base == null) {
                        runOnUiThread { toast(org.fossify.commons.R.string.unknown_error_occurred) }
                    } else {
                        shareBitmap(composeLayers(base))
                    }
                }

                binding.defaultImageView.isVisible() -> {
                    val currentFilter = getFiltersAdapter()?.getCurrentFilter()
                    if (currentFilter == null) {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                        return@ensureBackgroundThread
                    }

                    val originalBitmap = getOriginalBitmap()
                    currentFilter.filter.processFilter(originalBitmap)
                    shareBitmap(composeLayers(originalBitmap))
                }

                binding.editorCropView.isVisible() -> {
                    isSharingBitmap = true
                    runOnUiThread {
                        cropImage()
                    }
                }

                binding.editorDrawCanvas.isVisible() -> shareBitmap(composeLayers(binding.editorDrawCanvas.getBitmap()))
            }
        }
    }

    private fun shareBitmap(bitmap: Bitmap) {
        writeBitmapToCache(saveUri, bitmap) {
            if (it != null) {
                sharePathIntent(it, BuildConfig.APPLICATION_ID)
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun getFiltersAdapter(): FiltersAdapter? {
        return binding.bottomEditorFilterActions.bottomActionsFilterList.adapter as? FiltersAdapter
    }

    private fun setupBottomActions() {
        setupPrimaryActionButtons()
        setupCropRotateActionButtons()
        setupAspectRatioButtons()
        setupDrawButtons()
        setupLayersButtons()
    }

    private fun setupPrimaryActionButtons() {
        val actions = binding.bottomEditorPrimaryActions
        actions.bottomPrimaryFilterItem.contentDescription = actions.bottomPrimaryFilter.contentDescription
        actions.bottomPrimaryCropRotateItem.contentDescription = actions.bottomPrimaryCropRotate.contentDescription
        actions.bottomPrimaryDrawItem.contentDescription = actions.bottomPrimaryDraw.contentDescription
        actions.bottomPrimaryLayersItem.contentDescription = actions.bottomPrimaryLayers.contentDescription
        actions.bottomPrimaryFilter.contentDescription = null
        actions.bottomPrimaryCropRotate.contentDescription = null
        actions.bottomPrimaryDraw.contentDescription = null
        actions.bottomPrimaryLayers.contentDescription = null

        actions.bottomPrimaryFilterItem.setOnClickListener {
            bottomFilterClicked()
        }

        actions.bottomPrimaryCropRotateItem.setOnClickListener {
            bottomCropRotateClicked()
        }

        actions.bottomPrimaryDrawItem.setOnClickListener {
            bottomDrawClicked()
        }

        actions.bottomPrimaryLayersItem.setOnClickListener {
            bottomLayersClicked()
        }
        arrayOf(
            actions.bottomPrimaryFilterItem,
            actions.bottomPrimaryCropRotateItem,
            actions.bottomPrimaryDrawItem,
            actions.bottomPrimaryLayersItem
        ).forEach {
            it.showContentDescriptionOnLongClick()
            it.applyPressScale()
        }
    }

    private fun applyStudioChrome() {
        val accentTint = ColorStateList.valueOf(studioAccentColor)
        binding.editorSave.backgroundTintList = accentTint
        binding.editorSave.setTextColor(studioAccentContrast)
        binding.bottomEditorLayersActions.bottomLayersAddIcon.imageTintList = accentTint
        binding.bottomEditorLayersActions.bottomLayersPanelIcon.imageTintList = accentTint
        binding.bottomEditorLayerTools.bottomLayerBrushSize.progressTintList = accentTint
        binding.bottomEditorLayerTools.bottomLayerBrushSize.thumbTintList = accentTint
        binding.layersProgress.indeterminateTintList = accentTint
        binding.editorBusy.indeterminateTintList = accentTint
        arrayOf(
            binding.editorBack,
            binding.editorSave,
            binding.editorOverflow,
        ).forEach { it.applyPressScale() }
    }

    private fun bottomFilterClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_FILTER) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_FILTER
        }
        updatePrimaryActionButtons()
    }

    private fun bottomCropRotateClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_CROP_ROTATE
        }
        updatePrimaryActionButtons()
    }

    private fun bottomDrawClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_DRAW) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_DRAW
        }
        updatePrimaryActionButtons()
    }

    private fun bottomLayersClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_LAYERS) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_LAYERS
        }
        updatePrimaryActionButtons()
    }

    private fun setupCropRotateActionButtons() {
        val actions = binding.bottomEditorCropRotateActions
        actions.bottomRotate.setOnClickListener {
            binding.editorCropView.rotateClockwise()
            updateCropUiState()
        }

        actions.bottomResize.beGoneIf(isCropIntent)
        actions.bottomResize.setOnClickListener {
            resizeImage()
        }

        actions.bottomFlipHorizontally.setOnClickListener {
            binding.editorCropView.flipHorizontally()
            updateCropUiState()
        }

        actions.bottomFlipVertically.setOnClickListener {
            binding.editorCropView.flipVertically()
            updateCropUiState()
        }

        actions.bottomAspectRatio.setOnClickListener {
            currCropRotateAction = if (currCropRotateAction == CROP_ROTATE_ASPECT_RATIO) {
                CROP_ROTATE_NONE
            } else {
                CROP_ROTATE_ASPECT_RATIO
            }
            updateCropRotateActionButtons()
            updateAspectRatioRowVisibility()
        }

        actions.cropStraightenRuler.accentColor = studioAccentColor
        actions.cropStraightenRuler.onValueChanged = { value, finished ->
            binding.editorCropView.setStraightenDegrees(value)
            updateAngleReadout(value)
            if (finished) {
                updateRevertButton()
            }
        }
        updateAngleReadout(0f)

        arrayOf(
            actions.bottomRotate,
            actions.bottomResize,
            actions.bottomFlipHorizontally,
            actions.bottomFlipVertically,
            actions.bottomAspectRatio
        ).forEach {
            it.showContentDescriptionOnLongClick()
        }
        updateCropUiState()
    }

    private fun updateAngleReadout(value: Float) {
        val readout = binding.bottomEditorCropRotateActions.cropAngleReadout
        readout.text = String.format(Locale.US, "%.1f°", value)
        readout.setTextColor(if (abs(value) > 0.05f) studioAccentColor else studioMistColor)
    }

    private fun updateCropUiState() {
        val straighten = binding.editorCropView.getStraightenDegrees()
        binding.bottomEditorCropRotateActions.cropStraightenRuler.valueDegrees = straighten
        updateAngleReadout(straighten)
    }

    private fun updateRevertButton() {
        val canRevert = canRevertCurrentTool()
        binding.editorRevert.isEnabled = canRevert
        binding.editorRevert.alpha = if (canRevert) 1f else 0.35f
    }

    private fun canRevertCurrentTool(): Boolean {
        return when {
            binding.editorCropView.isVisible() || currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE -> {
                binding.editorCropView.isModified()
            }
            currPrimaryAction == PRIMARY_ACTION_FILTER -> {
                val current = getFiltersAdapter()?.getCurrentFilter() ?: return false
                current.filter.name != getString(org.fossify.commons.R.string.none)
            }
            currPrimaryAction == PRIMARY_ACTION_DRAW -> binding.editorDrawCanvas.hasContent()
            else -> false
        }
    }

    private fun revertCurrentTool() {
        if (!canRevertCurrentTool()) return
        when {
            binding.editorCropView.isVisible() || currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE -> {
                binding.editorCropView.resetEdits()
                binding.bottomEditorCropRotateActions.cropStraightenRuler.valueDegrees = 0f
                updateAngleReadout(0f)
                updateAspectRatio(ASPECT_RATIO_FREE)
                updateCropUiState()
                updateRevertButton()
            }
            currPrimaryAction == PRIMARY_ACTION_FILTER -> {
                val adapter = getFiltersAdapter() ?: return
                if (adapter.itemCount > 0) {
                    adapter.selectFilter(0)
                }
                updateRevertButton()
            }
            currPrimaryAction == PRIMARY_ACTION_DRAW -> {
                binding.editorDrawCanvas.clear()
                updateRevertButton()
            }
        }
    }

    private fun setupAspectRatioButtons() {
        binding.bottomAspectRatios.bottomAspectRatioFree.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_FREE)
        }

        binding.bottomAspectRatios.bottomAspectRatioOneOne.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_ONE_ONE)
        }

        binding.bottomAspectRatios.bottomAspectRatioFourThree.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_FOUR_THREE)
        }

        binding.bottomAspectRatios.bottomAspectRatioSixteenNine.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_SIXTEEN_NINE)
        }

        binding.bottomAspectRatios.bottomAspectRatioOther.setOnClickListener {
            OtherAspectRatioDialog(this, lastOtherAspectRatio) {
                lastOtherAspectRatio = it
                config.lastEditorCropOtherAspectRatioX = it.first
                config.lastEditorCropOtherAspectRatioY = it.second
                updateAspectRatio(ASPECT_RATIO_OTHER)
            }
        }

        updateAspectRatioButtons()
    }

    private fun setupDrawButtons() {
        updateDrawColor(config.lastEditorDrawColor)
        binding.bottomEditorDrawActions.bottomDrawWidth.progress = config.lastEditorBrushSize
        updateBrushSize(config.lastEditorBrushSize)

        binding.bottomEditorDrawActions.bottomDrawColorClickable.setOnClickListener {
            ColorPickerDialog(this, drawColor) { wasPositivePressed, color ->
                if (wasPositivePressed) {
                    updateDrawColor(color)
                }
            }
        }

        binding.bottomEditorDrawActions.bottomDrawWidth.onSeekBarChangeListener {
            config.lastEditorBrushSize = it
            updateBrushSize(it)
        }

        binding.bottomEditorDrawActions.bottomDrawUndo.setOnClickListener {
            binding.editorDrawCanvas.undo()
        }
    }

    private fun setupLayersButtons() {
        val actions = binding.bottomEditorLayersActions
        actions.bottomLayersAdd.contentDescription = getString(R.string.add_layer_image)
        actions.bottomLayersPanel.contentDescription = getString(R.string.layers)

        actions.bottomLayersAdd.setOnClickListener {
            launchLayerPicker()
        }
        actions.bottomLayersPanel.setOnClickListener {
            showLayersPanel()
        }
        arrayOf(actions.bottomLayersAdd, actions.bottomLayersPanel).forEach {
            it.showContentDescriptionOnLongClick()
        }

        val tools = binding.bottomEditorLayerTools
        tools.bottomLayerToolErase.contentDescription = getString(R.string.layer_erase)
        tools.bottomLayerToolRestore.contentDescription = getString(R.string.layer_restore)
        tools.bottomLayerToolDone.contentDescription = getString(R.string.layer_tool_done)
        tools.bottomLayerCropCancel.contentDescription = getString(R.string.layer_tool_cancel)
        tools.bottomLayerCropApply.contentDescription = getString(R.string.layer_tool_apply)
        tools.bottomLayerBrushSize.contentDescription = getString(R.string.layer_brush_size)

        tools.bottomLayerToolErase.setOnClickListener {
            binding.editorLayersView.switchMaskTool(restore = false)
        }
        tools.bottomLayerToolRestore.setOnClickListener {
            binding.editorLayersView.switchMaskTool(restore = true)
        }
        tools.bottomLayerToolDone.setOnClickListener {
            binding.editorLayersView.cancelTool()
        }
        tools.bottomLayerCropCancel.setOnClickListener {
            binding.editorLayersView.cancelTool()
        }
        tools.bottomLayerCropApply.setOnClickListener {
            binding.editorLayersView.applyCrop()
        }
        tools.bottomLayerBrushSize.onSeekBarChangeListener { progress ->
            binding.editorLayersView.setBrushSizeProgress(progress)
        }
        binding.editorLayersView.setBrushSizeProgress(tools.bottomLayerBrushSize.progress)
        arrayOf(
            tools.bottomLayerToolErase,
            tools.bottomLayerToolRestore,
            tools.bottomLayerToolDone,
            tools.bottomLayerCropCancel,
            tools.bottomLayerCropApply
        ).forEach {
            it.showContentDescriptionOnLongClick()
        }

        binding.editorLayersView.onSelectionChanged = {
            layersDialog?.refresh()
        }
        binding.editorLayersView.onLayersChanged = {
            updateLayersBottomBar()
            layersDialog?.refresh()
        }
        binding.editorLayersView.onToolChanged = { tool ->
            updateLayerToolModeUi(tool)
        }
        updateLayersBottomBar()
        updateLayerToolModeUi(binding.editorLayersView.activeTool)
    }

    private fun updateLayerToolModeUi(tool: Int) {
        val layersActive = currPrimaryAction == PRIMARY_ACTION_LAYERS
        val isToolActive = tool != EditorLayersView.TOOL_NONE
        binding.bottomEditorLayersActions.root.beVisibleIf(layersActive && !isToolActive)
        binding.bottomEditorLayerTools.root.beVisibleIf(layersActive && isToolActive)

        val tools = binding.bottomEditorLayerTools
        val isMaskTool = tool == EditorLayersView.TOOL_ERASE || tool == EditorLayersView.TOOL_RESTORE
        tools.bottomLayerMaskTools.beVisibleIf(layersActive && isMaskTool)
        tools.bottomLayerCropTools.beVisibleIf(layersActive && tool == EditorLayersView.TOOL_CROP)

        val primaryColor = studioAccentColor
        tools.bottomLayerToolErase.applyColorFilter(
            if (tool == EditorLayersView.TOOL_ERASE) primaryColor else studioTextColor
        )
        tools.bottomLayerToolRestore.applyColorFilter(
            if (tool == EditorLayersView.TOOL_RESTORE) primaryColor else studioTextColor
        )
        tools.bottomLayerToolDone.applyColorFilter(studioTextColor)
        tools.bottomLayerCropCancel.applyColorFilter(studioTextColor)
        tools.bottomLayerCropApply.applyColorFilter(primaryColor)
        tools.bottomLayerCropHint.setTextColor(studioTextColor)
    }

    private fun showLayersMode() {
        val source = when {
            binding.editorCropView.isVisible() -> LayersBaseSource.CROP
            binding.defaultImageView.isVisible() -> LayersBaseSource.FILTER
            binding.editorDrawCanvas.isVisible() -> LayersBaseSource.DRAW
            else -> LayersBaseSource.FILTER
        }
        if (source == LayersBaseSource.CROP) {
            binding.editorCropView.stopAnimations()
        }
        layersBaseSource = source
        binding.editorLayersView.beVisible()
        captureLayersBase(source)
    }

    private fun captureLayersBase(source: LayersBaseSource) {
        val requestId = ++layersBaseRequestId
        binding.layersProgress.beVisible()

        when (source) {
            LayersBaseSource.DRAW -> {
                binding.editorLayersView.setBaseBitmap(binding.editorDrawCanvas.getBitmap())
                binding.layersProgress.beGone()
            }

            LayersBaseSource.FILTER -> {
                val currentFilter = getFiltersAdapter()?.getCurrentFilter()?.filter
                ensureBackgroundThread {
                    val base = buildLayersFilterBase(currentFilter)
                    runOnUiThread {
                        if (requestId != layersBaseRequestId) return@runOnUiThread
                        binding.layersProgress.beGone()
                        if (base != null) {
                            binding.editorLayersView.setBaseBitmap(base)
                        } else {
                            toast(org.fossify.commons.R.string.unknown_error_occurred)
                        }
                    }
                }
            }

            LayersBaseSource.CROP -> {
                ensureBackgroundThread {
                    val base = buildLayersCropBase()
                    runOnUiThread {
                        if (requestId != layersBaseRequestId) return@runOnUiThread
                        binding.layersProgress.beGone()
                        if (base != null) {
                            binding.editorLayersView.setBaseBitmap(base)
                        } else {
                            toast(org.fossify.commons.R.string.unknown_error_occurred)
                        }
                    }
                }
            }
        }
    }

    private fun buildLayersFilterBase(filter: Filter?): Bitmap? {
        return try {
            val source = filterInitialBitmap ?: loadBoundedPreviewBitmap() ?: return null
            val bitmap = Bitmap.createBitmap(scaleDownForPreview(source))
            filter?.processFilter(bitmap) ?: bitmap
        } catch (e: OutOfMemoryError) {
            Log.e(LAYERS_TAG, "Out of memory building the filter layer base", e)
            toast(org.fossify.commons.R.string.out_of_memory_error)
            null
        } catch (e: Exception) {
            Log.e(LAYERS_TAG, "Failed to build the filter layer base", e)
            showErrorToast(e)
            null
        }
    }

    private fun buildLayersCropBase(): Bitmap? {
        return try {
            val cropped = binding.editorCropView.getCroppedBitmap()
            val source = cropped ?: loadBoundedPreviewBitmap()
            if (source == null) {
                Log.e(LAYERS_TAG, "No bitmap available for the crop layer base")
                null
            } else {
                scaleDownForPreview(source)
            }
        } catch (e: OutOfMemoryError) {
            Log.e(LAYERS_TAG, "Out of memory building the crop layer base", e)
            toast(org.fossify.commons.R.string.out_of_memory_error)
            null
        } catch (e: Exception) {
            Log.e(LAYERS_TAG, "Failed to build the crop layer base, falling back to the original image", e)
            loadBoundedPreviewBitmap()?.let { scaleDownForPreview(it) }
        }
    }

    private fun loadBoundedPreviewBitmap(): Bitmap? {
        return try {
            val bitmap = Glide.with(applicationContext)
                .asBitmap()
                .load(uri)
                .apply(
                    RequestOptions()
                        .format(DecodeFormat.PREFER_ARGB_8888)
                        .disallowHardwareConfig()
                )
                .submit(LAYERS_PREVIEW_MAX_SIZE, LAYERS_PREVIEW_MAX_SIZE)
                .get()
            scaleDownForPreview(bitmap)
        } catch (e: OutOfMemoryError) {
            Log.e(LAYERS_TAG, "Out of memory loading the preview base", e)
            null
        } catch (e: Exception) {
            Log.e(LAYERS_TAG, "Failed to load the preview base", e)
            null
        }
    }

    private fun scaleDownForPreview(bitmap: Bitmap): Bitmap {
        val maxSide = max(bitmap.width, bitmap.height)
        if (maxSide <= LAYERS_PREVIEW_MAX_SIZE) {
            return bitmap
        }

        val scale = LAYERS_PREVIEW_MAX_SIZE.toFloat() / maxSide
        val width = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true)
    }

    private fun showLayersPanel() {
        if (binding.editorLayersView.selectedLayer() == null && binding.editorLayersView.layerCount() > 0) {
            binding.editorLayersView.layerSnapshot().lastOrNull()?.let {
                binding.editorLayersView.selectLayer(it.id)
            }
        }

        if (layersDialog?.isOpen == true) {
            layersDialog?.refresh()
            return
        }

        layersDialog = EditorLayersDialog(
            activity = this,
            layersView = binding.editorLayersView,
            onAddLayer = { launchLayerPicker() },
            onCropLayer = {
                layersDialog?.dismiss()
                binding.editorLayersView.startCropTool()
            },
            onEraseLayer = {
                layersDialog?.dismiss()
                if (binding.editorLayersView.startEraseTool(restore = false)) {
                    toast(R.string.layer_erase_hint)
                }
            },
            onRestoreLayer = {
                layersDialog?.dismiss()
                if (binding.editorLayersView.startEraseTool(restore = true)) {
                    toast(R.string.layer_restore_hint)
                }
            },
            onDismiss = { layersDialog = null }
        )
        layersDialog?.show()
    }

    private fun launchLayerPicker() {
        try {
            pickLayerImage.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (e: Exception) {
            Log.e(LAYERS_TAG, "Failed to launch the layer picker", e)
            showErrorToast(e)
        }
    }

    private fun updateLayersBottomBar() {
        val count = binding.editorLayersView.layerCount()
        binding.bottomEditorLayersActions.bottomLayersPanelLabel.text = if (count > 0) {
            getString(R.string.layers_with_count, count)
        } else {
            getString(R.string.layers)
        }
    }

    private fun addLayerFromUri(uri: Uri) {
        Log.d(LAYERS_TAG, "Importing a layer from $uri")
        ensureBackgroundThread {
            try {
                val loaded = LayerImageLoader.load(this, uri)
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (loaded == null) {
                        Log.e(LAYERS_TAG, "Layer decoding returned null for $uri")
                        toast(R.string.layer_image_failed)
                        return@runOnUiThread
                    }

                    Log.d(LAYERS_TAG, "Layer decoded: ${loaded.bitmap.width}x${loaded.bitmap.height}, name=${loaded.name}")
                    val name = loaded.name?.takeIf { it.isNotBlank() } ?: getString(R.string.layer_name_default)
                    binding.editorLayersView.addLayer(loaded.bitmap, name)
                    updateLayersBottomBar()
                    layersDialog?.refresh()
                }
            } catch (e: OutOfMemoryError) {
                Log.e(LAYERS_TAG, "Out of memory importing layer $uri", e)
                runOnUiThread { toast(org.fossify.commons.R.string.out_of_memory_error) }
            } catch (e: Exception) {
                Log.e(LAYERS_TAG, "Failed to import layer $uri", e)
                runOnUiThread { showErrorToast(e) }
            }
        }
    }

    private fun saveLayersImage() {
        val layers = binding.editorLayersView.layerSnapshot()
        val currentFilter = if (layersBaseSource == LayersBaseSource.FILTER) {
            getFiltersAdapter()?.getCurrentFilter()?.filter
        } else {
            null
        }
        when (layersBaseSource) {
            LayersBaseSource.DRAW -> {
                saveBitmap(
                    overwrite = overwriteRequested,
                    bitmap = EditorLayersView.compositeOn(binding.editorDrawCanvas.getBitmap(), layers)
                )
            }

            else -> ensureBackgroundThread {
                val base = getLayersFullResBase(currentFilter)
                if (base == null) {
                    runOnUiThread { toast(org.fossify.commons.R.string.unknown_error_occurred) }
                    return@ensureBackgroundThread
                }

                val composed = try {
                    EditorLayersView.compositeOn(base, layers)
                } catch (e: OutOfMemoryError) {
                    runOnUiThread { toast(org.fossify.commons.R.string.out_of_memory_error) }
                    return@ensureBackgroundThread
                }
                runOnUiThread { saveBitmap(overwriteRequested, composed) }
            }
        }
    }

    private fun getLayersFullResBase(filter: Filter?): Bitmap? {
        return try {
            when (layersBaseSource) {
                LayersBaseSource.CROP -> binding.editorCropView.getCroppedBitmap() ?: getOriginalBitmap()
                LayersBaseSource.FILTER -> {
                    val original = getOriginalBitmap()
                    filter?.processFilter(original)
                    original
                }

                LayersBaseSource.DRAW -> binding.editorDrawCanvas.getBitmap()
            }
        } catch (e: OutOfMemoryError) {
            toast(org.fossify.commons.R.string.out_of_memory_error)
            null
        } catch (e: Exception) {
            showErrorToast(e)
            null
        }
    }

    private fun composeLayers(base: Bitmap): Bitmap {
        return EditorLayersView.compositeOn(base, binding.editorLayersView.layerSnapshot())
    }

    private fun updateBrushSize(percent: Int) {
        binding.editorDrawCanvas.updateBrushSize(percent)
        val scale = max(0.03f, percent / 100f)
        binding.bottomEditorDrawActions.bottomDrawColor.scaleX = scale
        binding.bottomEditorDrawActions.bottomDrawColor.scaleY = scale
    }

    private fun updatePrimaryActionButtons() {
        if (currPrimaryAction != PRIMARY_ACTION_LAYERS) {
            binding.editorLayersView.cancelTool()
        }
        val wasLayersVisible = binding.editorLayersView.isVisible()
        if (currPrimaryAction != PRIMARY_ACTION_LAYERS && currPrimaryAction != PRIMARY_ACTION_NONE) {
            binding.editorLayersView.beGone()
        }

        if (binding.editorCropView.isGone() && currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE) {
            loadCropView()
        } else if (currPrimaryAction == PRIMARY_ACTION_FILTER && (binding.defaultImageView.isGone() || wasLayersVisible)) {
            loadDefaultImageView()
        }
        if (binding.editorDrawCanvas.isGone() && currPrimaryAction == PRIMARY_ACTION_DRAW) {
            loadDrawCanvas()
        } else if (currPrimaryAction == PRIMARY_ACTION_LAYERS && binding.editorLayersView.isGone()) {
            showLayersMode()
        }

        val accent = studioAccentColor
        val inactive = studioMistColor
        with(binding.bottomEditorPrimaryActions) {
            val filterActive = currPrimaryAction == PRIMARY_ACTION_FILTER
            bottomPrimaryFilter.setImageResource(
                if (filterActive) R.drawable.ic_photo_filter_filled_vector else R.drawable.ic_photo_filter_vector
            )
            bottomPrimaryFilter.imageTintList = ColorStateList.valueOf(if (filterActive) accent else inactive)
            bottomPrimaryFilterLabel.setTextColor(if (filterActive) accent else inactive)

            val cropActive = currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE
            bottomPrimaryCropRotate.setImageResource(
                if (cropActive) R.drawable.ic_crop_rotate_filled_vector else R.drawable.ic_crop_rotate_vector
            )
            bottomPrimaryCropRotate.imageTintList = ColorStateList.valueOf(if (cropActive) accent else inactive)
            bottomPrimaryCropRotateLabel.setTextColor(if (cropActive) accent else inactive)

            val drawActive = currPrimaryAction == PRIMARY_ACTION_DRAW
            bottomPrimaryDraw.setImageResource(
                if (drawActive) R.drawable.ic_draw_filled_vector else R.drawable.ic_draw_vector
            )
            bottomPrimaryDraw.imageTintList = ColorStateList.valueOf(if (drawActive) accent else inactive)
            bottomPrimaryDrawLabel.setTextColor(if (drawActive) accent else inactive)

            val layersActive = currPrimaryAction == PRIMARY_ACTION_LAYERS
            bottomPrimaryLayers.setImageResource(
                if (layersActive) R.drawable.ic_layers_filled_vector else R.drawable.ic_layers_vector
            )
            bottomPrimaryLayers.imageTintList = ColorStateList.valueOf(if (layersActive) accent else inactive)
            bottomPrimaryLayersLabel.setTextColor(if (layersActive) accent else inactive)
        }
        binding.bottomEditorFilterActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_FILTER)
        binding.bottomEditorCropRotateActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE)
        binding.bottomEditorDrawActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_DRAW)
        binding.bottomEditorLayersActions.root.beVisibleIf(
            currPrimaryAction == PRIMARY_ACTION_LAYERS &&
                    binding.editorLayersView.activeTool == EditorLayersView.TOOL_NONE
        )
        updateLayersBottomBar()
        updateLayerToolModeUi(binding.editorLayersView.activeTool)
        updateRevertButton()

        if (currPrimaryAction == PRIMARY_ACTION_FILTER && binding.bottomEditorFilterActions.bottomActionsFilterList.adapter == null) {
            ensureBackgroundThread {
                val thumbnailSize = resources.getDimension(R.dimen.bottom_filters_thumbnail_size).toInt()

                val bitmap = try {
                    Glide.with(this)
                        .asBitmap()
                        .load(uri).listener(object : RequestListener<Bitmap> {
                            override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Bitmap>, isFirstResource: Boolean): Boolean {
                                showErrorToast(e.toString())
                                return false
                            }

                            override fun onResourceReady(
                                resource: Bitmap,
                                model: Any,
                                target: Target<Bitmap>,
                                dataSource: DataSource,
                                isFirstResource: Boolean
                            ) = false
                        })
                        .submit(thumbnailSize, thumbnailSize)
                        .get()
                } catch (e: GlideException) {
                    showErrorToast(e)
                    finish()
                    return@ensureBackgroundThread
                }

                runOnUiThread {
                    val filterThumbnailsManager = FilterThumbnailsManager()
                    filterThumbnailsManager.clearThumbs()

                    val noFilter = Filter(getString(org.fossify.commons.R.string.none))
                    filterThumbnailsManager.addThumb(FilterItem(bitmap, noFilter))

                    FilterPack.getFilterPack(this).forEach {
                        val filterItem = FilterItem(bitmap, it)
                        filterThumbnailsManager.addThumb(filterItem)
                    }

                    val filterItems = filterThumbnailsManager.processThumbs()
                    val adapter = FiltersAdapter(applicationContext, filterItems) {
                        val layoutManager = binding.bottomEditorFilterActions.bottomActionsFilterList.layoutManager as LinearLayoutManager
                        applyFilter(filterItems[it])

                        if (it == layoutManager.findLastCompletelyVisibleItemPosition() || it == layoutManager.findLastVisibleItemPosition()) {
                            binding.bottomEditorFilterActions.bottomActionsFilterList.smoothScrollBy(thumbnailSize, 0)
                        } else if (it == layoutManager.findFirstCompletelyVisibleItemPosition() || it == layoutManager.findFirstVisibleItemPosition()) {
                            binding.bottomEditorFilterActions.bottomActionsFilterList.smoothScrollBy(-thumbnailSize, 0)
                        }
                    }

                    binding.bottomEditorFilterActions.bottomActionsFilterList.adapter = adapter
                    adapter.notifyDataSetChanged()
                }
            }
        }

        if (currPrimaryAction != PRIMARY_ACTION_CROP_ROTATE) {
            currCropRotateAction = CROP_ROTATE_NONE
        }
        updateAspectRatioRowVisibility()
        updateCropRotateActionButtons()
    }

    private fun applyFilter(filterItem: FilterItem) {
        val newBitmap = filterItem.filter.processFilter(Bitmap.createBitmap(filterInitialBitmap!!)) ?: return
        val displayedBitmap = if (binding.editorLayersView.hasVisibleLayers()) {
            EditorLayersView.compositeOn(newBitmap, binding.editorLayersView.layerSnapshot())
        } else {
            newBitmap
        }
        binding.defaultImageView.setImageBitmap(displayedBitmap)
    }

    private fun updateAspectRatio(aspectRatio: Int) {
        currAspectRatio = aspectRatio
        config.lastEditorCropAspectRatio = aspectRatio
        updateAspectRatioButtons()
        applyAspectRatioToCropView()
    }

    private fun formatRatioRatio(x: Float, y: Float): String {
        fun trim(value: Float): String {
            return if (value == value.roundToInt().toFloat()) {
                value.roundToInt().toString()
            } else {
                String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
            }
        }
        return "${trim(x)}:${trim(y)}"
    }

    private fun aspectRatioLabel(): String {
        return when (currAspectRatio) {
            ASPECT_RATIO_FREE -> getString(R.string.free_aspect_ratio)
            ASPECT_RATIO_ONE_ONE -> "1:1"
            ASPECT_RATIO_FOUR_THREE -> "4:3"
            ASPECT_RATIO_SIXTEEN_NINE -> "16:9"
            else -> lastOtherAspectRatio?.let { formatRatioRatio(it.first, it.second) }
                ?: getString(R.string.other_aspect_ratio)
        }
    }

    private fun applyAspectRatioToCropView() {
        if (!binding.editorCropView.hasImage()) return
        when (currAspectRatio) {
            ASPECT_RATIO_FREE -> binding.editorCropView.setAspectRatio(null)
            ASPECT_RATIO_ONE_ONE -> binding.editorCropView.setAspectRatio(1f, "1:1")
            ASPECT_RATIO_FOUR_THREE -> binding.editorCropView.setAspectRatio(4f / 3f, "4:3")
            ASPECT_RATIO_SIXTEEN_NINE -> binding.editorCropView.setAspectRatio(16f / 9f, "16:9")
            else -> {
                val ratio = lastOtherAspectRatio
                    ?: Pair(config.lastEditorCropOtherAspectRatioX, config.lastEditorCropOtherAspectRatioY)
                if (ratio.first > 0f && ratio.second > 0f) {
                    binding.editorCropView.setAspectRatio(
                        ratio.first / ratio.second,
                        formatRatioRatio(ratio.first, ratio.second)
                    )
                }
            }
        }
    }

    private fun updateAspectRatioButtons() {
        val buttons = listOf(
            binding.bottomAspectRatios.bottomAspectRatioFree,
            binding.bottomAspectRatios.bottomAspectRatioOneOne,
            binding.bottomAspectRatios.bottomAspectRatioFourThree,
            binding.bottomAspectRatios.bottomAspectRatioSixteenNine,
            binding.bottomAspectRatios.bottomAspectRatioOther,
        )
        val selectedIndex = when (currAspectRatio) {
            ASPECT_RATIO_FREE -> 0
            ASPECT_RATIO_ONE_ONE -> 1
            ASPECT_RATIO_FOUR_THREE -> 2
            ASPECT_RATIO_SIXTEEN_NINE -> 3
            else -> 4
        }
        val density = resources.displayMetrics.density
        buttons.forEachIndexed { index, button ->
            val selected = index == selectedIndex
            button.background = studioPalette.editorChipDrawable(selected, density)
            button.setTextColor(if (selected) studioAccentContrast else studioTextColor)
        }
        binding.bottomEditorCropRotateActions.bottomAspectRatio.text = aspectRatioLabel()
    }

    private fun updateAspectRatioRowVisibility() {
        val show = currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE &&
            currCropRotateAction == CROP_ROTATE_ASPECT_RATIO &&
            !binding.editorCropView.isGone()
        binding.bottomAspectRatios.root.beVisibleIf(show)
    }

    private fun updateCropRotateActionButtons() {
        val active = currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE &&
            currCropRotateAction == CROP_ROTATE_ASPECT_RATIO
        val chip = binding.bottomEditorCropRotateActions.bottomAspectRatio
        chip.background = studioPalette.editorChipDrawable(active, resources.displayMetrics.density)
        chip.setTextColor(if (active) studioAccentContrast else studioTextColor)
    }

    private fun updateDrawColor(color: Int) {
        drawColor = color
        binding.bottomEditorDrawActions.bottomDrawColor
            .setFillWithStroke(color, studioMistColor)
        config.lastEditorDrawColor = color
        binding.editorDrawCanvas.updateColor(color)
    }

    private fun resizeImage() {
        val point = getAreaSize()
        if (point == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        ResizeDialog(this, point) {
            resizeWidth = it.x
            resizeHeight = it.y
            cropImage()
        }
    }

    private fun shouldCropSquare(): Boolean {
        val extras = intent.extras
        return if (extras != null && extras.containsKey(ASPECT_X) && extras.containsKey(ASPECT_Y)) {
            extras.getInt(ASPECT_X) == extras.getInt(ASPECT_Y)
        } else {
            false
        }
    }

    private fun getAreaSize(): Point? {
        val size = binding.editorCropView.getCropPixelSize()
        return if (size.x > 0 && size.y > 0) size else null
    }

    private fun resolveSaveAsPath(callback: (String) -> Unit) {
        runOnUiThread {
            resolveUriScheme(
                uri = saveUri,
                onPath = {
                    SaveAsDialog(this, it, true, callback = callback)
                },
                onContentUri = {
                    val (path, append) = proposeNewFilePath(it)
                    SaveAsDialog(this, path, append, callback = callback)
                }
            )
        }
    }

    private fun saveBitmap(overwrite: Boolean, bitmap: Bitmap, showSavingToast: Boolean = true) {
        if (overwrite) {
            resolveUriScheme(
                uri = saveUri,
                onPath = { path ->
                    ensureWritablePath(targetPath = path, confirmOverwrite = false) {
                        saveBitmapToPath(bitmap, it, showSavingToast)
                    }
                },
                onContentUri = { contentUri ->
                    saveBitmapToContentUri(bitmap, contentUri, showSavingToast, isCropCommit = false)
                }
            )
        } else {
            resolveSaveAsPath { path ->
                saveBitmapToPath(bitmap, path, showSavingToast)
            }
        }
    }

    private fun finishCropResultForContent(uri: Uri) {
        val result = Intent().apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        setResult(RESULT_OK, result)
        finish()
    }

    private fun freeMemory() {
        // clean up everything to free as much memory as possible
        binding.defaultImageView.setImageResource(0)
        binding.editorCropView.setImageBitmap(null)
        cropSourceBitmap = null
        binding.bottomEditorFilterActions.bottomActionsFilterList.adapter = null
        binding.bottomEditorFilterActions.bottomActionsFilterList.beGone()
    }

    private fun saveBitmapToPath(bitmap: Bitmap, path: String, showSavingToast: Boolean) {
        try {
            ensureBackgroundThread {
                val file = File(path)
                val fileDirItem = FileDirItem(path, path.getFilenameFromPath())
                try {
                    val out = FileOutputStream(file)
                    saveBitmapToFile(file, bitmap, out, showSavingToast)
                } catch (e: Exception) {
                    getFileOutputStream(fileDirItem, true) {
                        if (it != null) {
                            saveBitmapToFile(file, bitmap, it, showSavingToast)
                        } else {
                            toast(R.string.image_editing_failed)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        } catch (e: OutOfMemoryError) {
            toast(org.fossify.commons.R.string.out_of_memory_error)
        }
    }

    private fun saveBitmapToFile(file: File, bitmap: Bitmap, out: OutputStream, showSavingToast: Boolean) {
        if (showSavingToast) {
            toast(org.fossify.commons.R.string.saving)
        }

        out.use {
            if (resizeWidth > 0 && resizeHeight > 0) {
                val resized = bitmap.scale(resizeWidth, resizeHeight, false)
                resized.compress(file.absolutePath.getCompressionFormat(), 90, out)
            } else {
                bitmap.compress(file.absolutePath.getCompressionFormat(), 90, out)
            }
        }

        writeExif(oldExif, file.toUri())
        setResult(RESULT_OK, intent)
        scanFinalPath(file.absolutePath)
    }

    private fun saveBitmapToContentUri(
        bitmap: Bitmap,
        uri: Uri,
        showSavingToast: Boolean,
        isCropCommit: Boolean
    ) {
        if (showSavingToast) {
            toast(org.fossify.commons.R.string.saving)
        }

        ensureBackgroundThread {
            var out: OutputStream? = null
            try {
                out = contentResolver.openOutputStream(uri, "wt")
                    ?: contentResolver.openOutputStream(uri)
                if (out == null) {
                    val (path, append) = proposeNewFilePath(uri)
                    runOnUiThread {
                        SaveAsDialog(this, path, append) { path ->
                            saveBitmapToPath(bitmap, path, showSavingToast)
                        }
                    }
                    return@ensureBackgroundThread
                }

                val quality = if (isCropCommit) 100 else 90
                bitmap.compress(getCompressionFormatFromUri(uri), quality, out)
                out.flush()
                writeExif(oldExif, uri)

                runOnUiThread {
                    if (isCropCommit) {
                        finishCropResultForContent(uri)
                    } else {
                        setResult(RESULT_OK, intent)
                        toast(org.fossify.commons.R.string.file_saved)
                        finish()
                    }
                }
            } catch (e: Exception) {
                showErrorToast(e)
            } finally {
                try { out?.close() } catch (_: Exception) {}
            }
        }
    }

    private fun editWith() {
        openEditor(uri.toString(), true)
        isEditingWithThirdParty = true
    }

    private fun scanFinalPath(path: String) {
        val paths = arrayListOf(path)
        rescanPaths(paths) {
            fixDateTaken(paths, false)
            setResult(RESULT_OK, intent)
            toast(org.fossify.commons.R.string.file_saved)
            finish()
        }
    }
}
