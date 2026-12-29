package com.harrix.gallery.views

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.helpers.MEDIUM_ALPHA
import org.fossify.commons.views.MyAppBarLayout
import com.harrix.gallery.R
import com.harrix.gallery.databinding.ViewHarrixSearchMenuBinding
import com.harrix.gallery.helpers.HxMotion
import com.harrix.gallery.helpers.SelectionHeader
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.rippleDrawable
import com.harrix.gallery.helpers.roundedDrawable

/**
 * Atelier Noir top bar: a roomy large-title toolbar that morphs into a rounded inline
 * search pill. The title, icons and pill fill are all derived from the active theme
 * colors, so light custom themes, dark themes and dynamic color all stay legible.
 */
class HarrixSearchMenu @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : MyAppBarLayout(context, attrs, defStyleAttr), SelectionHeader {

    var isSearchOpen = false
        private set

    var useArrowIcon = false
        private set

    var onSearchOpenListener: (() -> Unit)? = null
    var onSearchClosedListener: (() -> Unit)? = null
    var onSearchTextChangedListener: ((text: String) -> Unit)? = null
    var onNavigateBackClickListener: (() -> Unit)? = null
    var onSearchBackPressedListener: (() -> Unit)? = null
    override var onSelectionCloseListener: (() -> Unit)? = null
    override var onSelectionSelectAllListener: (() -> Unit)? = null

    override var isSelectionMode = false
        private set

    private val binding = ViewHarrixSearchMenuBinding.inflate(LayoutInflater.from(context), this)
    private var isSetup = false

    override val toolbar: MaterialToolbar
        get() = binding.topToolbar

