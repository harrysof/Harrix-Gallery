package com.harrix.gallery.helpers

import android.content.Context
import android.content.res.Resources
import android.view.Menu
import android.view.MenuItem
import com.google.android.material.appbar.MaterialToolbar

/**
 * Helpers for the user-configurable visibility of the three-dot menus on the main page,
 * the folder (media) page and the fullscreen viewer. Items are identified by their menu
 * resource entry name so the selection survives resource id changes between builds.
 */
fun inflateMenuForVisibility(context: Context, menuRes: Int): Menu {
    val toolbar = MaterialToolbar(context)
    toolbar.inflateMenu(menuRes)
    return toolbar.menu
}

fun collectMenuItems(menu: Menu): List<MenuItem> {
    val result = ArrayList<MenuItem>()
    fun addItems(current: Menu) {
        for (i in 0 until current.size()) {
            val item = current.getItem(i)
            result.add(item)
            item.subMenu?.let { addItems(it) }
        }
    }
    addItems(menu)
    return result
}

fun menuItemStableKey(item: MenuItem, resources: Resources): String? {
    return try {
        resources.getResourceEntryName(item.itemId)
    } catch (e: Resources.NotFoundException) {
        null
    }
}

fun Menu.applyHiddenMenuItems(resources: Resources, hiddenKeys: Set<String>) {
    if (hiddenKeys.isEmpty()) return
    collectMenuItems(this).forEach { item ->
        val key = menuItemStableKey(item, resources)
        if (key != null && hiddenKeys.contains(key)) {
            item.isVisible = false
        }
    }
}
