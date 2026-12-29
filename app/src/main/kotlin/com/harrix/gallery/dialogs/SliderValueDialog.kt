package com.harrix.gallery.dialogs

import com.harrix.gallery.extensions.setupHarrixDialogStuff

import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.onSeekBarChangeListener
import com.harrix.gallery.databinding.DialogSliderValueBinding

class SliderValueDialog(
    private val activity: BaseSimpleActivity,
    title: String,
    initialValue: Int,
    private val minValue: Int,
    private val maxValue: Int,
    hint: String?,
    private val formatValue: (Int) -> String,
    private val callback: (Int) -> Unit,
) {
    private val binding = DialogSliderValueBinding.inflate(activity.layoutInflater)
    private var value = initialValue.coerceIn(minValue, maxValue)

    init {
        val textColor = activity.getProperTextColor()
        val primaryColor = activity.getProperPrimaryColor()
        binding.sliderValue.setTextColor(textColor)
        binding.sliderHint.apply {
            setTextColor(textColor)
            alpha = 0.7f
            text = hint
            visibility = if (hint.isNullOrEmpty()) android.view.View.GONE else android.view.View.VISIBLE
        }
        binding.sliderSeek.apply {
            max = maxValue - minValue
            progress = value - minValue
            setColors(primaryColor, primaryColor, activity.getProperBackgroundColor())
            onSeekBarChangeListener { newProgress ->
                value = minValue + newProgress
                binding.sliderValue.text = formatValue(value)
            }
        }
        binding.sliderValue.text = formatValue(value)

        activity.getAlertDialogBuilder()
            .setTitle(title)
            .setPositiveButton(org.fossify.commons.R.string.ok) { _, _ -> callback(value) }
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupHarrixDialogStuff(binding.root, this)
            }
    }
}
