package com.harrix.gallery.dialogs

import com.harrix.gallery.extensions.setupHarrixDialogStuff

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.views.MyAppCompatCheckbox
import com.harrix.gallery.R
import com.harrix.gallery.extensions.config
import com.harrix.gallery.helpers.SelectionKind
import com.harrix.gallery.helpers.collectMenuItems
import com.harrix.gallery.helpers.inflateMenuForVisibility
import com.harrix.gallery.helpers.menuItemStableKey

/**
 * Lets the user choose which actions appear directly in the bottom selection bar for selected
 * photos/videos and for selected folders. Everything else stays available under More.
 */
class ManageSelectionToolbarDialog(private val activity: BaseSimpleActivity) {
    private val density = activity.resources.displayMetrics.density
    private val backgroundColor = activity.getProperBackgroundColor()
    private val textColor = activity.getProperTextColor()
    private val primaryColor = activity.getProperPrimaryColor()

    private val mediaGroups = buildGroups(SelectionKind.MEDIA)
    private val folderGroups = buildGroups(SelectionKind.FOLDERS)
    private val mediaSelection = LinkedHashSet<String>().apply {
        addAll(activity.config.selectionMediaActions)
    }
    private val folderSelection = LinkedHashSet<String>().apply {
        addAll(activity.config.selectionFolderActions)
    }

    private var currentKind = SelectionKind.MEDIA
    private val checkboxHolder = LinearLayout(activity)
    private val mediaTab = TextView(activity)
    private val folderTab = TextView(activity)

    fun show() {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setPadding(dp(24), dp(8), dp(24), dp(4))
        }

        val description = TextView(activity).apply {
            text = activity.getString(R.string.selection_toolbar_description)
            textSize = 12f
            setTextColor(ColorUtils.setAlphaComponent(textColor, 180))
            typeface = ResourcesCompat.getFont(activity, R.font.manrope_regular) ?: Typeface.DEFAULT
        }
        content.addView(description)

