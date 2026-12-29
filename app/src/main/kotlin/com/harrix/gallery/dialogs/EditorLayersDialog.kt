package com.harrix.gallery.dialogs

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.onSeekBarChangeListener
import org.fossify.commons.extensions.updateTextColors
import com.harrix.gallery.R
import com.harrix.gallery.adapters.EditorLayersAdapter
import com.harrix.gallery.databinding.DialogEditorLayersBinding
import com.harrix.gallery.views.EditorLayersView
import com.harrix.gallery.helpers.hxPalette
import com.harrix.gallery.helpers.roundedDrawable
import kotlin.math.roundToInt

class EditorLayersDialog(
    private val activity: Activity,
    private val layersView: EditorLayersView,
    private val onAddLayer: () -> Unit,
    private val onCropLayer: () -> Unit,
    private val onEraseLayer: () -> Unit,
    private val onRestoreLayer: () -> Unit,
    onDismiss: () -> Unit,
) {
    private val binding = DialogEditorLayersBinding.inflate(activity.layoutInflater)
    private val dialog = BottomSheetDialog(activity, R.style.CustomBottomSheetDialogTheme)
    private var updatingOpacity = false

    private val adapter = EditorLayersAdapter(
        context = activity,
        onSelect = { id ->
            layersView.selectLayer(id)
            refresh()
        },
        onToggleVisibility = { id -> toggleVisibility(id) }
    )

    val isOpen: Boolean
        get() = dialog.isShowing

    init {
        val density = activity.resources.displayMetrics.density
        val palette = activity.hxPalette()
        val sheetDrawable = palette.roundedDrawable(
            fillColor = palette.surfaceFill(0.92f),
            cornerRadiusPx = 28f * density,
            strokeColor = palette.border,
            strokeWidthPx = density,
            topOnly = true,
        )
        binding.layersSheetRoot.setBackgroundDrawable(sheetDrawable)
        binding.layersSheetRoot.clipToOutline = true
        dialog.setContentView(binding.layersSheetRoot)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnDismissListener { onDismiss() }

        activity.updateTextColors(binding.layersSheetRoot)
        val textColor = activity.getProperTextColor()
        val primaryColor = activity.getProperPrimaryColor()

        binding.layersAddLabel.setTextColor(primaryColor)
        binding.layersAddIcon.applyColorFilter(primaryColor)
        binding.layersHandle.backgroundTintList =
            android.content.res.ColorStateList.valueOf(palette.fill(palette.text, 0.35f))
        binding.layersReset.applyColorFilter(textColor)
        binding.layersMoveDown.applyColorFilter(textColor)
        binding.layersMoveUp.applyColorFilter(textColor)
        binding.layersDelete.applyColorFilter(textColor)
        binding.layersOpacityValue.setTextColor(textColor)
        binding.layersOpacity.setColors(textColor, primaryColor, activity.getProperBackgroundColor())

        binding.layersCropIcon.applyColorFilter(textColor)
        binding.layersCropLabel.setTextColor(primaryColor)
        binding.layersEraseIcon.applyColorFilter(textColor)
        binding.layersEraseLabel.setTextColor(primaryColor)
        binding.layersRestoreIcon.applyColorFilter(textColor)
        binding.layersRestoreLabel.setTextColor(primaryColor)

        binding.layersList.layoutManager = LinearLayoutManager(activity, RecyclerView.HORIZONTAL, false)
        binding.layersList.adapter = adapter

        binding.layersAdd.setOnClickListener { onAddLayer() }
        binding.layersCrop.setOnClickListener {
            if (layersView.selectedLayer() != null) onCropLayer()
        }
        binding.layersErase.setOnClickListener {
            if (layersView.selectedLayer() != null) onEraseLayer()
        }
        binding.layersRestore.setOnClickListener {
            if (layersView.selectedLayer() != null) onRestoreLayer()
        }
        binding.layersReset.setOnClickListener { resetSelectedLayer() }
        binding.layersMoveUp.setOnClickListener { moveSelectedLayer(1) }
        binding.layersMoveDown.setOnClickListener { moveSelectedLayer(-1) }
        binding.layersDelete.setOnClickListener { deleteSelectedLayer() }
        binding.layersOpacity.onSeekBarChangeListener { progress ->
            if (updatingOpacity) return@onSeekBarChangeListener
            val layer = layersView.selectedLayer() ?: return@onSeekBarChangeListener
            layersView.setLayerAlpha(layer.id, (progress * 255f / 100f).roundToInt())
            binding.layersOpacityValue.text = activity.getString(R.string.layer_opacity_value, progress)
        }
    }

    fun show() {
        if (!dialog.isShowing) {
            dialog.show()
        }
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        refresh()
    }

    fun dismiss() {
        dialog.dismiss()
    }

    fun refresh() {
        val layers = layersView.layerSnapshot()
        val selectedLayer = layersView.selectedLayer()
        val topFirst = layers.asReversed()
        adapter.submit(topFirst, selectedLayer?.id)

        binding.layersEmpty.beVisibleIf(layers.isEmpty())
        binding.layersList.beVisibleIf(layers.isNotEmpty())
        binding.layersControls.alpha = if (selectedLayer != null) 1f else 0.4f

        val selectedIndex = layers.indexOfFirst { it.id == selectedLayer?.id }
        val canMoveUp = selectedLayer != null && selectedIndex >= 0 && selectedIndex < layers.lastIndex
        val canMoveDown = selectedLayer != null && selectedIndex > 0
        val hasSelection = selectedLayer != null

        val toolAlpha = if (hasSelection) 1f else 0.35f
        binding.layersOpacity.isEnabled = hasSelection
        binding.layersReset.isEnabled = hasSelection
        binding.layersMoveUp.isEnabled = canMoveUp
        binding.layersMoveDown.isEnabled = canMoveDown
        binding.layersDelete.isEnabled = hasSelection
        binding.layersCrop.isEnabled = hasSelection
        binding.layersErase.isEnabled = hasSelection
        binding.layersRestore.isEnabled = hasSelection && (selectedLayer?.hasMask() == true)
        binding.layersReset.alpha = toolAlpha
        binding.layersMoveUp.alpha = if (canMoveUp) 1f else 0.35f
        binding.layersMoveDown.alpha = if (canMoveDown) 1f else 0.35f
        binding.layersDelete.alpha = toolAlpha
        binding.layersCrop.alpha = toolAlpha
        binding.layersErase.alpha = toolAlpha
        binding.layersRestore.alpha = if (binding.layersRestore.isEnabled) 1f else 0.35f

        updatingOpacity = true
        val opacity = if (selectedLayer != null) {
            (selectedLayer.alpha * 100f / 255f).roundToInt()
        } else {
            100
        }
        binding.layersOpacity.progress = opacity
        binding.layersOpacityValue.text = activity.getString(R.string.layer_opacity_value, opacity)
        updatingOpacity = false

        if (selectedLayer != null) {
            val topIndex = topFirst.indexOfFirst { it.id == selectedLayer.id }
            if (topIndex != -1) {
                binding.layersList.scrollToPosition(topIndex)
            }
        }
    }

    private fun moveSelectedLayer(offset: Int) {
        layersView.selectedLayer()?.let { layersView.moveLayer(it.id, offset) }
        refresh()
    }

    private fun resetSelectedLayer() {
        layersView.selectedLayer()?.let { layersView.resetLayer(it.id) }
        refresh()
    }

    private fun deleteSelectedLayer() {
        layersView.selectedLayer()?.let { layersView.removeLayer(it.id) }
        refresh()
    }

    private fun toggleVisibility(id: Long) {
        val layer = layersView.layerSnapshot().firstOrNull { it.id == id } ?: return
        layersView.setLayerVisible(id, !layer.visible)
        refresh()
    }
}
