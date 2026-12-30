package com.harrix.gallery.helpers

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.ColorUtils
import com.harrix.gallery.R
import com.harrix.gallery.databinding.BottomActionsBinding
import com.harrix.gallery.databinding.BottomVideoTimeHolderBinding

/** User-selectable appearance of the floating video controls. */
enum class HxVideoControlsStyle(val prefValue: Int) {
    TRANSPARENT(0),
    GLOSSY(1),
    BLUR(2);

    companion object {
        fun fromPreference(value: Int): HxVideoControlsStyle =
            entries.firstOrNull { it.prefValue == value } ?: TRANSPARENT
    }
}

fun supportsRealtimeVideoBlur(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Maps the saved preference to the style that can actually render on this device.
 * Real-time blur requires API 31 RenderEffect support; older devices get Glossy.
 */
fun effectiveVideoControlsStyle(selectedPreference: Int): HxVideoControlsStyle {
    val selected = HxVideoControlsStyle.fromPreference(selectedPreference)
    return if (selected == HxVideoControlsStyle.BLUR && !supportsRealtimeVideoBlur()) {
        HxVideoControlsStyle.GLOSSY
    } else {
        selected
    }
}

private const val VIDEO_GLASS_INK = 0xFF101218.toInt()
private const val VIDEO_GLASS_SURFACE = 0xFF17171B.toInt()
private const val MIN_CONTROL_BACKPLATE_ALPHA = 0.52f
private const val BLUR_FRAME_INTERVAL_MS = 33L

/** Draws a glossy or tinted glass panel with a soft top highlight and a bright top border. */
class HxGradientGlassDrawable(
    private val density: Float,
    private val radiusPx: Float,
    private val oval: Boolean,
    private val fillColors: IntArray,
    private val fillPositions: FloatArray? = null,
    private val highlightTopColor: Int = 0x30FFFFFF,
    private val borderTopColor: Int = 0xB3FFFFFF.toInt(),
    private val borderBottomColor: Int = 0x33FFFFFF,
    private val borderWidthPx: Float = density,
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = borderWidthPx.coerceAtLeast(1f)
    }
    private val rect = RectF()

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        rect.set(bounds)
        if (rect.width() <= 0f || rect.height() <= 0f) return
        fillPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            fillColors, fillPositions, Shader.TileMode.CLAMP
        )
        highlightPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.top + rect.height() * 0.48f,
            highlightTopColor, Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        borderPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            borderTopColor, borderBottomColor, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        if (oval) {
            canvas.drawOval(rect, fillPaint)
            canvas.drawOval(rect, highlightPaint)
            val inset = borderPaint.strokeWidth / 2f
            rect.inset(inset, inset)
            canvas.drawOval(rect, borderPaint)
            rect.inset(-inset, -inset)
        } else {
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint)
            canvas.drawRoundRect(rect, radiusPx, radiusPx, highlightPaint)
            val inset = borderPaint.strokeWidth / 2f
            rect.inset(inset, inset)
            canvas.drawRoundRect(rect, (radiusPx - inset).coerceAtLeast(0f), (radiusPx - inset).coerceAtLeast(0f), borderPaint)
            rect.inset(-inset, -inset)
        }
    }

    override fun getOutline(outline: Outline) {
        if (rect.width() <= 0f || rect.height() <= 0f) {
            super.getOutline(outline)
            return
        }
        if (oval) {
            outline.setOval(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        } else {
            outline.setRoundRect(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt(), radiusPx)
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        highlightPaint.alpha = alpha
        borderPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        highlightPaint.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Blurred backdrop layer. The view itself draws a reduced-resolution video frame and relies
 * on API 31's RenderEffect on the view layer, clipped to the control's rounded outline.
 */
class HxBlurBackdropView(context: Context) : View(context) {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private var bitmap: Bitmap? = null
    private var srcLeft = 0f
    private var srcTop = 0f
    private var srcRight = 1f
    private var srcBottom = 1f
    private val srcRect = Rect()
    private val dstRect = RectF()
    private var heightSource: View? = null
    private val syncHeightListener = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> syncHeightToSource() }

    fun matchHeightOf(source: View) {
        heightSource?.removeOnLayoutChangeListener(syncHeightListener)
        heightSource = source
        source.addOnLayoutChangeListener(syncHeightListener)
        syncHeightToSource()
    }

    private fun syncHeightToSource() {
        val sourceHeight = heightSource?.height ?: 0
        val params = layoutParams ?: return
        if (sourceHeight > 0 && params.height != sourceHeight) {
            params.height = sourceHeight
            layoutParams = params
        }
    }

    override fun onDetachedFromWindow() {
        heightSource?.removeOnLayoutChangeListener(syncHeightListener)
        heightSource = null
        super.onDetachedFromWindow()
    }

    fun enableBlur(radiusPx: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRenderEffect(RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP))
        }
    }

    fun updateFrame(frame: Bitmap, left: Float, top: Float, right: Float, bottom: Float) {
        bitmap = frame
        srcLeft = left
        srcTop = top
        srcRight = right
        srcBottom = bottom
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val frame = bitmap ?: return
        if (frame.isRecycled || width <= 0 || height <= 0) return
        srcRect.set(
            (srcLeft * frame.width).toInt(),
            (srcTop * frame.height).toInt(),
            (srcRight * frame.width).toInt().coerceAtLeast(1),
            (srcBottom * frame.height).toInt().coerceAtLeast(1),
        )
        dstRect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawBitmap(frame, srcRect, dstRect, paint)
    }
}

