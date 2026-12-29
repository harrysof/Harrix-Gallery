package com.harrix.gallery.helpers

import android.content.Context
import org.fossify.commons.models.RadioItem
import com.harrix.gallery.R

const val DEFAULT_THUMBNAIL_SPACING_DP = 3

val THUMBNAIL_SPACING_OPTIONS = listOf(0, 2, 3, 4, 6, 8, 12, 16, 24)

fun thumbnailSpacingItems(context: Context): ArrayList<RadioItem> {
    return THUMBNAIL_SPACING_OPTIONS.mapTo(ArrayList()) { value ->
        val label = if (value == 0) {
            context.getString(R.string.spacing_off)
        } else {
            context.getString(R.string.spacing_dp, value)
        }
        RadioItem(value, label)
    }
}

fun thumbnailSpacingText(context: Context, spacingDp: Int): String {
    return if (spacingDp <= 0) {
        context.getString(R.string.spacing_off)
    } else {
        context.getString(R.string.spacing_dp, spacingDp)
    }
}

fun thumbnailSpacingPx(context: Context, spacingDp: Int): Int {
    if (spacingDp <= 0) return 0
    return (spacingDp * context.resources.displayMetrics.density).toInt()
}