        val tabRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(14)
                bottomMargin = dp(10)
            }
        }
        setupTab(mediaTab, activity.getString(R.string.selection_toolbar_media))
        setupTab(folderTab, activity.getString(R.string.selection_toolbar_folders))
        mediaTab.setOnClickListener { switchKind(SelectionKind.MEDIA) }
        folderTab.setOnClickListener { switchKind(SelectionKind.FOLDERS) }
        tabRow.addView(mediaTab, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        tabRow.addView(folderTab, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        content.addView(tabRow)

        checkboxHolder.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                minOf((activity.resources.displayMetrics.heightPixels * 0.42f).toInt(), dp(420)).coerceAtLeast(dp(200))
            )
            isFillViewport = false
            overScrollMode = ScrollView.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        scroll.addView(checkboxHolder)
        content.addView(scroll)

        refreshTabStyles()
        populateCheckboxes()

        activity.getAlertDialogBuilder()
            .setTitle(R.string.selection_toolbar_title)
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ ->
                commitCurrentTab()
                activity.config.selectionMediaActions = mediaSelection.toSet()
                activity.config.selectionFolderActions = folderSelection.toSet()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupHarrixDialogStuff(content, this)
            }
    }

    private fun setupTab(tab: TextView, label: String) {
        tab.text = label
        tab.gravity = Gravity.CENTER
        tab.textSize = 14f
        tab.typeface = ResourcesCompat.getFont(activity, R.font.manrope_semibold) ?: Typeface.DEFAULT_BOLD
        tab.isClickable = true
        tab.isFocusable = true
    }

    private fun switchKind(kind: SelectionKind) {
        if (currentKind == kind) return
        commitCurrentTab()
        currentKind = kind
        refreshTabStyles()
        populateCheckboxes()
    }

    private fun commitCurrentTab() {
        checkboxHolder.tag = null
        val groups = if (currentKind == SelectionKind.MEDIA) mediaGroups else folderGroups
        val selection = if (currentKind == SelectionKind.MEDIA) mediaSelection else folderSelection
        for (i in 0 until checkboxHolder.childCount) {
            val checkbox = checkboxHolder.getChildAt(i) as? MyAppCompatCheckbox ?: continue
            val group = checkbox.tag as? ActionGroup ?: continue
            if (checkbox.isChecked) {
                selection.addAll(group.keys)
            } else {
                selection.removeAll(group.keys.toSet())
            }
        }
        // Keep paired keys consistent if an older config only contained one half.
        groups.forEach { group ->
            if (group.keys.any { selection.contains(it) }) {
                selection.addAll(group.keys)
            } else {
                selection.removeAll(group.keys.toSet())
            }
        }
    }

    private fun refreshTabStyles() {
        styleTab(mediaTab, currentKind == SelectionKind.MEDIA)
        styleTab(folderTab, currentKind == SelectionKind.FOLDERS)
    }

    private fun styleTab(tab: TextView, selected: Boolean) {
        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f * density
            if (selected) {
                setColor(primaryColor)
            } else {
                setColor(ColorUtils.blendARGB(backgroundColor, textColor, 0.07f))
                setStroke(dp(1), ColorUtils.blendARGB(backgroundColor, textColor, 0.12f))
            }
        }
        tab.background = background
        tab.setTextColor(if (selected) primaryColor.getContrastColor() else textColor)
        tab.isSelected = selected
    }

    private fun populateCheckboxes() {
        checkboxHolder.removeAllViews()
        val groups = if (currentKind == SelectionKind.MEDIA) mediaGroups else folderGroups
        val selection = if (currentKind == SelectionKind.MEDIA) mediaSelection else folderSelection
        groups.forEach { group ->
            val checkbox = MyAppCompatCheckbox(activity).apply {
                text = group.label
                textSize = 16f
                setTextColor(textColor)
                isChecked = group.keys.any { selection.contains(it) }
                tag = group
                minHeight = dp(48)
                setPadding(0, dp(6), 0, dp(6))
            }
            checkboxHolder.addView(
                checkbox,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
    }

    private fun buildGroups(kind: SelectionKind): List<ActionGroup> {
        val menuRes = if (kind == SelectionKind.MEDIA) R.menu.cab_media else R.menu.cab_directories
        val menu = inflateMenuForVisibility(activity, menuRes)
        val result = ArrayList<ActionGroup>()
        collectTopLevelItems(menu).forEach { item ->
            val key = menuItemStableKey(item, activity.resources) ?: return@forEach
            if (key in EXCLUDED_KEYS || key in SECONDARY_KEYS) return@forEach
            val keys = PAIRED_KEYS[key] ?: listOf(key)
            val label = item.title?.toString().orEmpty().ifEmpty { key }
            result.add(ActionGroup(keys, label))
        }
        return result
    }

    private fun collectTopLevelItems(menu: android.view.Menu): List<android.view.MenuItem> {
        val items = ArrayList<android.view.MenuItem>()
        for (i in 0 until menu.size()) {
            items.add(menu.getItem(i))
        }
        return items
    }

    private fun dp(value: Int) = (value * density).toInt().coerceAtLeast(1)

    private data class ActionGroup(val keys: List<String>, val label: String)

    private companion object {
        val PAIRED_KEYS = mapOf(
            "cab_add_to_favorites" to listOf("cab_add_to_favorites", "cab_remove_from_favorites"),
            "cab_hide" to listOf("cab_hide", "cab_unhide"),
            "cab_pin" to listOf("cab_pin", "cab_unpin"),
            "cab_lock" to listOf("cab_lock", "cab_unlock"),
            "cab_empty_recycle_bin" to listOf("cab_empty_recycle_bin", "cab_empty_disable_recycle_bin"),
            "cab_restore_recycle_bin_files" to listOf("cab_restore_recycle_bin_files"),
        )

        val SECONDARY_KEYS = setOf(
            "cab_remove_from_favorites",
            "cab_unhide",
            "cab_unpin",
            "cab_unlock",
            "cab_empty_disable_recycle_bin",
        )

        val EXCLUDED_KEYS = setOf(
            "cab_select_all",
            "cab_move_to_top",
            "cab_move_to_bottom",
            "cab_change_order",
        )
    }
}