data class HxBlurBackdrop(val view: HxBlurBackdropView)

/** Builds all panel, chip and circular-button drawables for the selected video chrome style. */
object HxVideoControlsStyler {
    fun applyDock(
        context: Context,
        binding: BottomVideoTimeHolderBinding,
        style: HxVideoControlsStyle,
        opacityPercent: Int,
    ): List<HxBlurBackdrop> {
        val density = context.resources.displayMetrics.density
        val container = binding.videoTimeHolder
        clearBlurLayers(container, R.id.hx_video_blur_backdrop, R.id.hx_video_glass_overlay)
        val dock = binding.videoTimeDock
        val radiusPx = 28f * density
        val backdrops = ArrayList<HxBlurBackdrop>()

        if (style == HxVideoControlsStyle.BLUR) {
            val backdrop = HxBlurBackdropView(context).apply {
                id = R.id.hx_video_blur_backdrop
                tag = R.id.hx_video_blur_backdrop
                enableBlur(16f * density)
                clipToOutline = true
                outlineProvider = roundedOutlineProvider(radiusPx)
                background = roundedOutlineShape(radiusPx, oval = false)
            }
            container.addView(
                backdrop,
                0,
                android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    dock.height,
                )
            )
            backdrop.matchHeightOf(dock)
            dock.background = createBlurOverlayDrawable(context, radiusPx, oval = false)
            dock.clipToOutline = true
            dock.outlineProvider = roundedOutlineProvider(radiusPx)
            // Keep the dock above the backdrop.
            dock.bringToFront()
            backdrops.add(HxBlurBackdrop(backdrop))
        } else {
            dock.background = createSurfaceDrawable(context, style, opacityPercent, radiusPx, oval = false)
            dock.clipToOutline = true
            dock.outlineProvider = roundedOutlineProvider(radiusPx)
        }

        styleChipOrCircle(
            context,
            binding.videoTogglePlayPause,
            style,
            opacityPercent,
            oval = true,
            radiusPx = 999f * density,
        )
        styleChipOrCircle(
            context,
            binding.videoPrevFile,
            style,
            opacityPercent,
            oval = true,
            radiusPx = 999f * density,
        )
        styleChipOrCircle(
            context,
            binding.videoNextFile,
            style,
            opacityPercent,
            oval = true,
            radiusPx = 999f * density,
        )
        styleChipOrCircle(
            context,
            binding.videoPlaybackSpeed,
            style,
            opacityPercent,
            oval = false,
            radiusPx = 999f * density,
        )
        styleChipOrCircle(
            context,
            binding.videoToggleMute,
            style,
            opacityPercent,
            oval = false,
            radiusPx = 999f * density,
        )

        val white = ColorStateList.valueOf(Color.WHITE)
        listOf(
            binding.videoTogglePlayPause,
            binding.videoPrevFile,
            binding.videoNextFile,
            binding.videoToggleMute,
        ).forEach { image ->
            image.imageTintList = white
            image.clipToOutline = false
        }
        binding.videoPlaybackSpeed.apply {
            setTextColor(Color.WHITE)
            compoundDrawableTintList = white
            applyReadableTextShadow(density)
        }
        binding.videoCurrTime.apply {
            setTextColor(Color.WHITE)
            applyReadableTextShadow(density)
        }
        binding.videoDuration.apply {
            setTextColor(Color.WHITE)
            applyReadableTextShadow(density)
        }

