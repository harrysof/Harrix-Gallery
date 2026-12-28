package com.harrix.gallery.activities

import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore.Images
import android.provider.MediaStore.Video
import android.view.WindowManager
import androidx.appcompat.app.AlertDialog
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.dialogs.FilePickerDialog
import org.fossify.commons.extensions.*
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.helpers.isPiePlus
import com.harrix.gallery.R
import com.harrix.gallery.dialogs.StoragePermissionRequiredDialog
import com.harrix.gallery.extensions.addPathToDB
import com.harrix.gallery.extensions.config
import com.harrix.gallery.extensions.updateDirectoryPath
import com.harrix.gallery.helpers.getPermissionsToRequest

open class SimpleActivity : BaseSimpleActivity() {

    private var dialog: AlertDialog? = null
    private var bypassingUpstreamPackageCheck = false

    /**
     * Lets selection-capable screens replace the framework contextual action bar with the
     * custom in-app selection header + bottom action bar. Returning null keeps the default
     * platform action mode (for example text selection in search fields).
     */
    open fun onCreateSelectionActionMode(callback: android.view.ActionMode.Callback): android.view.ActionMode? = null

    override fun startActionMode(callback: android.view.ActionMode.Callback?): android.view.ActionMode? {
        if (callback is org.fossify.commons.interfaces.MyActionModeCallback) {
            onCreateSelectionActionMode(callback)?.let { return it }
        }
        return super.startActionMode(callback)
    }

    override fun startActionMode(callback: android.view.ActionMode.Callback?, type: Int): android.view.ActionMode? {
        if (callback is org.fossify.commons.interfaces.MyActionModeCallback) {
            onCreateSelectionActionMode(callback)?.let { return it }
        }
        return super.startActionMode(callback, type)
    }

    // Commons randomly shows a Fossify "fake version" dialog for any package that does
    // not start with "org.fossify.". Present that namespace only while its onCreate runs.
    override fun getPackageName(): String {
        return if (bypassingUpstreamPackageCheck) "org.fossify.gallery" else super.getPackageName()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        bypassingUpstreamPackageCheck = true
        try {
            super.onCreate(savedInstanceState)
        } finally {
            bypassingUpstreamPackageCheck = false
        }
    }

    private val observer = object : ContentObserver(null) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            super.onChange(selfChange, uri)
            if (uri != null) {
                val path = getRealPathFromURI(uri)
                if (path != null) {
                    updateDirectoryPath(path.getParentPath())
                    addPathToDB(path)
                }
            }
        }
    }

    // App icon color variants were removed; Commons requires this override, but there are no variants.
    override fun getAppIconIDs() = arrayListOf<Int>()

    override fun getAppLauncherName() = getString(R.string.app_name)

    override fun getRepositoryName() = "Gallery"

    protected fun checkNotchSupport() {
        if (isPiePlus()) {
            val cutoutMode = when {
                config.showNotch -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                else -> WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_NEVER
            }

            window.attributes.layoutInDisplayCutoutMode = cutoutMode
            if (config.showNotch) {
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            }
        }
    }

    protected fun registerFileUpdateListener() {
        try {
            contentResolver.registerContentObserver(Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(Video.Media.EXTERNAL_CONTENT_URI, true, observer)
        } catch (ignored: Exception) {
        }
    }

    protected fun unregisterFileUpdateListener() {
        try {
            contentResolver.unregisterContentObserver(observer)
        } catch (ignored: Exception) {
        }
    }

    protected fun showAddIncludedFolderDialog(callback: () -> Unit) {
        FilePickerDialog(this, config.lastFilepickerPath, false, config.shouldShowHidden, false, true) {
            config.lastFilepickerPath = it
            config.addIncludedFolder(it)
            callback()
            ensureBackgroundThread {
                scanPathRecursively(it)
            }
        }
    }

    protected fun requestMediaPermissions(enableRationale: Boolean = false, onGranted: () -> Unit) {
        when {
            hasAllPermissions(getPermissionsToRequest()) -> onGranted()
            config.showPermissionRationale -> {
                if (enableRationale) {
                    showPermissionRationale()
                } else {
                    onPermissionDenied()
                }
            }

            else -> {
                handlePartialMediaPermissions(getPermissionsToRequest(), force = true) { granted ->
                    if (granted) {
                        onGranted()
                    } else {
                        config.showPermissionRationale = true
                        showPermissionRationale()
                    }
                }
            }
        }
    }

    private fun showPermissionRationale() {
        dialog?.dismiss()
        StoragePermissionRequiredDialog(
            activity = this,
            onOkay = ::openDeviceSettings,
            onCancel = ::onPermissionDenied
        ) { dialog ->
            this.dialog = dialog
        }
    }

    private fun onPermissionDenied() {
        toast(org.fossify.commons.R.string.no_storage_permissions)
        finish()
    }
}
