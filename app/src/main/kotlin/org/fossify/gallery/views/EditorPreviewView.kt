package org.fossify.gallery.views

import android.content.Context
import android.graphics.Color
import android.graphics.RectF
import android.util.AttributeSet
import android.view.TextureView
import android.widget.FrameLayout
import org.fossify.gallery.helpers.VideoCropRect
import org.fossify.gallery.helpers.rotatedBoundingSize
import kotlin.math.min

/**
 * Shows the video with the same rotate / flip / straighten / crop geometry that the exporter
 * applies. A clipping container is sized to the visible crop, which makes the preview show exactly
 * what will be exported instead of stretching the surface.
 */
class EditorPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    val videoView = TextureView(context).apply {
        // TextureView throws UnsupportedOperationException if a background drawable is set.
        // The black background is provided by the enclosing FrameLayouts instead.
        isOpaque = true
    }

    private val contentClip = FrameLayout(context).apply {
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(Color.BLACK)
    }

    private val cropOverlay = CropOverlayView(context)

    var onCropChanged: ((VideoCropRect, Boolean) -> Unit)? = null

    private var videoWidth = 0
    private var videoHeight = 0
    private var quarterTurns = 0
    private var flipHorizontal = false
    private var straightenDegrees = 0f
    private var crop = VideoCropRect()
    private var isCropMode = false

    private var textureWidth = 0
    private var textureHeight = 0
    private var translationX = 0f
    private var translationY = 0f
    private val viewport = RectF()
    private val previewBounds = RectF()

    private val density = resources.displayMetrics.density
    private val edgeMargin = 4f * density

    init {
        clipChildren = true
        clipToPadding = true
        setBackgroundColor(Color.BLACK)
        addView(contentClip, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        contentClip.addView(videoView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(cropOverlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        cropOverlay.isActive = false
        cropOverlay.onCropChanged = { newCrop, finished ->
            crop = newCrop
            onCropChanged?.invoke(newCrop.copy(), finished)
        }
    }

    fun setVideoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (videoWidth == width && videoHeight == height) return
        videoWidth = width
        videoHeight = height
        requestLayout()
        invalidate()
    }

    fun setTransform(quarterTurns: Int, flipHorizontal: Boolean, straightenDegrees: Float) {
        this.quarterTurns = ((quarterTurns % 4) + 4) % 4
        this.flipHorizontal = flipHorizontal
        this.straightenDegrees = straightenDegrees
        requestLayout()
        invalidate()
    }

    fun setCrop(newCrop: VideoCropRect) {
        crop = newCrop.copy()
        cropOverlay.setCropSilently(crop)
        requestLayout()
        invalidate()
    }

    fun getCrop(): VideoCropRect = crop.copy()

    fun setCropMode(enabled: Boolean) {
        isCropMode = enabled
        cropOverlay.isActive = enabled
        requestLayout()
        invalidate()
    }

    fun setFixedAspectRatio(ratio: Float?) {
        cropOverlay.fixedAspectRatio = ratio
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)
        recalculateGeometry(width, height)
        contentClip.measure(
            MeasureSpec.makeMeasureSpec(viewport.width().toInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(viewport.height().toInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
        )
        videoView.measure(
            MeasureSpec.makeMeasureSpec(textureWidth.coerceAtLeast(1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(textureHeight.coerceAtLeast(1), MeasureSpec.EXACTLY),
        )
        cropOverlay.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        contentClip.layout(
            viewport.left.toInt(),
            viewport.top.toInt(),
            viewport.right.toInt(),
            viewport.bottom.toInt(),
        )

        val centerX = contentClip.width / 2f + translationX
        val centerY = contentClip.height / 2f + translationY
        videoView.layout(
            (centerX - textureWidth / 2f).toInt(),
            (centerY - textureHeight / 2f).toInt(),
            (centerX + textureWidth / 2f).toInt(),
            (centerY + textureHeight / 2f).toInt(),
        )
        videoView.translationX = 0f
        videoView.translationY = 0f

        cropOverlay.layout(0, 0, width, height)
        cropOverlay.previewBounds = RectF(previewBounds)
    }

    private fun recalculateGeometry(viewWidth: Int, viewHeight: Int) {
        if (videoWidth <= 0 || videoHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) {
            textureWidth = viewWidth.coerceAtLeast(1)
            textureHeight = viewHeight.coerceAtLeast(1)
            viewport.set(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
            previewBounds.set(viewport)
            translationX = 0f
            translationY = 0f
            videoView.rotation = 0f
            videoView.scaleX = 1f
            return
        }

        val totalRotation = quarterTurns * 90f + straightenDegrees
        val (boundingWidth, boundingHeight) = rotatedBoundingSize(videoWidth, videoHeight, totalRotation)
        val availableWidth = (viewWidth - edgeMargin * 2).coerceAtLeast(1f)
        val availableHeight = (viewHeight - edgeMargin * 2).coerceAtLeast(1f)

        if (isCropMode) {
            viewport.set(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
            translationX = 0f
            translationY = 0f
            val scale = min(availableWidth / boundingWidth, availableHeight / boundingHeight)
            textureWidth = (videoWidth * scale).toInt().coerceAtLeast(1)
            textureHeight = (videoHeight * scale).toInt().coerceAtLeast(1)
            val boundingPixelWidth = boundingWidth * scale
            val boundingPixelHeight = boundingHeight * scale
            previewBounds.set(
                viewWidth / 2f - boundingPixelWidth / 2f,
                viewHeight / 2f - boundingPixelHeight / 2f,
                viewWidth / 2f + boundingPixelWidth / 2f,
                viewHeight / 2f + boundingPixelHeight / 2f,
            )
        } else {
            val cropPixelWidth = (boundingWidth * crop.width).coerceAtLeast(1f)
            val cropPixelHeight = (boundingHeight * crop.height).coerceAtLeast(1f)
            val cropAspect = cropPixelWidth / cropPixelHeight

            var viewportWidth = availableWidth
            var viewportHeight = viewportWidth / cropAspect
            if (viewportHeight > availableHeight) {
                viewportHeight = availableHeight
                viewportWidth = viewportHeight * cropAspect
            }
            val viewportLeft = (viewWidth - viewportWidth) / 2f
            val viewportTop = (viewHeight - viewportHeight) / 2f
            viewport.set(viewportLeft, viewportTop, viewportLeft + viewportWidth, viewportTop + viewportHeight)

            val scale = viewportWidth / cropPixelWidth
            textureWidth = (videoWidth * scale).toInt().coerceAtLeast(1)
            textureHeight = (videoHeight * scale).toInt().coerceAtLeast(1)
            val boundingPixelWidth = boundingWidth * scale
            val boundingPixelHeight = boundingHeight * scale
            translationX = -((crop.left + crop.right) / 2f - 0.5f) * boundingPixelWidth
            translationY = -((crop.top + crop.bottom) / 2f - 0.5f) * boundingPixelHeight

            val boundingCenterX = viewport.centerX() + translationX
            val boundingCenterY = viewport.centerY() + translationY
            previewBounds.set(
                boundingCenterX - boundingPixelWidth / 2f,
                boundingCenterY - boundingPixelHeight / 2f,
                boundingCenterX + boundingPixelWidth / 2f,
                boundingCenterY + boundingPixelHeight / 2f,
            )
        }

        videoView.rotation = totalRotation
        videoView.scaleX = if (flipHorizontal) -1f else 1f
        videoView.scaleY = 1f
        videoView.pivotX = textureWidth / 2f
        videoView.pivotY = textureHeight / 2f
        cropOverlay.setCropSilently(crop)
    }
}
