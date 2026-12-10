package org.fossify.gallery.views

import android.app.Activity
import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.inputmethod.EditorInfo
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.showKeyboard
import org.fossify.commons.helpers.MEDIUM_ALPHA
import org.fossify.commons.views.MyAppBarLayout
import org.fossify.gallery.R
import org.fossify.gallery.databinding.ViewHarrixSearchMenuBinding

/**
 * A Samsung Gallery style top bar.
 *
 * Collapsed state: only the search action and the standard overflow menu are visible.
 * Expanded state: the toolbar is replaced by an inline search field with back and clear buttons.
 */
class HarrixSearchMenu @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : MyAppBarLayout(context, attrs, defStyleAttr) {

    var isSearchOpen = false
        private set

    var useArrowIcon = false
        private set

    var onSearchOpenListener: (() -> Unit)? = null
    var onSearchClosedListener: (() -> Unit)? = null
    var onSearchTextChangedListener: ((text: String) -> Unit)? = null
    var onNavigateBackClickListener: (() -> Unit)? = null
    var onSearchBackPressedListener: (() -> Unit)? = null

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
    }

    fun openSearch() {
        if (isSearchOpen) {
            return
        }

        isSearchOpen = true
        binding.topToolbar.isVisible = false
        binding.searchBarContainer.isVisible = true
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
        binding.searchBarContainer.isVisible = false
        binding.topToolbar.isVisible = true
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
    fun toggleHideOnScroll(hideOnScroll: Boolean) {}

    fun toggleForceArrowBackIcon(useArrowBack: Boolean) {
        useArrowIcon = useArrowBack
        binding.topToolbar.navigationIcon = if (useArrowBack) {
            AppCompatResources.getDrawable(context, org.fossify.commons.R.drawable.ic_arrow_left_vector)
        } else {
            null
        }
        binding.topToolbar.navigationIcon?.applyColorFilter(context.getProperBackgroundColor().getContrastColor())
        binding.topToolbar.setNavigationContentDescription(
            if (useArrowBack) org.fossify.commons.R.string.back else 0
        )
    }

    fun updateColors() {
        val backgroundColor = context.getProperBackgroundColor()
        val contrastColor = backgroundColor.getContrastColor()

        setBackgroundColor(backgroundColor)
        (context as? BaseSimpleActivity)?.updateTopBarColors(this, backgroundColor)

        binding.topToolbar.setTitleTextColor(contrastColor)
        binding.topToolbar.setSubtitleTextColor(contrastColor)

        if (useArrowIcon) {
            binding.topToolbar.navigationIcon =
                AppCompatResources.getDrawable(context, org.fossify.commons.R.drawable.ic_arrow_left_vector)
        }
        binding.topToolbar.navigationIcon?.applyColorFilter(contrastColor)
        binding.topToolbar.overflowIcon =
            AppCompatResources.getDrawable(context, org.fossify.commons.R.drawable.ic_three_dots_vector)
        binding.topToolbar.overflowIcon?.applyColorFilter(contrastColor)
        binding.topToolbar.menu.findItem(R.id.search)?.icon?.applyColorFilter(contrastColor)

        binding.searchBackIcon.applyColorFilter(contrastColor)
        binding.searchClearIcon.applyColorFilter(contrastColor)
        binding.searchEditText.setTextColor(contrastColor)
        binding.searchEditText.setHintTextColor(contrastColor.adjustAlpha(MEDIUM_ALPHA))
    }
}
