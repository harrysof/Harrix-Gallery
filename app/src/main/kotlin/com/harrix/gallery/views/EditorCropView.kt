package com.harrix.gallery.views

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Photo crop / rotate / straighten canvas.
 *
 * The source bitmap is mapped into view space with a single similarity matrix. The crop
 * rectangle lives in view space and can be resized by its four corner handles or four edge
 * bands. While straightening, the image auto-zooms just enough to keep the crop rectangle
 * fully covered (no empty corners), and releasing a crop resize snaps free ratios to simple
 * fractions and animates the selected area to fill the workspace.
 */
class EditorCropView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    /** Fired on discrete state changes (operations/releases) so the host can refresh buttons. */
    var onCropStateChanged: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val workspace = RectF()
    private val cropRect = RectF()
    private val gestureStartCrop = RectF()

    private var source: Bitmap? = null
    private val imageMatrix = Matrix()
    private val inverseMatrix = Matrix()
    private val animationMatrixValues = FloatArray(9)
    private var initialized = false
    private var lastViewWidth = 0
    private var lastViewHeight = 0

    private var fixedAspectRatio: Float? = null
    private var fixedAspectRatioLabel: String? = null
    private var straightenDegrees = 0f
    /** Matrix scale captured when straightening starts; prevents zooming out past it. */
    private var straightenBaseScale = 0f
    private var quarterTurns = 0
    private var flipHorizontal = false
    private var flipVertical = false
    private var modified = false

    private var gestureMode = MODE_NONE
    private var activeHandle = HANDLE_NONE
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragStarted = false

    private var pinchStartMatrix = Matrix()
    private var pinchStartDistance = 1f
    private var pinchStartMidX = 0f
    private var pinchStartMidY = 0f
    private var pinchMinScale = 0f
    private var pinchMaxScale = 0f
    private var pinchStartScale = 1f

    private var fitAnimator: ValueAnimator? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val cornerTouchRadius = 26f * density
    private val edgeTouchWidth = 24f * density
    private val handleLength = 20f * density
    private val minCropSize = 52f * density

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.1f * density
        color = 0xCCFFFFFF.toInt()
    }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * density
        color = 0x66FFFFFF
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.SQUARE
        strokeJoin = Paint.Join.MITER
        color = 0xFFFFFFFF.toInt()
    }
    private val chipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC111114.toInt()
    }
    private val chipStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x33FFFFFF
    }
    private val chipTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFD166.toInt()
        textSize = 12f * density
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
    }
    private var ratioChipVisible = false

    init {
        isClickable = true
        isFocusable = true
    }

    fun setImageBitmap(bitmap: Bitmap?) {
        fitAnimator?.cancel()
        source = bitmap
        quarterTurns = 0
        straightenDegrees = 0f
        straightenBaseScale = 0f
        flipHorizontal = false
        flipVertical = false
        modified = false
        fixedAspectRatio = null
        fixedAspectRatioLabel = null
        ratioChipVisible = false
        initialized = false
        if (width > 0 && height > 0) {
            computeWorkspace()
            fitToWorkspace(resetCrop = true)
            initialized = true
            lastViewWidth = width
            lastViewHeight = height
        }
        invalidate()
    }

    fun hasImage() = source != null

    /** True when the user changed crop, rotation, flips, straighten or view transform. */
    fun isModified(): Boolean = modified

    fun getStraightenDegrees(): Float = straightenDegrees

    fun getQuarterTurns(): Int = quarterTurns

    fun setAspectRatio(ratio: Float?, label: String? = null) {
        if (fitAnimator?.isRunning == true) finishFitAnimation()
        val previousRatio = fixedAspectRatio
        fixedAspectRatio = ratio
        fixedAspectRatioLabel = label
        if (ratio == null) {
            ratioChipVisible = false
            notifyStateChanged()
            return
        }
        if (source == null || width <= 0) {
            notifyStateChanged()
            return
        }
        // Apply the new ratio to the current crop rect and animate it to a comfortable size.
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return
        val applied = constrainCropToRatio(cropRect, ratio)
        if (abs(applied.width() - cropRect.width()) > 0.5f || abs(applied.height() - cropRect.height()) > 0.5f) {
            cropRect.set(applied)
            modified = true
            ensureCoverage()
            animateCropToFit()
        } else if (previousRatio != ratio) {
            modified = true
            notifyStateChanged()
        }
        ratioChipVisible = true
        invalidate()
    }

    fun rotateClockwise() {
        if (source == null || width <= 0) return
        if (fitAnimator?.isRunning == true) finishFitAnimation()
        val cx = cropRect.centerX()
        val cy = cropRect.centerY()
        val oldW = cropRect.width()
        val oldH = cropRect.height()
        imageMatrix.postRotate(90f, cx, cy)
        if (fixedAspectRatio == null) {
            val rotated = RectF(cx - oldH / 2f, cy - oldW / 2f, cx + oldH / 2f, cy + oldW / 2f)
            cropRect.set(fitRectInWorkspace(rotated.centerX(), rotated.centerY(), rotated.width(), rotated.height()))
        }
        quarterTurns = (quarterTurns + 1) % 4
        modified = true
        ensureCoverage()
        animateCropToFit()
    }

    fun flipHorizontally() {
        if (source == null) return
        if (fitAnimator?.isRunning == true) finishFitAnimation()
        imageMatrix.postScale(-1f, 1f, cropRect.centerX(), cropRect.centerY())
        flipHorizontal = !flipHorizontal
        modified = true
        clampTranslation()
        invalidate()
        notifyStateChanged()
    }

    fun flipVertically() {
        if (source == null) return
        if (fitAnimator?.isRunning == true) finishFitAnimation()
        imageMatrix.postScale(1f, -1f, cropRect.centerX(), cropRect.centerY())
        flipVertical = !flipVertical
        modified = true
        clampTranslation()
        invalidate()
        notifyStateChanged()
    }

    fun setStraightenDegrees(degrees: Float) {
        val clamped = degrees.coerceIn(-StraightenRulerView.MAX_ANGLE, StraightenRulerView.MAX_ANGLE)
        val delta = clamped - straightenDegrees
        if (abs(delta) < 0.0001f) return
        if (source == null || width <= 0) {
            straightenDegrees = clamped
            return
        }
        if (fitAnimator?.isRunning == true) finishFitAnimation()
        if (straightenBaseScale <= 0f) {
            straightenBaseScale = matrixScale()
        }
        straightenDegrees = clamped
        imageMatrix.postRotate(delta, cropRect.centerX(), cropRect.centerY())
        modified = true
        // Auto-zoom in just enough so the rotated image covers the crop window, and zoom back
        // out toward the scale the image had before straightening as the angle returns to 0.
        zoomToMinimalCoverage(minScale = straightenBaseScale)
        if (abs(clamped) < 0.0001f) {
            straightenBaseScale = 0f
        }
        invalidate()
        notifyStateChanged()
    }

    /** Finishes any running crop auto-fit animation immediately (safe to call before cropping). */
    fun stopAnimations() {
        finishFitAnimation()
    }

    fun resetEdits() {
        fitAnimator?.cancel()
        quarterTurns = 0
        straightenDegrees = 0f
        straightenBaseScale = 0f
        flipHorizontal = false
        flipVertical = false
        fixedAspectRatio = null
        fixedAspectRatioLabel = null
        ratioChipVisible = false
        modified = false
        if (source != null && width > 0 && height > 0) {
            computeWorkspace()
            fitToWorkspace(resetCrop = true)
        }
        invalidate()
        notifyStateChanged()
    }

    /** Estimated pixel size of the cropped output (in the image's own resolution). */
    fun getCropPixelSize(): Point {
        val bitmap = source ?: return Point(0, 0)
        val crop = cropRect
        if (crop.width() <= 0f || crop.height() <= 0f) return Point(0, 0)
        val srcPerView = sourcePixelsPerViewPixel()
        val rawW = (crop.width() * srcPerView).roundToInt().coerceAtLeast(1)
        val rawH = (crop.height() * srcPerView).roundToInt().coerceAtLeast(1)
        val maxOut = max(bitmap.width, bitmap.height) * 2
        val maxSide = max(rawW, rawH)
        val scale = if (maxSide > maxOut) maxOut.toFloat() / maxSide else 1f
        return Point(
            (rawW * scale).roundToInt().coerceAtLeast(1),
            (rawH * scale).roundToInt().coerceAtLeast(1)
        )
    }

    /** Renders the pixels inside the crop window, baking in rotate/flip/straighten. */
    fun getCroppedBitmap(): Bitmap? {
        val bitmap = source ?: return null
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return null
        val size = getCropPixelSize()
        val outW = size.x.coerceAtLeast(1)
        val outH = size.y.coerceAtLeast(1)
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scaleX = outW / cropRect.width()
        val scaleY = outH / cropRect.height()
        val matrix = Matrix(imageMatrix)
        matrix.postScale(scaleX, scaleY)
        matrix.postTranslate(-cropRect.left * scaleX, -cropRect.top * scaleY)
        canvas.drawBitmap(bitmap, matrix, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        return output
    }

    // ---------------------------------------------------------------------------------------
    // Layout and fitting
    // ---------------------------------------------------------------------------------------

    private fun computeWorkspace() {
        val padH = 10f * density
        val padV = 10f * density
        workspace.set(padH, padV, width - padH, height - padV)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        computeWorkspace()
        val bitmap = source ?: run {
            lastViewWidth = w
            lastViewHeight = h
            return
        }
        if (!initialized || oldw <= 0 || oldh <= 0) {
            fitToWorkspace(resetCrop = true)
            initialized = true
        } else {
            // Preserve the current crop composition across orientation / window size changes.
            val sx = w.toFloat() / lastViewWidth
            val sy = h.toFloat() / lastViewHeight
            val s = min(sx, sy)
            val offsetX = (w - lastViewWidth * s) / 2f
            val offsetY = (h - lastViewHeight * s) / 2f
            imageMatrix.postScale(s, s)
            imageMatrix.postTranslate(offsetX, offsetY)
            cropRect.set(
                cropRect.left * s + offsetX,
                cropRect.top * s + offsetY,
                cropRect.right * s + offsetX,
                cropRect.bottom * s + offsetY
            )
            clampCropToWorkspace()
            ensureCoverage()
        }
        lastViewWidth = w
        lastViewHeight = h
        fitAnimator?.cancel()
        invalidate()
    }

    private fun fitToWorkspace(resetCrop: Boolean) {
        val bitmap = source ?: return
        if (workspace.width() <= 0f || workspace.height() <= 0f) return
        val bw = bitmap.width.toFloat()
        val bh = bitmap.height.toFloat()
        val scale = min(workspace.width() / bw, workspace.height() / bh)
        imageMatrix.reset()
        imageMatrix.setScale(scale, scale)
        imageMatrix.postTranslate(
            workspace.centerX() - bw * scale / 2f,
            workspace.centerY() - bh * scale / 2f
        )
        if (resetCrop) {
            cropRect.set(
                workspace.centerX() - bw * scale / 2f,
                workspace.centerY() - bh * scale / 2f,
                workspace.centerX() + bw * scale / 2f,
                workspace.centerY() + bh * scale / 2f
            )
        }
    }

    private fun fitRectInWorkspace(cx: Float, cy: Float, w: Float, h: Float): RectF {
        var newW = w
        var newH = h
        val maxW = workspace.width()
        val maxH = workspace.height()
        val scale = min(1f, min(maxW / newW, maxH / newH))
        newW *= scale
        newH *= scale
        var left = cx - newW / 2f
        var top = cy - newH / 2f
        if (left < workspace.left) left = workspace.left
        if (top < workspace.top) top = workspace.top
        if (left + newW > workspace.right) left = workspace.right - newW
        if (top + newH > workspace.bottom) top = workspace.bottom - newH
        return RectF(left, top, left + newW, top + newH)
    }

    private fun clampCropToWorkspace() {
        val w = cropRect.width()
        val h = cropRect.height()
        var left = cropRect.left
        var top = cropRect.top
        if (left < workspace.left) left = workspace.left
        if (top < workspace.top) top = workspace.top
        if (left + w > workspace.right) left = workspace.right - w
        if (top + h > workspace.bottom) top = workspace.bottom - h
        cropRect.set(left, top, left + w, top + h)
    }

    // ---------------------------------------------------------------------------------------
    // Coverage and transform helpers
    // ---------------------------------------------------------------------------------------

    private fun updateInverse(): Boolean = imageMatrix.invert(inverseMatrix)

    private fun mapCropCornersToSource(): FloatArray {
        val points = floatArrayOf(
            cropRect.left, cropRect.top,
            cropRect.right, cropRect.top,
            cropRect.right, cropRect.bottom,
            cropRect.left, cropRect.bottom
        )
        if (updateInverse()) {
            inverseMatrix.mapPoints(points)
        }
        return points
    }

    private fun matrixScale(): Float {
        val values = FloatArray(9)
        imageMatrix.getValues(values)
        return sqrt(abs(values[0] * values[4] - values[1] * values[3])).coerceAtLeast(0.00001f)
    }

    private fun sourcePixelsPerViewPixel(): Float {
        return 1f / matrixScale()
    }

    /** Minimal absolute scale that still allows the crop window to sit fully on the image. */
    private fun minimumScale(): Float {
        val bitmap = source ?: return 1f
        val points = mapCropCornersToSource()
        val minX = minOf(points[0], points[2], points[4], points[6])
        val maxX = maxOf(points[0], points[2], points[4], points[6])
        val minY = minOf(points[1], points[3], points[5], points[7])
        val maxY = maxOf(points[1], points[3], points[5], points[7])
        val spanW = maxX - minX
        val spanH = maxY - minY
        if (spanW <= 0f || spanH <= 0f) return matrixScale()
        val factor = max(spanW / bitmap.width, spanH / bitmap.height)
        return matrixScale() * factor
    }

    /** Scales the image up (around the crop center) until the crop window is fully covered. */
    private fun ensureCoverage() {
        val bitmap = source ?: return
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return
        val points = mapCropCornersToSource()
        val minX = minOf(points[0], points[2], points[4], points[6])
        val maxX = maxOf(points[0], points[2], points[4], points[6])
        val minY = minOf(points[1], points[3], points[5], points[7])
        val maxY = maxOf(points[1], points[3], points[5], points[7])
        val spanW = maxX - minX
        val spanH = maxY - minY
        if (spanW <= 0f || spanH <= 0f) return
        val factor = max(spanW / bitmap.width, spanH / bitmap.height)
        if (factor > 1.0005f) {
            imageMatrix.postScale(factor, factor, cropRect.centerX(), cropRect.centerY())
        }
        clampTranslation()
    }

    /**
     * Scales the image so the crop window just fits inside the transformed image bounds,
     * without shrinking below [minScale] (the scale the image had before straightening).
     */
    private fun zoomToMinimalCoverage(minScale: Float = 0f) {
        val bitmap = source ?: return
        if (cropRect.width() <= 0f || cropRect.height() <= 0f) return
        val points = mapCropCornersToSource()
        val minX = minOf(points[0], points[2], points[4], points[6])
        val maxX = maxOf(points[0], points[2], points[4], points[6])
        val minY = minOf(points[1], points[3], points[5], points[7])
        val maxY = maxOf(points[1], points[3], points[5], points[7])
        val spanW = maxX - minX
        val spanH = maxY - minY
        if (spanW <= 0f || spanH <= 0f) return
        // Spans are measured in source pixels. Multiplying the current scale by the largest
        // span/image ratio gives the absolute scale that makes the rotated crop rect fit.
        val currentScale = matrixScale()
        val requiredScale = currentScale * max(spanW / bitmap.width, spanH / bitmap.height)
        val targetScale = max(requiredScale, minScale)
        val factor = targetScale / currentScale
        if (abs(factor - 1f) > 0.0005f) {
            imageMatrix.postScale(factor, factor, cropRect.centerX(), cropRect.centerY())
        }
        clampTranslation()
    }

    /** Shifts the image minimally so the crop window never reveals empty corners. */
    private fun clampTranslation() {
        val bitmap = source ?: return
        val points = mapCropCornersToSource()
        val minX = minOf(points[0], points[2], points[4], points[6])
        val maxX = maxOf(points[0], points[2], points[4], points[6])
        val minY = minOf(points[1], points[3], points[5], points[7])
        val maxY = maxOf(points[1], points[3], points[5], points[7])
        var dx = 0f
        var dy = 0f
        if (minX < 0f) {
            dx = -minX
        } else if (maxX > bitmap.width) {
            dx = bitmap.width - maxX
        }
        if (minY < 0f) {
            dy = -minY
        } else if (maxY > bitmap.height) {
            dy = bitmap.height - maxY
        }
        if (abs(dx) < 0.002f && abs(dy) < 0.002f) return
        if (abs(dx) > 0.5f || abs(dy) > 0.5f) {
            // If the mapped crop rectangle is larger than the source (span exceeded the image),
            // scale up around the crop center before translating.
            if (dx > 0f && maxX + dx > bitmap.width + 0.5f) dx = 0f
            if (dy > 0f && maxY + dy > bitmap.height + 0.5f) dy = 0f
        }
        // Matrix values: [MSCALE_X, MSKEW_X, MTRANS_X, MSKEW_Y, MSCALE_Y, MTRANS_Y, ...]
        val values = FloatArray(9)
        imageMatrix.getValues(values)
        val a = values[0]
        val c = values[1]
        val b = values[3]
        val d = values[4]
        val viewDx = -(a * dx + c * dy)
        val viewDy = -(b * dx + d * dy)
        imageMatrix.postTranslate(viewDx, viewDy)
    }

    // ---------------------------------------------------------------------------------------
    // Aspect ratio helpers
    // ---------------------------------------------------------------------------------------

    private fun constrainCropToRatio(current: RectF, ratio: Float): RectF {
        val w = current.width()
        val h = current.height()
        if (w <= 0f || h <= 0f) return RectF(current)
        var newW: Float
        var newH: Float
        if (w / h > ratio) {
            newH = h
            newW = h * ratio
        } else {
            newW = w
            newH = w / ratio
        }
        val fitted = fitRectInWorkspace(current.centerX(), current.centerY(), newW, newH)
        // fitRectInWorkspace keeps the ratio because both dimensions are scaled uniformly.
        return fitted
    }

    private fun snapRatioIfFree(): Boolean {
        if (fixedAspectRatio != null) return false
        val w = cropRect.width()
        val h = cropRect.height()
        if (w <= 0f || h <= 0f) return false
        val ratio = w / h
        val candidates = floatArrayOf(
            1f, 4f / 3f, 3f / 4f, 16f / 9f, 9f / 16f, 3f / 2f, 2f / 3f,
            5f / 4f, 4f / 5f, 7f / 5f, 5f / 7f
        )
        var best: Float? = null
        var bestDiff = Float.MAX_VALUE
        candidates.forEach { candidate ->
            val diff = abs(ratio - candidate) / candidate
            if (diff < 0.022f && diff < bestDiff) {
                bestDiff = diff
                best = candidate
            }
        }
        val snap = best ?: return false
        val cx = cropRect.centerX()
        val cy = cropRect.centerY()
        // Keep the crop inside the workspace while snapping to the exact ratio.
        var newH = h
        var newW = newH * snap
        if (newW > workspace.width()) {
            newW = workspace.width()
            newH = newW / snap
        }
        if (newH > workspace.height()) {
            newH = workspace.height()
            newW = newH * snap
        }
        val snapped = fitRectInWorkspace(cx, cy, newW, newH)
        if (abs(snapped.width() - w) > 0.5f || abs(snapped.height() - h) > 0.5f) {
            cropRect.set(snapped)
            ensureCoverage()
            return true
        }
        return false
    }

    private fun ratioLabelFromCrop(): String {
        if (fixedAspectRatio != null) {
            return fixedAspectRatioLabel ?: formatRatioLabel(fixedAspectRatio!!)
        }
        val w = cropRect.width()
        val h = cropRect.height()
        if (w <= 0f || h <= 0f) return "1:1"
        return formatRatioLabel(w / h)
    }

    private fun formatRatioLabel(ratio: Float): String {
        if (ratio <= 0f) return "1:1"
        val candidates = linkedMapOf(
            1f to "1:1",
            4f / 3f to "4:3",
            3f / 4f to "3:4",
            16f / 9f to "16:9",
            9f / 16f to "9:16",
            3f / 2f to "3:2",
            2f / 3f to "2:3",
            5f / 4f to "5:4",
            4f / 5f to "4:5",
            7f / 5f to "7:5",
            5f / 7f to "5:7"
        )
        candidates.forEach { (value, label) ->
            if (abs(ratio - value) / value < 0.012f) return label
        }
        var bestP = 1
        var bestQ = 1
        var bestError = Float.MAX_VALUE
        for (q in 1..40) {
            val p = (ratio * q).roundToInt().coerceAtLeast(1)
            val error = abs(p.toFloat() / q - ratio)
            if (error < bestError) {
                bestError = error
                bestP = p
                bestQ = q
            }
        }
        return "$bestP:$bestQ"
    }

    // ---------------------------------------------------------------------------------------
    // Animated auto-fit
    // ---------------------------------------------------------------------------------------

    private fun animateCropToFit() {
        if (source == null || workspace.width() <= 0f || cropRect.width() <= 0f || cropRect.height() <= 0f) {
            return
        }
        val ratio = cropRect.width() / cropRect.height()
        var targetW = workspace.width()
        var targetH = targetW / ratio
        if (targetH > workspace.height()) {
            targetH = workspace.height()
            targetW = targetH * ratio
        }
        val targetCrop = RectF(
            workspace.centerX() - targetW / 2f,
            workspace.centerY() - targetH / 2f,
            workspace.centerX() + targetW / 2f,
            workspace.centerY() + targetH / 2f
        )
        if (abs(targetCrop.width() - cropRect.width()) < 0.75f &&
            abs(targetCrop.height() - cropRect.height()) < 0.75f &&
            abs(targetCrop.centerX() - cropRect.centerX()) < 0.75f &&
            abs(targetCrop.centerY() - cropRect.centerY()) < 0.75f
        ) {
            cropRect.set(targetCrop)
            notifyStateChanged()
            invalidate()
            return
        }

        val startCrop = RectF(cropRect)
        val scale = targetCrop.width() / startCrop.width()
        val targetMatrix = Matrix(imageMatrix)
        targetMatrix.postScale(scale, scale, startCrop.centerX(), startCrop.centerY())
        targetMatrix.postTranslate(targetCrop.centerX() - startCrop.centerX(), targetCrop.centerY() - startCrop.centerY())
        val startValues = FloatArray(9).also { imageMatrix.getValues(it) }
        val targetValues = FloatArray(9).also { targetMatrix.getValues(it) }

        fitAnimator?.cancel()
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 230L
            interpolator = DecelerateInterpolator(1.7f)
            addUpdateListener { animation ->
                val fraction = animation.animatedValue as Float
                cropRect.set(
                    lerp(startCrop.left, targetCrop.left, fraction),
                    lerp(startCrop.top, targetCrop.top, fraction),
                    lerp(startCrop.right, targetCrop.right, fraction),
                    lerp(startCrop.bottom, targetCrop.bottom, fraction)
                )
                for (i in 0 until 9) {
                    animationMatrixValues[i] = lerp(startValues[i], targetValues[i], fraction)
                }
                imageMatrix.setValues(animationMatrixValues)
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    cropRect.set(targetCrop)
                    imageMatrix.set(targetMatrix)
                    fitAnimator = null
                    if (straightenBaseScale > 0f) {
                        straightenBaseScale = matrixScale()
                    }
                    notifyStateChanged()
                    invalidate()
                }
            })
            start()
        }
        fitAnimator = animator
    }

    private fun finishFitAnimation() {
        val animator = fitAnimator ?: return
        animator.cancel()
        fitAnimator = null
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction

    // ---------------------------------------------------------------------------------------
    // Touch handling
    // ---------------------------------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (source == null || cropRect.isEmpty) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (fitAnimator?.isRunning == true) finishFitAnimation()
                activePointerId = event.getPointerId(0)
                downX = event.x
                downY = event.y
                lastX = downX
                lastY = downY
                dragStarted = false
                activeHandle = hitTestHandle(downX, downY)
                gestureMode = if (activeHandle != HANDLE_NONE) MODE_HANDLE else MODE_PAN
                gestureStartCrop.set(cropRect)
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    beginPinch(event)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (gestureMode == MODE_PINCH && event.pointerCount >= 2) {
                    updatePinch(event)
                    return true
                }
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return true
                val x = event.getX(index)
                val y = event.getY(index)
                when (gestureMode) {
                    MODE_HANDLE -> {
                        updateHandleDrag(x, y)
                        dragStarted = true
                    }
                    MODE_PAN -> {
                        val dx = x - lastX
                        val dy = y - lastY
                        if (!dragStarted && hypot(dx.toDouble(), dy.toDouble()) <= touchSlop) {
                            return true
                        }
                        dragStarted = true
                        imageMatrix.postTranslate(dx, dy)
                        clampTranslation()
                        invalidate()
                        modified = true
                    }
                }
                lastX = x
                lastY = y
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (gestureMode == MODE_PINCH) {
                    val remainingIndex = if (event.getPointerId(0) == activePointerId) 1 else 0
                    if (remainingIndex < event.pointerCount) {
                        activePointerId = event.getPointerId(remainingIndex)
                        lastX = event.getX(remainingIndex)
                        lastY = event.getY(remainingIndex)
                        gestureMode = MODE_PAN
                        dragStarted = true
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasHandle = gestureMode == MODE_HANDLE
                val wasPinch = gestureMode == MODE_PINCH
                gestureMode = MODE_NONE
                activeHandle = HANDLE_NONE
                activePointerId = MotionEvent.INVALID_POINTER_ID
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasHandle) {
                    snapRatioIfFree()
                    ratioChipVisible = false
                    animateCropToFit()
                } else if (wasPinch) {
                    clampTranslation()
                    if (straightenBaseScale > 0f) {
                        straightenBaseScale = matrixScale()
                    }
                    notifyStateChanged()
                    invalidate()
                } else if (dragStarted) {
                    clampTranslation()
                    notifyStateChanged()
                    invalidate()
                } else {
                    performClick()
                }
                dragStarted = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun beginPinch(event: MotionEvent) {
        if (event.pointerCount < 2) return
        gestureMode = MODE_PINCH
        pinchStartMatrix.set(imageMatrix)
        val x0 = event.getX(0)
        val y0 = event.getY(0)
        val x1 = event.getX(1)
        val y1 = event.getY(1)
        pinchStartDistance = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat().coerceAtLeast(1f)
        pinchStartMidX = (x0 + x1) / 2f
        pinchStartMidY = (y0 + y1) / 2f
        pinchStartScale = matrixScale()
        val minScale = minimumScale().coerceAtLeast(0.0001f)
        pinchMinScale = minScale
        pinchMaxScale = max(pinchStartScale, minScale) * MAX_ZOOM_FACTOR
        dragStarted = true
        activeHandle = HANDLE_NONE
    }

    private fun updatePinch(event: MotionEvent) {
        val index0 = event.findPointerIndex(event.getPointerId(0))
        val index1 = event.findPointerIndex(event.getPointerId(1))
        if (index0 < 0 || index1 < 0) return
        val x0 = event.getX(index0)
        val y0 = event.getY(index0)
        val x1 = event.getX(index1)
        val y1 = event.getY(index1)
        val distance = hypot((x1 - x0).toDouble(), (y1 - y0).toDouble()).toFloat().coerceAtLeast(1f)
        val midX = (x0 + x1) / 2f
        val midY = (y0 + y1) / 2f
        var factor = distance / pinchStartDistance
        val targetScale = (pinchStartScale * factor).coerceIn(pinchMinScale, pinchMaxScale)
        factor = targetScale / pinchStartScale

        val newMatrix = Matrix(pinchStartMatrix)
        newMatrix.postScale(factor, factor, pinchStartMidX, pinchStartMidY)
        newMatrix.postTranslate(midX - pinchStartMidX, midY - pinchStartMidY)
        imageMatrix.set(newMatrix)
        clampTranslation()
        modified = true
        ratioChipVisible = fixedAspectRatio != null
        invalidate()
    }

    private fun updateHandleDrag(x: Float, y: Float) {
        val dx = x - downX
        val dy = y - downY
        val start = gestureStartCrop
        val ratio = fixedAspectRatio
        val candidate = RectF(start)
        when (activeHandle) {
            HANDLE_TOP_LEFT -> {
                candidate.left = start.left + dx
                candidate.top = start.top + dy
            }
            HANDLE_TOP_RIGHT -> {
                candidate.right = start.right + dx
                candidate.top = start.top + dy
            }
            HANDLE_BOTTOM_RIGHT -> {
                candidate.right = start.right + dx
                candidate.bottom = start.bottom + dy
            }
            HANDLE_BOTTOM_LEFT -> {
                candidate.left = start.left + dx
                candidate.bottom = start.bottom + dy
            }
            HANDLE_LEFT -> candidate.left = start.left + dx
            HANDLE_TOP -> candidate.top = start.top + dy
            HANDLE_RIGHT -> candidate.right = start.right + dx
            HANDLE_BOTTOM -> candidate.bottom = start.bottom + dy
        }

        val constrained = if (ratio != null) {
            constrainHandleWithRatio(start, candidate, ratio, activeHandle)
        } else {
            constrainFreeHandle(start, candidate, activeHandle)
        }
        cropRect.set(constrained)
        ensureCoverage()
        ratioChipVisible = true
        modified = true
        invalidate()
    }

    private fun constrainFreeHandle(start: RectF, candidate: RectF, handle: Int): RectF {
        var left = candidate.left.coerceIn(workspace.left, workspace.right)
        var top = candidate.top.coerceIn(workspace.top, workspace.bottom)
        var right = candidate.right.coerceIn(workspace.left, workspace.right)
        var bottom = candidate.bottom.coerceIn(workspace.top, workspace.bottom)

        when (handle) {
            HANDLE_TOP_LEFT, HANDLE_BOTTOM_LEFT, HANDLE_LEFT -> {
                left = left.coerceAtMost(start.right - minCropSize)
            }
            HANDLE_TOP_RIGHT, HANDLE_BOTTOM_RIGHT, HANDLE_RIGHT -> {
                right = right.coerceAtLeast(start.left + minCropSize)
            }
        }
        when (handle) {
            HANDLE_TOP_LEFT, HANDLE_TOP_RIGHT, HANDLE_TOP -> {
                top = top.coerceAtMost(start.bottom - minCropSize)
            }
            HANDLE_BOTTOM_LEFT, HANDLE_BOTTOM_RIGHT, HANDLE_BOTTOM -> {
                bottom = bottom.coerceAtLeast(start.top + minCropSize)
            }
        }
        if (right - left < minCropSize) {
            if (left != start.left) left = right - minCropSize else right = left + minCropSize
        }
        if (bottom - top < minCropSize) {
            if (top != start.top) top = bottom - minCropSize else bottom = top + minCropSize
        }
        return RectF(
            left.coerceAtLeast(workspace.left),
            top.coerceAtLeast(workspace.top),
            right.coerceAtMost(workspace.right),
            bottom.coerceAtMost(workspace.bottom)
        )
    }

    private fun constrainHandleWithRatio(start: RectF, candidate: RectF, ratio: Float, handle: Int): RectF {
        return when (handle) {
            HANDLE_TOP_LEFT -> {
                val anchorX = start.right
                val anchorY = start.bottom
                ratioCorner(anchorX, anchorY, candidate.left - anchorX, candidate.top - anchorY, ratio, true, true)
            }
            HANDLE_TOP_RIGHT -> {
                val anchorX = start.left
                val anchorY = start.bottom
                ratioCorner(anchorX, anchorY, candidate.right - anchorX, candidate.top - anchorY, ratio, false, true)
            }
            HANDLE_BOTTOM_RIGHT -> {
                val anchorX = start.left
                val anchorY = start.top
                ratioCorner(anchorX, anchorY, candidate.right - anchorX, candidate.bottom - anchorY, ratio, false, false)
            }
            HANDLE_BOTTOM_LEFT -> {
                val anchorX = start.right
                val anchorY = start.top
                ratioCorner(anchorX, anchorY, candidate.left - anchorX, candidate.bottom - anchorY, ratio, true, false)
            }
            HANDLE_LEFT -> ratioHorizontalEdge(start, candidate.left, ratio, anchorLeft = false)
            HANDLE_RIGHT -> ratioHorizontalEdge(start, candidate.right, ratio, anchorLeft = true)
            HANDLE_TOP -> ratioVerticalEdge(start, candidate.top, ratio, anchorTop = false)
            HANDLE_BOTTOM -> ratioVerticalEdge(start, candidate.bottom, ratio, anchorTop = true)
            else -> RectF(start)
        }
    }

    /**
     * Corner resize with a fixed ratio. [rawW]/[rawH] are signed deltas from the anchored
     * opposite corner; [toLeft]/[toTop] describe the direction of the handle relative to the
     * anchor.
     */
    private fun ratioCorner(
        anchorX: Float,
        anchorY: Float,
        rawW: Float,
        rawH: Float,
        ratio: Float,
        toLeft: Boolean,
        toTop: Boolean,
    ): RectF {
        var w = abs(rawW)
        var h = abs(rawH)
        if (w / h > ratio) w = h * ratio else h = w / ratio
        // Enforce the minimum crop size in both dimensions while preserving the ratio.
        val minScale = max(minCropSize / w, (minCropSize / ratio) / h)
        if (minScale > 1f) {
            w *= minScale
            h *= minScale
        }
        // Shrink to fit workspace from the anchor.
        val maxW = if (toLeft) anchorX - workspace.left else workspace.right - anchorX
        val maxH = if (toTop) anchorY - workspace.top else workspace.bottom - anchorY
        val scale = min(1f, min(maxW / w, maxH / h))
        w *= scale
        h *= scale
        val left = if (toLeft) anchorX - w else anchorX
        val top = if (toTop) anchorY - h else anchorY
        return RectF(left, top, left + w, top + h)
    }

    private fun ratioHorizontalEdge(start: RectF, x: Float, ratio: Float, anchorLeft: Boolean): RectF {
        val anchorX = if (anchorLeft) start.left else start.right
        var w = abs(x - anchorX).coerceAtLeast(minCropSize * ratio)
        var h = w / ratio
        val maxW = if (anchorLeft) workspace.right - anchorX else anchorX - workspace.left
        val maxH = min(start.centerY() - workspace.top, workspace.bottom - start.centerY()) * 2f
        val scale = min(1f, min(maxW / w, maxH / h))
        w *= scale
        h *= scale
        val left = if (anchorLeft) anchorX else anchorX - w
        val top = start.centerY() - h / 2f
        return RectF(left, top, left + w, top + h)
    }

    private fun ratioVerticalEdge(start: RectF, y: Float, ratio: Float, anchorTop: Boolean): RectF {
        val anchorY = if (anchorTop) start.top else start.bottom
        var h = abs(y - anchorY).coerceAtLeast(max(minCropSize, minCropSize / ratio))
        var w = h * ratio
        val maxH = if (anchorTop) workspace.bottom - anchorY else anchorY - workspace.top
        val maxW = min(start.centerX() - workspace.left, workspace.right - start.centerX()) * 2f
        val scale = min(1f, min(maxW / w, maxH / h))
        w *= scale
        h *= scale
        val left = start.centerX() - w / 2f
        val top = if (anchorTop) anchorY else anchorY - h
        return RectF(left, top, left + w, top + h)
    }

    private fun hitTestHandle(x: Float, y: Float): Int {
        val corners = listOf(
            HANDLE_TOP_LEFT to (cropRect.left to cropRect.top),
            HANDLE_TOP_RIGHT to (cropRect.right to cropRect.top),
            HANDLE_BOTTOM_RIGHT to (cropRect.right to cropRect.bottom),
            HANDLE_BOTTOM_LEFT to (cropRect.left to cropRect.bottom),
        )
        corners.forEach { (handle, point) ->
            if (abs(x - point.first) <= cornerTouchRadius && abs(y - point.second) <= cornerTouchRadius) {
                return handle
            }
        }
        val midX = cropRect.centerX()
        val midY = cropRect.centerY()
        val withinY = y in (cropRect.top - edgeTouchWidth)..(cropRect.bottom + edgeTouchWidth)
        val withinX = x in (cropRect.left - edgeTouchWidth)..(cropRect.right + edgeTouchWidth)
        if (withinY && abs(x - midX) <= edgeTouchWidth + 14f * density) {
            if (abs(y - cropRect.top) <= edgeTouchWidth && y <= midY) return HANDLE_TOP
            if (abs(y - cropRect.bottom) <= edgeTouchWidth && y >= midY) return HANDLE_BOTTOM
        }
        if (withinX && abs(y - midY) <= edgeTouchWidth + 14f * density) {
            if (abs(x - cropRect.left) <= edgeTouchWidth && x <= midX) return HANDLE_LEFT
            if (abs(x - cropRect.right) <= edgeTouchWidth && x >= midX) return HANDLE_RIGHT
        }
        return HANDLE_NONE
    }

    // ---------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bitmap = source ?: return
        canvas.drawBitmap(bitmap, imageMatrix, bitmapPaint)

        if (cropRect.isEmpty || workspace.isEmpty) return
        // Dim everything outside the crop window.
        canvas.drawRect(0f, 0f, width.toFloat(), cropRect.top, dimPaint)
        canvas.drawRect(0f, cropRect.bottom, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawRect(0f, cropRect.top, cropRect.left, cropRect.bottom, dimPaint)
        canvas.drawRect(cropRect.right, cropRect.top, width.toFloat(), cropRect.bottom, dimPaint)

        // Rule-of-thirds grid.
        val thirdW = cropRect.width() / 3f
        val thirdH = cropRect.height() / 3f
        for (i in 1..2) {
            val x = cropRect.left + thirdW * i
            val y = cropRect.top + thirdH * i
            canvas.drawLine(x, cropRect.top, x, cropRect.bottom, gridPaint)
            canvas.drawLine(cropRect.left, y, cropRect.right, y, gridPaint)
        }
        canvas.drawRect(cropRect, borderPaint)

        // Corner brackets.
        drawCorner(canvas, cropRect.left, cropRect.top, 1f, 1f)
        drawCorner(canvas, cropRect.right, cropRect.top, -1f, 1f)
        drawCorner(canvas, cropRect.left, cropRect.bottom, 1f, -1f)
        drawCorner(canvas, cropRect.right, cropRect.bottom, -1f, -1f)

        if (ratioChipVisible || fixedAspectRatio != null) {
            drawRatioChip(canvas)
        }
    }

    private fun drawCorner(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float) {
        canvas.drawLine(x, y, x + handleLength * dx, y, handlePaint)
        canvas.drawLine(x, y, x, y + handleLength * dy, handlePaint)
    }

    private fun drawRatioChip(canvas: Canvas) {
        val label = ratioLabelFromCrop()
        val textWidth = chipTextPaint.measureText(label)
        val chipHeight = 24f * density
        val chipWidth = textWidth + 18f * density
        val margin = 8f * density
        var left = cropRect.left + margin
        var top = cropRect.top + margin
        if (left + chipWidth > cropRect.right - margin) {
            left = (cropRect.right - margin - chipWidth).coerceAtLeast(0f)
        }
        if (top + chipHeight > cropRect.bottom - margin) {
            top = (cropRect.bottom - margin - chipHeight).coerceAtLeast(0f)
        }
        val rect = RectF(left, top, left + chipWidth, top + chipHeight)
        val radius = chipHeight / 2f
        canvas.drawRoundRect(rect, radius, radius, chipPaint)
        canvas.drawRoundRect(rect, radius, radius, chipStrokePaint)
        val textBaseline = rect.centerY() - (chipTextPaint.descent() + chipTextPaint.ascent()) / 2f
        canvas.drawText(label, rect.centerX(), textBaseline, chipTextPaint)
    }

    private fun notifyStateChanged() {
        onCropStateChanged?.invoke()
    }

    companion object {
        private const val MAX_ZOOM_FACTOR = 10f

        private const val MODE_NONE = 0
        private const val MODE_HANDLE = 1
        private const val MODE_PAN = 2
        private const val MODE_PINCH = 3

        const val HANDLE_NONE = -1
        const val HANDLE_TOP_LEFT = 0
        const val HANDLE_TOP_RIGHT = 1
        const val HANDLE_BOTTOM_RIGHT = 2
        const val HANDLE_BOTTOM_LEFT = 3
        const val HANDLE_LEFT = 4
        const val HANDLE_TOP = 5
        const val HANDLE_RIGHT = 6
        const val HANDLE_BOTTOM = 7
    }
}