    fun setupMenu() {
        if (isSetup) {
            return
        }
        isSetup = true

        binding.topToolbar.setNavigationOnClickListener {
            onNavigateBackClickListener?.invoke()
        }

        binding.searchBackIcon.setOnClickListener {
            val listener = onSearchBackPressedListener
            if (listener != null) {
                listener()
            } else {
                closeSearch()
            }
        }

        binding.searchClearIcon.setOnClickListener {
            binding.searchEditText.setText("")
        }

        binding.searchEditText.onTextChangeListener { text ->
            binding.searchClearIcon.isVisible = text.isNotEmpty()
            onSearchTextChangedListener?.invoke(text)
        }

        binding.searchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                (context as? Activity)?.hideKeyboard()
                true
            } else {
                false
            }
        }

        binding.selectionClose.setOnClickListener {
            onSelectionCloseListener?.invoke()
        }
        binding.selectionSelectAll.setOnClickListener {
            onSelectionSelectAllListener?.invoke()
        }
    }

    override fun enterSelectionMode() {
        if (isSearchOpen) {
            closeSearch()
        }
        isSelectionMode = true
        binding.topToolbar.animate().cancel()
        binding.searchBarContainer.animate().cancel()
        binding.topToolbar.isVisible = false
        binding.searchBarContainer.isVisible = false
        binding.topToolbar.alpha = 1f
        binding.searchBarContainer.alpha = 1f
        binding.selectionHeader.alpha = 1f
        binding.selectionHeader.translationY = 0f
        binding.selectionHeader.isVisible = true
        if (HxMotion.animationsEnabled(context) && isAttachedToWindow) {
            binding.selectionHeader.alpha = 0f
            binding.selectionHeader.translationY = -5f
            binding.selectionHeader.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(HxMotion.FAST)
                .start()
        }
        updateSelectionHeaderColors()
    }

    override fun exitSelectionMode() {
        if (!isSelectionMode) return
        isSelectionMode = false
        binding.selectionHeader.animate().cancel()
        binding.selectionHeader.isVisible = false
        binding.selectionHeader.alpha = 1f
        binding.selectionHeader.translationY = 0f
        binding.topToolbar.animate().cancel()
        binding.topToolbar.isVisible = true
        binding.topToolbar.alpha = 1f
        binding.topToolbar.translationY = 0f
        if (HxMotion.animationsEnabled(context) && isAttachedToWindow) {
            binding.topToolbar.alpha = 0f
            binding.topToolbar.translationY = -4f
            binding.topToolbar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(HxMotion.STANDARD)
                .start()
        }
        updateColors()
    }

    override fun updateSelectionState(count: Int, allSelected: Boolean, canSelectAll: Boolean) {
        binding.selectionTitle.text =
            context.resources.getQuantityString(R.plurals.selection_count, count, count)
        binding.selectionSelectAll.isVisible = canSelectAll
        binding.selectionSelectAll.text = context.getString(
            if (allSelected) R.string.selection_deselect_all else R.string.selection_select_all
        )
    }

    fun openSearch() {
        if (isSearchOpen) {
            return
        }


        isSearchOpen = true
        val animate = HxMotion.animationsEnabled(context) && isAttachedToWindow
        if (animate) {
            binding.topToolbar.animate().cancel()
            binding.searchBarContainer.animate().cancel()
            binding.topToolbar.animate()
                .alpha(0f)
                .translationY(-6f)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    binding.topToolbar.isVisible = false
                    binding.topToolbar.alpha = 1f
                    binding.topToolbar.translationY = 0f
                }
                .start()
            binding.searchBarContainer.alpha = 0f
            binding.searchBarContainer.translationY = 8f
            binding.searchBarContainer.isVisible = true
            binding.searchBarContainer.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(HxMotion.STANDARD)
                .start()
        } else {
            binding.topToolbar.isVisible = false
            binding.searchBarContainer.alpha = 1f
            binding.searchBarContainer.translationY = 0f
            binding.searchBarContainer.isVisible = true
        }
        binding.searchEditText.post {
            binding.searchEditText.requestFocus()
            (context as? Activity)?.showKeyboard(binding.searchEditText)
        }

        onSearchOpenListener?.invoke()
    }

    fun closeSearch() {
        val wasOpen = isSearchOpen
        isSearchOpen = false
        binding.searchEditText.setText("")
        val animate = HxMotion.animationsEnabled(context) && isAttachedToWindow
        if (animate) {
            binding.searchBarContainer.animate().cancel()
            binding.topToolbar.animate().cancel()
            binding.searchBarContainer.animate()
                .alpha(0f)
                .translationY(6f)
                .setDuration(HxMotion.FAST)
                .withEndAction {
                    binding.searchBarContainer.isVisible = false
                    binding.searchBarContainer.alpha = 1f
                    binding.searchBarContainer.translationY = 0f
                }
                .start()
            binding.topToolbar.alpha = 0f
            binding.topToolbar.translationY = -4f
            binding.topToolbar.isVisible = true
            binding.topToolbar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(HxMotion.STANDARD)
                .start()
        } else {
            binding.searchBarContainer.isVisible = false
            binding.searchBarContainer.alpha = 1f
            binding.searchBarContainer.translationY = 0f
            binding.topToolbar.isVisible = true
            binding.topToolbar.alpha = 1f
            binding.topToolbar.translationY = 0f
        }
        (context as? Activity)?.hideKeyboard()

        if (wasOpen) {
            onSearchClosedListener?.invoke()
        }
    }

    fun focusView() {
        openSearch()
    }

    fun getCurrentQuery() = binding.searchEditText.text.toString()

    fun updateHintText(text: String) {
        binding.searchEditText.hint = text
    }

    @Suppress("unused", "DEPRECATION")
    fun toggleHideOnScroll(hideOnScroll: Boolean) {
        // The Atelier bar stays anchored; scrolling keeps the search affordance reachable.
    }

    fun toggleForceArrowBackIcon(useArrowBack: Boolean) {
        useArrowIcon = useArrowBack
        binding.topToolbar.navigationIcon = if (useArrowBack) {
            AppCompatResources.getDrawable(context, R.drawable.ic_arrow_left_vector)
        } else {
            null
        }
        binding.topToolbar.navigationIcon?.applyColorFilter(context.getProperBackgroundColor().getContrastColor())
        binding.topToolbar.setNavigationContentDescription(
            if (useArrowBack) org.fossify.commons.R.string.back else 0
        )
    }

    fun updateColors() {
        val palette = context.hxPalette()
        val backgroundColor = palette.background
        val contrastColor = palette.text
        val density = resources.displayMetrics.density

        setBackgroundColor(backgroundColor)
        (context as? BaseSimpleActivity)?.updateTopBarColors(this, backgroundColor)

        binding.topToolbar.setTitleTextColor(contrastColor)
        binding.topToolbar.setSubtitleTextColor(contrastColor)
        binding.topToolbar.setNavigationIconTint(contrastColor)

        if (useArrowIcon) {
            binding.topToolbar.navigationIcon =
                AppCompatResources.getDrawable(context, R.drawable.ic_arrow_left_vector)
        }
        binding.topToolbar.navigationIcon?.applyColorFilter(contrastColor)
        binding.topToolbar.overflowIcon =
            AppCompatResources.getDrawable(context, R.drawable.ic_three_dots_vector)
        binding.topToolbar.overflowIcon?.applyColorFilter(contrastColor)
        binding.topToolbar.menu.findItem(R.id.search)?.icon?.applyColorFilter(contrastColor)

        binding.searchBackIcon.applyColorFilter(contrastColor)
        binding.searchBackIcon.scaleX = if (resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) -1f else 1f
        binding.searchClearIcon.applyColorFilter(contrastColor)
        binding.searchBackIcon.background = palette.rippleDrawable(
            fillAlpha = 0.88f,
            oval = true,
            density = density,
        )
        binding.searchClearIcon.background = palette.rippleDrawable(
            fillAlpha = 0.40f,
            oval = true,
            bordered = false,
            density = density,
        )
        binding.searchEditText.setTextColor(contrastColor)
        binding.searchEditText.setHintTextColor(palette.fill(palette.text, 0.62f))

        binding.searchPill.background = palette.roundedDrawable(
            fillColor = palette.surfaceFill(0.85f),
            cornerRadiusPx = 28f * density,
            strokeColor = palette.border,
            strokeWidthPx = density,
        )
        val iconTint = ColorStateList.valueOf(contrastColor)
        binding.searchBackIcon.imageTintList = iconTint
        binding.searchClearIcon.imageTintList = iconTint

        updateSelectionHeaderColors()
    }

    private fun updateSelectionHeaderColors() {
        val palette = context.hxPalette()
        val density = resources.displayMetrics.density

        binding.selectionTitle.setTextColor(palette.text)
        binding.selectionClose.applyColorFilter(palette.text)
        binding.selectionClose.background = palette.rippleDrawable(
            fillAlpha = 0.88f,
            oval = true,
            density = density,
        )
        binding.selectionSelectAll.setTextColor(palette.text)
        binding.selectionSelectAll.background = palette.rippleDrawable(
            fillAlpha = 0.88f,
            density = density,
        )
    }
}