        val palette = context.hxPalette()
        val accent = if (ColorUtils.calculateLuminance(palette.accent) < 0.32f) {
            ColorUtils.blendARGB(palette.accent, Color.WHITE, 0.28f)
        } else {
            palette.accent
        }
        binding.videoSeekbar.apply {
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            progressBackgroundTintList = ColorStateList.valueOf(0x66FFFFFF)
        }
        return backdrops
    }

    fun applyToolbar(
        context: Context,
        binding: BottomActionsBinding,
        style: HxVideoControlsStyle,
        opacityPercent: Int,
        resetToPlain: Boolean = false,
    ): List<HxBlurBackdrop> {
        val density = context.resources.displayMetrics.density
        val wrapper = binding.bottomActionsWrapper
        clearBlurLayers(wrapper, R.id.hx_video_blur_backdrop, R.id.hx_video_glass_overlay)
        val actions = listOf(
            binding.bottomFavorite,
            binding.bottomEdit,
            binding.bottomShare,
            binding.bottomDelete,
            binding.bottomRotate,
            binding.bottomProperties,
            binding.bottomChangeOrientation,
            binding.bottomSlideshow,
            binding.bottomShowOnMap,
            binding.bottomToggleFileVisibility,
            binding.bottomRename,
            binding.bottomSetAs,
            binding.bottomCopy,
            binding.bottomMove,
            binding.bottomResize,
        )
        if (resetToPlain) {
            val palette = context.hxPalette()
            wrapper.background = palette.roundedDrawable(
                fillColor = palette.surfaceFill(0.92f),
                cornerRadiusPx = 999f * density,
                strokeColor = palette.border,
                strokeWidthPx = density,
            )
            wrapper.clipToOutline = true
            wrapper.outlineProvider = ViewOutlineProvider.BACKGROUND
            actions.forEach { icon ->
                icon.background = resolveSelectableBorderlessBackground(icon)
            }
            return emptyList()
        }

        val radiusPx = 999f * density
        val backdrops = ArrayList<HxBlurBackdrop>()
        if (style == HxVideoControlsStyle.BLUR) {
            wrapper.background = null
            wrapper.clipToOutline = false
            wrapper.outlineProvider = null
            val fullParams = { ConstraintLayout.LayoutParams(0, 0).apply {
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            } }
            val backdrop = HxBlurBackdropView(context).apply {
                id = R.id.hx_video_blur_backdrop
                tag = R.id.hx_video_blur_backdrop
                enableBlur(16f * density)
                clipToOutline = true
                outlineProvider = roundedOutlineProvider(radiusPx)
                background = roundedOutlineShape(radiusPx, oval = false)
            }
            wrapper.addView(backdrop, 0, fullParams())
            val overlay = View(context).apply {
                id = R.id.hx_video_glass_overlay
                tag = R.id.hx_video_glass_overlay
                background = createBlurOverlayDrawable(context, radiusPx, oval = false)
                isClickable = false
                isFocusable = false
            }
            wrapper.addView(overlay, 1, fullParams())
            backdrops.add(HxBlurBackdrop(backdrop))
        } else {
            wrapper.background = createSurfaceDrawable(context, style, opacityPercent, radiusPx, oval = false)
            wrapper.clipToOutline = true
            wrapper.outlineProvider = ViewOutlineProvider.BACKGROUND
        }

        actions.forEach { icon ->
            styleChipOrCircle(
                context,
                icon,
                style,
                opacityPercent,
                oval = true,
                radiusPx = 999f * density,
            )
            icon.imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        return backdrops
    }

    fun styleChipOrCircle(
        context: Context,
        view: View,
        style: HxVideoControlsStyle,
        opacityPercent: Int,
        oval: Boolean,
        radiusPx: Float,
    ) {
        val drawable = createControlButtonDrawable(context, style, opacityPercent, radiusPx, oval)
        view.background = drawable
        view.clipToOutline = true
        if (view is ImageView) {
            view.imageTintList = ColorStateList.valueOf(Color.WHITE)
        }
        if (view is TextView) {
            view.setTextColor(Color.WHITE)
            view.compoundDrawableTintList = ColorStateList.valueOf(Color.WHITE)
        }
    }

    fun createSurfaceDrawable(
        context: Context,
        style: HxVideoControlsStyle,
        opacityPercent: Int,
        radiusPx: Float,
        oval: Boolean,
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val alpha = opacityPercent.coerceIn(0, 100) / 100f
        return when (style) {
            HxVideoControlsStyle.TRANSPARENT -> {
                val fill = ColorUtils.setAlphaComponent(VIDEO_GLASS_SURFACE, (alpha * 255f).toInt())
                val stroke = ColorUtils.setAlphaComponent(Color.WHITE, (alpha * 0.16f * 255f).toInt())
                GradientDrawable().apply {
                    shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                    if (!oval) cornerRadius = radiusPx
                    setColor(fill)
                    if (stroke != 0) setStroke(density.toInt().coerceAtLeast(1), stroke)
                }
            }

            HxVideoControlsStyle.GLOSSY -> HxGradientGlassDrawable(
                density = density,
                radiusPx = radiusPx,
                oval = oval,
                fillColors = intArrayOf(
                    0x52FFFFFF,
                    0x1FFFFFFF,
                    0x99141820.toInt(),
                    0xBD0C0E13.toInt(),
                ),
                fillPositions = floatArrayOf(0f, 0.22f, 0.56f, 1f),
                highlightTopColor = 0x38FFFFFF,
                borderTopColor = 0xB8FFFFFF.toInt(),
                borderBottomColor = 0x2EFFFFFF,
            )

            HxVideoControlsStyle.BLUR -> createBlurOverlayDrawable(context, radiusPx, oval)
        }
    }

    fun createBlurOverlayDrawable(context: Context, radiusPx: Float, oval: Boolean): Drawable {
        val density = context.resources.displayMetrics.density
        return HxGradientGlassDrawable(
            density = density,
            radiusPx = radiusPx,
            oval = oval,
            fillColors = intArrayOf(
                0x38FFFFFF,
                0x1FFFFFFF,
                0x3310141A,
                0x66101218,
            ),
            fillPositions = floatArrayOf(0f, 0.26f, 0.58f, 1f),
            highlightTopColor = 0x30FFFFFF,
            borderTopColor = 0xCCFFFFFF.toInt(),
            borderBottomColor = 0x38FFFFFF,
        )
    }

    fun createControlButtonDrawable(
        context: Context,
        style: HxVideoControlsStyle,
        opacityPercent: Int,
        radiusPx: Float,
        oval: Boolean,
    ): Drawable {
        val density = context.resources.displayMetrics.density
        val opacity = opacityPercent.coerceIn(0, 100) / 100f
        val content: Drawable = when (style) {
            HxVideoControlsStyle.TRANSPARENT -> {
                val fillAlpha = maxOf(opacity * 0.86f, MIN_CONTROL_BACKPLATE_ALPHA)
                GradientDrawable().apply {
                    shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                    if (!oval) cornerRadius = radiusPx
                    setColor(ColorUtils.setAlphaComponent(VIDEO_GLASS_INK, (fillAlpha * 255f).toInt()))
                    setStroke(density.toInt().coerceAtLeast(1), 0x40FFFFFF)
                }
            }

            HxVideoControlsStyle.GLOSSY -> HxGradientGlassDrawable(
                density = density,
                radiusPx = radiusPx,
                oval = oval,
                fillColors = intArrayOf(
                    0x66FFFFFF,
                    0x2EFFFFFF,
                    0xA61A1E27.toInt(),
                    0xCC101218.toInt(),
                ),
                fillPositions = floatArrayOf(0f, 0.22f, 0.55f, 1f),
                highlightTopColor = 0x45FFFFFF,
                borderTopColor = 0xCCFFFFFF.toInt(),
                borderBottomColor = 0x3DFFFFFF,
            )

            HxVideoControlsStyle.BLUR -> HxGradientGlassDrawable(
                density = density,
                radiusPx = radiusPx,
                oval = oval,
                fillColors = intArrayOf(
                    0x4DFFFFFF,
                    0x26FFFFFF,
                    0x52131720,
                    0x8C101218.toInt(),
                ),
                fillPositions = floatArrayOf(0f, 0.25f, 0.58f, 1f),
                highlightTopColor = 0x40FFFFFF,
                borderTopColor = 0xD9FFFFFF.toInt(),
                borderBottomColor = 0x47FFFFFF,
            )
        }
        val mask = GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = radiusPx
            setColor(Color.WHITE)
        }
        return RippleDrawable(ColorStateList.valueOf(0x2EFFFFFF), content, mask)
    }

    fun roundedOutlineProvider(radiusPx: Float) = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private fun roundedOutlineShape(radiusPx: Float, oval: Boolean): GradientDrawable =
        GradientDrawable().apply {
            shape = if (oval) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
            if (!oval) cornerRadius = radiusPx
            setColor(0x01000000)
        }

    private fun resolveSelectableBorderlessBackground(view: View): Drawable? {
        val out = android.util.TypedValue()
        return if (view.context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, out, true)) {
            androidx.core.content.ContextCompat.getDrawable(view.context, out.resourceId)
        } else {
            null
        }
    }

    private fun clearBlurLayers(parent: android.view.ViewGroup, vararg ids: Int) {
        ids.forEach { id ->
            parent.findViewById<View>(id)?.let { parent.removeView(it) }
        }
    }
}

