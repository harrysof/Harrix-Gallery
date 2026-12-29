package com.harrix.gallery.dialogs

import com.harrix.gallery.extensions.setupHarrixDialogStuff

import androidx.appcompat.app.AlertDialog
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.ensureBackgroundThread
import com.harrix.gallery.R
import com.harrix.gallery.databinding.DialogCompressImagesBinding
import com.harrix.gallery.extensions.*
import com.harrix.gallery.helpers.hxPanelDrawable
import java.io.File
import java.util.Locale

class CompressImagesDialog(
    private val activity: BaseSimpleActivity,
    private val images: ArrayList<ImageProcessingItem>,
    private val callback: () -> Unit,
) {
    private var dialog: AlertDialog? = null
    private val binding = DialogCompressImagesBinding.inflate(activity.layoutInflater)

    init {
        binding.compressSummaryCard.background = activity.hxPanelDrawable(
            fillAlpha = 0.90f,
            radiusDp = 24f,
            border = true,
        )
        setupSummary()
        setupControls()

        val title = activity.getString(if (images.size == 1) R.string.compress_image else R.string.compress_images)
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.compress, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupHarrixDialogStuff(binding.root, this, 0, title) { alertDialog ->
                    dialog = alertDialog
                    val positiveButton = alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    val negativeButton = alertDialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                    positiveButton.setOnClickListener {
                        dialog?.setCanceledOnTouchOutside(false)
                        setControlsEnabled(false)
                        compressImages()
                    }
                }
            }
    }

    private fun setupSummary() {
        val firstImage = images.first()
        loadPreview(firstImage.path)

        if (images.size == 1) {
            binding.compressSummaryTitle.text = firstImage.path.getFilenameFromPath()
            binding.compressSummaryInfo.text = activity.getString(
                R.string.image_info,
                firstImage.fileSize.formatSize(),
                firstImage.path.getFilenameExtension().uppercase(Locale.getDefault()),
            )
            binding.compressSummaryResolution.text = "${firstImage.resolution.x} × ${firstImage.resolution.y}"
        } else {
            val totalSize = images.sumOf { it.fileSize }
            val distinctResolutions = images.map { it.resolution }.distinct()
            binding.compressSummaryTitle.text = activity.resources.getQuantityString(
                R.plurals.selected_images,
                images.size,
                images.size,
            )
            binding.compressSummaryInfo.text = totalSize.formatSize()
            binding.compressSummaryResolution.text = if (distinctResolutions.size == 1) {
                "${distinctResolutions.first().x} × ${distinctResolutions.first().y}"
            } else {
                activity.getString(R.string.several_resolutions, distinctResolutions.size)
            }
        }
    }

    private fun setupControls() {
        binding.compressRes75.text = activity.getString(R.string.percent_value, 75)
        binding.compressRes50.text = activity.getString(R.string.percent_value, 50)
        binding.compressRes25.text = activity.getString(R.string.percent_value, 25)
        binding.compressRes10.text = activity.getString(R.string.percent_value, 10)
        binding.compressRes75.isChecked = true

        binding.compressQualitySeek.onSeekBarChangeListener {
            updateQualityLabel()
        }
        binding.compressKeepResolution.setOnCheckedChangeListener { _, _ ->
            updateResolutionOptionsVisibility()
        }
        binding.compressResolutionGroup.setOnCheckedChangeListener { _, _ ->
            updateResolutionPreview()
        }

        updateQualityLabel()
        updatePngNote()
        updateResolutionOptionsVisibility()
    }

    private fun loadPreview(path: String) {
        val radius = (14f * activity.resources.displayMetrics.density).toInt()
        Glide.with(activity)
            .load(path)
            .transform(RoundedCorners(radius))
            .error(R.drawable.ic_vector_warning_colored)
            .into(binding.compressPreview)
    }

    private fun updateQualityLabel() {
        binding.compressQualityValue.text = activity.getString(
            R.string.percent_value,
            binding.compressQualitySeek.progress,
        )
    }

    private fun updatePngNote() {
        val pngCount = images.count { it.path.getFilenameExtension().equals("png", true) }
        val allPng = pngCount == images.size
        binding.compressPngNote.beVisibleIf(pngCount > 0)
        binding.compressQualitySeek.isEnabled = !allPng
        binding.compressQualitySeek.alpha = if (allPng) 0.6f else 1f
        if (pngCount > 0) {
            binding.compressPngNote.setText(
                if (allPng) {
                    R.string.png_quality_note
                } else {
                    R.string.png_quality_note_mixed
                },
            )
        }
    }

    private fun updateResolutionOptionsVisibility() {
        binding.compressResolutionOptions.beVisibleIf(!binding.compressKeepResolution.isChecked)
        updateResolutionPreview()
    }

    private fun updateResolutionPreview() {
        val percent = if (binding.compressKeepResolution.isChecked) 100 else getSelectedPercent()
        binding.compressResolutionPreview.text = activity.buildResolutionPreview(images, percent)
    }

    private fun getSelectedPercent(): Int {
        return when (binding.compressResolutionGroup.checkedRadioButtonId) {
            R.id.compress_res_50 -> 50
            R.id.compress_res_25 -> 25
            R.id.compress_res_10 -> 10
            else -> 75
        }
    }

    private fun setControlsEnabled(enabled: Boolean) {
        arrayOf(
            binding.compressQualitySeek,
            binding.compressKeepResolution,
            binding.compressResolutionGroup,
            binding.compressRes75,
            binding.compressRes50,
            binding.compressRes25,
            binding.compressRes10,
        ).forEach {
            it.isEnabled = enabled
            it.alpha = if (enabled) 1f else 0.6f
        }

        dialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.6f
        }
        dialog?.getButton(AlertDialog.BUTTON_NEGATIVE)?.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.6f
        }

        if (enabled) {
            updatePngNote()
        }
    }

    private fun compressImages() {
        binding.compressProgress.max = images.size
        binding.compressProgress.show()
        val keepResolution = binding.compressKeepResolution.isChecked
        val percent = if (keepResolution) 100 else getSelectedPercent()
        val quality = binding.compressQualitySeek.progress

        with(activity) {
            val parentPaths = images.map { it.path.getParentPath() }.distinct()
            ensureWriteAccessForPaths(parentPaths) { granted ->
                if (!granted) {
                    setControlsEnabled(true)
                    binding.compressProgress.beGone()
                    binding.compressProgress.progress = 0
                    return@ensureWriteAccessForPaths
                }

                ensureBackgroundThread {
                    val pathsToRescan = arrayListOf<String>()
                    val pathLastModifiedMap = mutableMapOf<String, Long>()
                    var successCount = 0

                    for ((index, image) in images.withIndex()) {
                        try {
                            val lastModified = File(image.path).lastModified()
                            val targetSize = image.resolution.scaledByPercent(percent)
                            val format = image.path.getCompressionFormat()
                            val success = convertImageToFile(
                                sourcePath = image.path,
                                targetPath = image.path,
                                targetSize = targetSize,
                                format = format,
                                quality = quality,
                            )

                            if (success) {
                                successCount++
                                pathsToRescan.add(image.path)
                                pathLastModifiedMap[image.path] = lastModified
                            }
                        } catch (e: OutOfMemoryError) {
                            runOnUiThread {
                                toast(org.fossify.commons.R.string.out_of_memory_error)
                            }
                        } catch (_: Exception) {
                        }

                        runOnUiThread {
                            binding.compressProgress.progress = index + 1
                        }
                    }

                    runOnUiThread {
                        val failureCount = images.size - successCount
                        if (failureCount > 0) {
                            toast(
                                resources.getQuantityString(
                                    R.plurals.failed_to_compress_images,
                                    failureCount,
                                    failureCount,
                                ),
                            )
                        } else {
                            toast(
                                resources.getQuantityString(
                                    R.plurals.images_compressed_successfully,
                                    successCount,
                                    successCount,
                                ),
                            )
                        }
                    }

                    if (pathsToRescan.isNotEmpty()) {
                        rescanPathsAndUpdateLastModified(pathsToRescan, pathLastModifiedMap) {
                            activity.runOnUiThread {
                                dialog?.dismiss()
                                callback()
                            }
                        }
                    } else {
                        activity.runOnUiThread {
                            dialog?.dismiss()
                            callback()
                        }
                    }
                }
            }
        }
    }
}
