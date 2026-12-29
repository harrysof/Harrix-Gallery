package com.harrix.gallery.extensions

import android.app.Activity
import android.app.Dialog
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.harrix.gallery.R
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.roundedDrawable
import org.fossify.commons.extensions.applyFontToViewRecursively
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.views.MyTextView

/**
 * App-styled replacement for the Commons dialog setup helper. Keeps all existing callback and
 * color behavior while drawing every dialog as a 28dp, 92%-opacity surface with a 1dp border
 * derived from the active theme, so the border remains visible on light themes too.
 */
fun Activity.setupHarrixDialogStuff(
    view: View,
    dialog: AlertDialog.Builder,
    titleId: Int = 0,
    titleText: String = "",
    cancelOnTouchOutside: Boolean = true,
    callback: ((alertDialog: AlertDialog) -> Unit)? = null,
) {
    if (isDestroyed || isFinishing) {
        return
    }

    val palette = hxPalette()
    if (view is ViewGroup) {
        updateTextColors(view)
    } else if (view is MyTextView) {
        view.setColors(palette.text, palette.accent, palette.background)
    }

    val density = resources.displayMetrics.density
    val background = palette.roundedDrawable(
        fillColor = palette.surfaceFill(0.92f),
        cornerRadiusPx = 28f * density,
        strokeColor = palette.border,
        strokeWidthPx = density,
    )
    val titleTypeface = ResourcesCompat.getFont(this, R.font.manrope_semibold)
    val buttonTypeface = ResourcesCompat.getFont(this, R.font.manrope_semibold)
    fun dp(value: Int): Int = (value * density).toInt()

    fun styleButtons(alert: AlertDialog) {
        val buttons = listOf(
            Dialog.BUTTON_POSITIVE,
            Dialog.BUTTON_NEGATIVE,
            Dialog.BUTTON_NEUTRAL,
        )
        buttons.forEach { which ->
            alert.getButton(which)?.apply {
                setTextColor(palette.accent)
                typeface = buttonTypeface ?: typeface
                minHeight = dp(48)
            }
        }
    }

    if (dialog is MaterialAlertDialogBuilder) {
        val alert = dialog.create()
        if (titleId != 0) {
            alert.setTitle(getString(titleId))
        } else if (titleText.isNotEmpty()) {
            alert.setTitle(titleText)
        }
        alert.setView(view)
        alert.setCancelable(cancelOnTouchOutside)
        if (!isFinishing) {
            alert.show()
        }
        alert.window?.setBackgroundDrawable(background)
        alert.findViewById<TextView>(androidx.appcompat.R.id.alertTitle)?.apply {
            setTextColor(palette.text)
            typeface = titleTypeface ?: typeface
        }
        styleButtons(alert)
        applyFontToViewRecursively(view)
        callback?.invoke(alert)
    } else {
        var titleView: TextView? = null
        if (titleId != 0 || titleText.isNotEmpty()) {
            titleView = TextView(this).apply {
                text = if (titleText.isNotEmpty()) titleText else getString(titleId)
                setTextColor(palette.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                typeface = titleTypeface
                setPadding(dp(24), dp(24), dp(24), dp(8))
            }
        }

        val alert = dialog.create()
        alert.setView(view)
        alert.requestWindowFeature(Window.FEATURE_NO_TITLE)
        titleView?.let { alert.setCustomTitle(it) }
        alert.setCanceledOnTouchOutside(cancelOnTouchOutside)
        if (!isFinishing) {
            alert.show()
        }
        styleButtons(alert)
        applyFontToViewRecursively(view)
        alert.window?.setBackgroundDrawable(background)
        callback?.invoke(alert)
    }
}