private fun TextView.applyReadableTextShadow(density: Float) {
    setShadowLayer(5.5f * density, 0f, 1.2f * density, 0xE6000000.toInt())
}

/**
 * Refreshes the reduced-resolution video capture for the visible blurred panels only.
 * Nothing is captured or scheduled when the style is not Blur, the controls are hidden,
 * the screen is paused, or no backdrop view is attached.
 */
class HxVideoRealtimeBlur(
    private val sourceProvider: () -> android.view.TextureView?,
    private val activeProvider: () -> Boolean,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var targets: List<HxBlurBackdrop> = emptyList()
    private var captureBitmap: Bitmap? = null
    private var running = false

    private val captureRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            if (!activeProvider()) {
                stop()
                return
            }
            captureFrame()
            if (running) handler.postDelayed(this, BLUR_FRAME_INTERVAL_MS)
        }
    }

    fun setTargets(newTargets: List<HxBlurBackdrop>) {
        targets = newTargets
        refresh()
    }

    fun refresh() {
        val shouldRun = targets.isNotEmpty() &&
            activeProvider() &&
            sourceProvider()?.let { it.isAttachedToWindow && it.visibility == View.VISIBLE } == true
        if (shouldRun && !running) {
            running = true
            handler.removeCallbacks(captureRunnable)
            handler.post(captureRunnable)
        } else if (!shouldRun && running) {
            stop()
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(captureRunnable)
    }

    fun release() {
        stop()
        targets = emptyList()
        captureBitmap?.recycle()
        captureBitmap = null
    }

    private fun captureFrame() {
        val source = sourceProvider() ?: return
        if (!source.isAttachedToWindow || source.width <= 0 || source.height <= 0) return
        val sourceWidth = source.width
        val sourceHeight = source.height
        val captureWidth = (sourceWidth / 8).coerceIn(48, 180)
        val captureHeight = (sourceHeight * captureWidth / sourceWidth).coerceIn(48, 320)
        var bitmap = captureBitmap
        if (bitmap == null || bitmap.isRecycled || bitmap.width != captureWidth || bitmap.height != captureHeight) {
            bitmap?.recycle()
            bitmap = Bitmap.createBitmap(captureWidth, captureHeight, Bitmap.Config.ARGB_8888)
            captureBitmap = bitmap
        }
        val capturedBitmap = try {
            source.getBitmap(bitmap)
        } catch (_: Throwable) {
            null
        } ?: return
        if (captureBitmap !== capturedBitmap) {
            captureBitmap?.recycle()
            captureBitmap = capturedBitmap
            bitmap = capturedBitmap
        }

        val sourceLocation = IntArray(2)
        source.getLocationInWindow(sourceLocation)
        targets.forEach { target ->
            val view = target.view
            if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return@forEach
            val targetLocation = IntArray(2)
            view.getLocationInWindow(targetLocation)
            val left = ((targetLocation[0] - sourceLocation[0]).toFloat() / sourceWidth).coerceIn(0f, 1f)
            val top = ((targetLocation[1] - sourceLocation[1]).toFloat() / sourceHeight).coerceIn(0f, 1f)
            val right = ((targetLocation[0] + view.width - sourceLocation[0]).toFloat() / sourceWidth).coerceIn(0f, 1f)
            val bottom = ((targetLocation[1] + view.height - sourceLocation[1]).toFloat() / sourceHeight).coerceIn(0f, 1f)
            if (right - left > 0.002f && bottom - top > 0.002f) {
                view.updateFrame(bitmap, left, top, right, bottom)
            }
        }
    }
}
