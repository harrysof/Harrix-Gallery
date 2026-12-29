package com.harrix.gallery.dialogs

import com.harrix.gallery.extensions.setupHarrixDialogStuff

import androidx.appcompat.app.AlertDialog
import org.fossify.commons.extensions.getAlertDialogBuilder
import com.harrix.gallery.activities.SimpleActivity
import com.harrix.gallery.databinding.DialogStoragePermissionRequiredBinding

class StoragePermissionRequiredDialog(
    val activity: SimpleActivity,
    val onOkay: () -> Unit,
    val onCancel: () -> Unit,
    val callback: (dialog: AlertDialog) -> Unit
) {

    init {
        val binding = DialogStoragePermissionRequiredBinding.inflate(activity.layoutInflater)
        activity.getAlertDialogBuilder()
            .setPositiveButton(org.fossify.commons.R.string.go_to_settings) { dialog, _ ->
                dialog.dismiss()
                onOkay()
            }
            .setNegativeButton(org.fossify.commons.R.string.cancel) { dialog, _ ->
                dialog.dismiss()
                onCancel()
            }
            .apply {
                activity.setupHarrixDialogStuff(
                    view = binding.root,
                    dialog = this,
                    cancelOnTouchOutside = false,
                    callback = callback
                )
            }
    }
}
