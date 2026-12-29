package com.harrix.gallery.dialogs

import com.harrix.gallery.extensions.setupHarrixDialogStuff

import android.graphics.Bitmap
import androidx.appcompat.app.AlertDialog
import com.bumptech.glide.Glide
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.ensureBackgroundThread
import com.harrix.gallery.R
import com.harrix.gallery.databinding.DialogConvertImagesBinding
import com.harrix.gallery.extensions.*
import com.harrix.gallery.helpers.hxPanelDrawable
import java.io.File
import java.util.Locale

private const val JPG_QUALITY = 95

class ConvertImagesDialog(
    private val activity: BaseSimpleActivity,
    private val images: ArrayList<ImageProcessingItem>,
    private val callback: () -> Unit,
) {
    private var dialog: AlertDialog? = null
    private val binding = DialogConvertImagesBinding.inflate(activity.layoutInflater)
    private var selectedFormat = Bitmap.CompressFormat.JPEG

    init {
        binding.convertSummaryCard.background = activity.hxPanelDrawable(
            fillAlpha = 0.90f,
            radiusDp = 24f,
            border = true,
        )
        setupSummary()
        setupControls()

        val title = activity.getString(if (images.size == 1) R.string.convert_image else R.string.convert_images)
        activity.getAlertDialogBuilder()
            .setPositiveButton(R.string.convert, null)
            .setNegativeButton(org.fossify.commons.R.string.cancel, null)
            .apply {
                activity.setupHarrixDialogStuff(binding.root, this, 0, title) { alertDialog ->
                    dialog = alertDialog
                    val positiveButton = alertDialog.getButton(AlertDialog.BUTTON_POSITIVE)
                    val negativeButton = alertDialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                    positiveButton.setOnClickListener {
                        val percent = binding.convertResizeSeek.progress + 10
                        dialog?.setCanceledOnTouchOutside(false)
                        setControlsEnabled(false)
                        convertImages(percent)
                    }
                }
            }
    }

    private fun setupSummary() {
        val firstImage = images.first()
        loadPreview(firstImage.path)

        if (images.size == 1) {
            binding.convertSummaryTitle.text = firstImage.path.getFilenameFromPath()
            binding.convertSummaryInfo.text = activity.getString(
                R.string.image_info,
                firstImage.fileSize.formatSize(),
                firstImage.path.getFilenameExtension().uppercase(Locale.getDefault()),
            )
            binding.convertSummaryResolution.text = "${firstImage.resolution.x} × ${firstImage.resolution.y}"
        } else {
            val totalSize = images.sumOf { it.fileSize }
            val distinctResolutions = images.map { it.resolution }.distinct()
            binding.convertSummaryTitle.text = activity.resources.getQuantityString(
                R.plurals.selected_images,
                images.size,
                images.size,
            )
            binding.convertSummaryInfo.text = totalSize.formatSize()
            binding.convertSummaryResolution.text = if (distinctResolutions.size == 1) {
                "${distinctResolutions.first().x} × ${distinctResolutions.first().y}"
            } else {
                activity.getString(R.string.several_resolutions, distinctResolutions.size)
            }
        }
    }

    private fun setupControls() {
        binding.convertFormatJpg.isChecked = true
        binding.convertFormatGroup.setOnCheckedChangeListener { _, checkedId ->
            selectedFormat = if (checkedId == R.id.convert_format_png) {
                Bitmap.CompressFormat.PNG
            } else {
                Bitmap.CompressFormat.JPEG
            }
            binding.convertFormatHint.setText(
                if (selectedFormat == Bitmap.CompressFormat.PNG) {
                    R.string.format_png_description
                } else {
                    R.string.format_jpg_description
                },
            )
            updateResizePreview()
        }

        binding.convertResizeSeek.onSeekBarChangeListener {
            updateResizePreview()
        }

        updateResizePreview()
    }

    private fun loadPreview(path: String) {
        val radius = (14f * activity.resources.displayMetrics.density).toInt()
        Glide.with(activity)
            .load(path)
            .transform(RoundedCorners(radius))
            .error(R.drawable.ic_vector_warning_colored)
            .into(binding.convertPreview)
    }

    private fun updateResizePreview() {
        val percent = binding.convertResizeSeek.progress + 10
        binding.convertResizePercent.text = activity.getString(R.string.percent_value, percent)
        binding.convertResolutionPreview.text = activity.buildResolutionPreview(images, percent)
    }

    private fun setControlsEnabled(enabled: Boolean) {
        arrayOf(
            binding.convertFormatGroup,
            binding.convertResizeSeek,
            binding.convertFormatJpg,
            binding.convertFormatPng,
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
    }

    private fun convertImages(percent: Int) {
        binding.convertProgress.max = images.size
        binding.convertProgress.show()
        with(activity) {
            val parentPaths = images.map { it.path.getParentPath() }.distinct()
            ensureWriteAccessForPaths(parentPaths) { granted ->
                if (!granted) {
                    setControlsEnabled(true)
                    binding.convertProgress.beGone()
                    binding.convertProgress.progress = 0
                    return@ensureWriteAccessForPaths
                }

                ensureBackgroundThread {
                    val pathsToRescan = arrayListOf<String>()
                    val pathLastModifiedMap = mutableMapOf<String, Long>()
                    var successCount = 0

                    for ((index, image) in images.withIndex()) {
                        try {
                            val targetExtension = if (selectedFormat == Bitmap.CompressFormat.PNG) "png" else "jpg"
                            val targetPath = getConvertedFilePath(image.path, targetExtension)
                            val targetSize = image.resolution.scaledByPercent(percent)
                            val quality = if (selectedFormat == Bitmap.CompressFormat.PNG) 100 else JPG_QUALITY
                            val success = convertImageToFile(
                                sourcePath = image.path,
                                targetPath = targetPath,
                                targetSize = targetSize,
                                format = selectedFormat,
                                quality = quality,
                            )

                            if (success) {
                                successCount++
                                pathsToRescan.add(targetPath)
                                pathLastModifiedMap[targetPath] = File(image.path).lastModified()
                            }
                        } catch (e: OutOfMemoryError) {
                            runOnUiThread {
                                toast(org.fossify.commons.R.string.out_of_memory_error)
                            }
                        } catch (_: Exception) {
                        }

                        runOnUiThread {
                            binding.convertProgress.progress = index + 1
                        }
                    }

                    runOnUiThread {
                        val failureCount = images.size - successCount
                        if (failureCount > 0) {
                            toast(
                                resources.getQuantityString(
                                    R.plurals.failed_to_convert_images,
                                    failureCount,
                                    failureCount,
                                ),
                            )
                        } else {
                            toast(
                                resources.getQuantityString(
                                    R.plurals.images_converted_successfully,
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
