package com.harrix.gallery.views

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import com.harrix.gallery.helpers.HxVideoControlsStyle
import com.harrix.gallery.helpers.HxVideoControlsStyler
import com.harrix.gallery.helpers.effectiveVideoControlsStyle
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Compact Settings preview showing the selected video control style over a bright/dark test
 * scene. Blur is previewed with a pre-blurred copy of the mock scene; real playback uses a
 * live reduced-resolution capture of the actual video surface.
 */
class HxVideoControlsPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private var style: HxVideoControlsStyle = HxVideoControlsStyle.TRANSPARENT
    private var panelOpacity = 92
    private var toolbarOpacity = 92

    private var panelDrawable: Drawable? = null
    private var panelOverlay: Drawable? = null
    private var toolbarDrawable: Drawable? = null
    private var toolbarOverlay: Drawable? = null
    private var circleDrawable: Drawable? = null

    private var sceneBitmap: Bitmap? = null
    private var blurredSceneBitmap: Bitmap? = null

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val panelRect = RectF()
    private val toolbarRect = RectF()
    private val tempRect = RectF()
    private val clipPath = Path()
    private val iconPath = Path()

    fun updateStyle(selectedPreference: Int, panelOpacityPercent: Int, toolbarOpacityPercent: Int) {
        style = effectiveVideoControlsStyle(selectedPreference)
        panelOpacity = panelOpacityPercent.coerceIn(0, 100)
        toolbarOpacity = toolbarOpacityPercent.coerceIn(0, 100)
        ensureScene()
        val radius = 28f * density
        val circleRadius = 999f * density
        when (style) {
            HxVideoControlsStyle.BLUR -> {
                panelDrawable = null
                panelOverlay = HxVideoControlsStyler.createBlurOverlayDrawable(context, radius, oval = false)
                toolbarDrawable = null
                toolbarOverlay = HxVideoControlsStyler.createBlurOverlayDrawable(context, 999f * density, oval = false)
            }

            else -> {
                panelDrawable = HxVideoControlsStyler.createSurfaceDrawable(context, style, panelOpacity, radius, oval = false)
                panelOverlay = null
                toolbarDrawable = HxVideoControlsStyler.createSurfaceDrawable(
                    context, style, toolbarOpacity, 999f * density, oval = false
                )
                toolbarOverlay = null
            }
        }
        circleDrawable = HxVideoControlsStyler.createControlButtonDrawable(
            context,
            style,
            panelOpacity,
            circleRadius,
            oval = true,
        )
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        ensureScene()
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val outerRadius = 20f * density
        clipPath.reset()
        clipPath.addRoundRect(0f, 0f, w, h, outerRadius, outerRadius, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)

        canvas.drawBitmap(sceneBitmap!!, null, RectF(0f, 0f, w, h), bitmapPaint)

        val side = 14f * density
        val toolbarHeight = 42f * density
        val panelHeight = 92f * density
        val gap = 10f * density
        val bottom = 12f * density
        toolbarRect.set(side + 18f * density, h - bottom - toolbarHeight, w - side - 18f * density, h - bottom)
        panelRect.set(side, toolbarRect.top - gap - panelHeight, w - side, toolbarRect.top - gap)

        drawPanel(canvas)
        drawToolbar(canvas)
        canvas.restoreToCount(save)
    }

    private fun drawPanel(canvas: Canvas) {
        if (style == HxVideoControlsStyle.BLUR) {
            drawBlurredBackdrop(canvas, panelRect)
            panelOverlay?.let { drawDrawable(canvas, it, panelRect) }
        } else {
            panelDrawable?.let { drawDrawable(canvas, it, panelRect) }
        }

        val cx = panelRect.centerX()
        val topRowCenter = panelRect.top + 34f * density
        val circleRadius = 25f * density
        drawCircleButton(canvas, cx, topRowCenter, circleRadius * 1.16f, play = true)
        drawCircleButton(canvas, cx - 58f * density, topRowCenter, circleRadius * 0.82f, previous = true)
        drawCircleButton(canvas, cx + 58f * density, topRowCenter, circleRadius * 0.82f, next = true)

        val lineY = panelRect.top + 70f * density
        linePaint.strokeWidth = 2.4f * density
        linePaint.color = 0x66FFFFFF
        canvas.drawLine(panelRect.left + 54f * density, lineY, panelRect.right - 54f * density, lineY, linePaint)
        linePaint.color = 0xCCFFFFFF.toInt()
        canvas.drawLine(panelRect.left + 54f * density, lineY, panelRect.left + 118f * density, lineY, linePaint)
        canvas.drawCircle(panelRect.left + 118f * density, lineY, 4f * density, iconPaint)

        textPaint.textSize = 9.5f * density
        canvas.drawText("00:12", panelRect.left + 27f * density, lineY + 3.5f * density, textPaint)
        canvas.drawText("01:48", panelRect.right - 27f * density, lineY + 3.5f * density, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText("1x", panelRect.left + 10f * density, panelRect.top + 17f * density, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun drawCircleButton(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        play: Boolean = false,
        previous: Boolean = false,
        next: Boolean = false,
    ) {
        val d = circleDrawable
        if (d != null) {
            tempRect.set(cx - radius, cy - radius, cx + radius, cy + radius)
            drawDrawable(canvas, d, tempRect)
        }
        val glyph = radius * 0.34f
        iconPath.reset()
        when {
            play -> {
                iconPath.moveTo(cx - glyph * 0.55f, cy - glyph)
                iconPath.lineTo(cx + glyph, cy)
                iconPath.lineTo(cx - glyph * 0.55f, cy + glyph)
            }
            previous -> {
                iconPath.moveTo(cx + glyph * 0.65f, cy - glyph)
                iconPath.lineTo(cx - glyph * 0.55f, cy)
                iconPath.lineTo(cx + glyph * 0.65f, cy + glyph)
                iconPath.close()
                canvas.drawRect(cx - glyph * 0.95f, cy - glyph, cx - glyph * 0.55f, cy + glyph, iconPaint)
                canvas.drawPath(iconPath, iconPaint)
                return
            }
            next -> {
                iconPath.moveTo(cx - glyph * 0.65f, cy - glyph)
                iconPath.lineTo(cx + glyph * 0.55f, cy)
                iconPath.lineTo(cx - glyph * 0.65f, cy + glyph)
                iconPath.close()
                canvas.drawRect(cx + glyph * 0.55f, cy - glyph, cx + glyph * 0.95f, cy + glyph, iconPaint)
                canvas.drawPath(iconPath, iconPaint)
                return
            }
            else -> return
        }
        iconPath.close()
        canvas.drawPath(iconPath, iconPaint)
    }

    private fun drawToolbar(canvas: Canvas) {
        if (style == HxVideoControlsStyle.BLUR) {
            drawBlurredBackdrop(canvas, toolbarRect)
            toolbarOverlay?.let { drawDrawable(canvas, it, toolbarRect) }
        } else {
            toolbarDrawable?.let { drawDrawable(canvas, it, toolbarRect) }
        }
        val count = 5
        val step = (toolbarRect.width() - 28f * density) / (count - 1)
        val cy = toolbarRect.centerY()
        val radius = 7.5f * density
        val buttonRadius = 16f * density
        val buttonDrawable = circleDrawable
        for (i in 0 until count) {
            val cx = toolbarRect.left + 14f * density + step * i
            if (buttonDrawable != null) {
                tempRect.set(cx - buttonRadius, cy - buttonRadius, cx + buttonRadius, cy + buttonRadius)
                drawDrawable(canvas, buttonDrawable, tempRect)
            }
            if (i == 0) {
                drawMiniStar(canvas, cx, cy, radius * 0.9f)
            } else {
                linePaint.strokeWidth = 2.2f * density
                linePaint.color = 0xE6FFFFFF.toInt()
                canvas.drawCircle(cx, cy, radius * 0.55f, linePaint)
            }
        }
    }

    private fun drawMiniStar(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        iconPath.reset()
        for (i in 0 until 10) {
            val angle = Math.toRadians(-90.0 + i * 36.0)
            val r = if (i % 2 == 0) radius else radius * 0.46f
            val x = cx + (Math.cos(angle) * r).toFloat()
            val y = cy + (Math.sin(angle) * r).toFloat()
            if (i == 0) iconPath.moveTo(x, y) else iconPath.lineTo(x, y)
        }
        iconPath.close()
        canvas.drawPath(iconPath, iconPaint)
    }

    private fun drawBlurredBackdrop(canvas: Canvas, dst: RectF) {
        val scene = sceneBitmap ?: return
        val blur = blurredSceneBitmap ?: return
        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        tempRect.set(
            dst.left / w,
            dst.top / h,
            dst.right / w,
            dst.bottom / h,
        )
        val src = android.graphics.Rect(
            (tempRect.left * scene.width).toInt(),
            (tempRect.top * scene.height).toInt(),
            (tempRect.right * scene.width).toInt().coerceAtLeast(1),
            (tempRect.bottom * scene.height).toInt().coerceAtLeast(1),
        )
        val radius = 26f * density
        val save = canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(dst, radius, radius, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.drawBitmap(blur, src, dst, bitmapPaint)
        canvas.restoreToCount(save)
    }

    private fun drawDrawable(canvas: Canvas, drawable: Drawable, bounds: RectF) {
        drawable.setBounds(
            bounds.left.roundToInt(),
            bounds.top.roundToInt(),
            bounds.right.roundToInt(),
            bounds.bottom.roundToInt(),
        )
        drawable.draw(canvas)
    }

    private fun ensureScene() {
        if (sceneBitmap != null) return
        val w = 240
        val h = 150
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                0xFFFFE08A.toInt(),
                0xFF6BB8FF.toInt(),
                0xFF244B8F.toInt(),
                0xFF0A0D14.toInt(),
            ),
            floatArrayOf(0f, 0.34f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = 0xFFFFF4C4.toInt()
        canvas.drawCircle(62f, 42f, 26f, paint)
        paint.color = 0xFF0D1017.toInt()
        canvas.drawRect(150f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.color = 0xFFF3F6FF.toInt()
        canvas.drawCircle(184f, 54f, 15f, paint)
        paint.color = 0xFF2D7CFF.toInt()
        canvas.drawRect(150f, 94f, w.toFloat(), h.toFloat(), paint)
        sceneBitmap = bitmap
        blurredSceneBitmap = boxBlur(bitmap, 7)
    }

    private fun boxBlur(source: Bitmap, radius: Int): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val temp = IntArray(w * h)
        blurPass(pixels, temp, w, h, radius, horizontal = true)
        blurPass(temp, pixels, w, h, radius, horizontal = false)
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun blurPass(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val window = max(1, radius * 2 + 1)
        if (horizontal) {
            for (y in 0 until h) {
                var a = 0; var r = 0; var g = 0; var b = 0
                val row = y * w
                for (i in -radius..radius) {
                    val p = src[row + i.coerceIn(0, w - 1)]
                    a += (p ushr 24) and 0xFF; r += (p ushr 16) and 0xFF; g += (p ushr 8) and 0xFF; b += p and 0xFF
                }
                for (x in 0 until w) {
                    dst[row + x] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                    val out = src[row + (x - radius).coerceIn(0, w - 1)]
                    val inn = src[row + (x + radius + 1).coerceIn(0, w - 1)]
                    a += ((inn ushr 24) and 0xFF) - ((out ushr 24) and 0xFF)
                    r += ((inn ushr 16) and 0xFF) - ((out ushr 16) and 0xFF)
                    g += ((inn ushr 8) and 0xFF) - ((out ushr 8) and 0xFF)
                    b += (inn and 0xFF) - (out and 0xFF)
                }
            }
        } else {
            for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                for (i in -radius..radius) {
                    val p = src[i.coerceIn(0, h - 1) * w + x]
                    a += (p ushr 24) and 0xFF; r += (p ushr 16) and 0xFF; g += (p ushr 8) and 0xFF; b += p and 0xFF
                }
                for (y in 0 until h) {
                    dst[y * w + x] = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
                    val out = src[(y - radius).coerceIn(0, h - 1) * w + x]
                    val inn = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    a += ((inn ushr 24) and 0xFF) - ((out ushr 24) and 0xFF)
                    r += ((inn ushr 16) and 0xFF) - ((out ushr 16) and 0xFF)
                    g += ((inn ushr 8) and 0xFF) - ((out ushr 8) and 0xFF)
                    b += (inn and 0xFF) - (out and 0xFF)
                }
            }
        }
    }
}
