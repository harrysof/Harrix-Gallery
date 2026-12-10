package org.fossify.gallery.models

import android.graphics.Bitmap

/**
 * A single imported image placed on top of the edited photo.
 *
 * The transform is stored in normalized canvas coordinates so it can be rendered
 * at any resolution: [centerX] / [centerY] are relative to the canvas size and
 * [widthFraction] is the layer width relative to the canvas width.
 */
data class EditorLayer(
    val id: Long,
    val bitmap: Bitmap,
    val name: String,
    var centerX: Float = 0.5f,
    var centerY: Float = 0.5f,
    var widthFraction: Float = 0.5f,
    var rotation: Float = 0f,
    var alpha: Int = 255,
    var visible: Boolean = true,
) {
    val aspectRatio: Float
        get() = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
}
