package com.harrix.gallery.helpers

import android.content.Context
import android.os.Environment
import org.fossify.commons.extensions.getSharedPrefs
import org.fossify.commons.helpers.*

private const val DEFAULT_SETTINGS_APPLIED = "default_settings_applied_v1"

// ARGB values from the exported default settings
private const val DEFAULT_TEXT_COLOR = -657929 // #FFF5F5F7
private const val DEFAULT_BACKGROUND_COLOR = -16053490 // #FF0B0B0E
private const val DEFAULT_PRIMARY_COLOR = -9663233 // #FF6C8CFF
private const val DEFAULT_ACCENT_COLOR = -9663233 // #FF6C8CFF
private const val DEFAULT_WIDGET_BG_COLOR = -434694373 // #E617171B
private const val DEFAULT_WIDGET_TEXT_COLOR = -657929 // #FFF5F5F7

private const val DEFAULT_EXTENDED_DETAILS_WINDOW_SIZE = 100
private const val DEFAULT_EXTENDED_DETAILS_BACKGROUND_OPACITY = 80
private const val DEFAULT_DIR_COLUMN_COUNT = 2
private const val DEFAULT_MEDIA_COLUMN_COUNT = 3
private const val DEFAULT_LAST_CONFLICT_RESOLUTION = 1
private const val DEFAULT_EDITOR_BRUSH_HARDNESS = 0.5f
private const val DEFAULT_EDITOR_BRUSH_SIZE = 0.05f
private const val DEFAULT_EDITOR_CROP_RATIO_X = 9.0f
private const val DEFAULT_EDITOR_CROP_RATIO_Y = 19.0f

private fun defaultPinnedFolders(): Set<String> {
    val storagePath = Environment.getExternalStorageDirectory().absolutePath
    return setOf(
        FAVORITES,
        "$storagePath/DCIM/Screenshots",
        "$storagePath/Download/Seal",
        RECYCLE_BIN,
        "$storagePath/DCIM/Camera"
    )
}

private val DEFAULT_PREFERENCES: Map<String, Any> = mapOf(
    TEXT_COLOR to DEFAULT_TEXT_COLOR,
    BACKGROUND_COLOR to DEFAULT_BACKGROUND_COLOR,
    PRIMARY_COLOR to DEFAULT_PRIMARY_COLOR,
    ACCENT_COLOR to DEFAULT_ACCENT_COLOR,
    USE_ENGLISH to false,
    WAS_USE_ENGLISH_TOGGLED to false,
    WIDGET_BG_COLOR to DEFAULT_WIDGET_BG_COLOR,
    WIDGET_TEXT_COLOR to DEFAULT_WIDGET_TEXT_COLOR,
    DATE_FORMAT to "dd/MM/yyyy",
    USE_24_HOUR_FORMAT to false,
    INCLUDED_FOLDERS to emptySet<String>(),
    EXCLUDED_FOLDERS to emptySet<String>(),
    SHOW_HIDDEN_MEDIA to false,
    FILE_LOADING_PRIORITY to PRIORITY_SPEED,
    AUTOPLAY_VIDEOS to true,
    REMEMBER_LAST_VIDEO_POSITION to false,
    LOOP_VIDEOS to true,
    GESTURE_VIDEO_PLAYER to false,
    VIDEO_PLAYER_TYPE to VIDEO_PLAYER_APP,
    ALLOW_VIDEO_GESTURES to true,
    ANIMATE_GIFS to true,
    CROP_THUMBNAILS to true,
    SHOW_THUMBNAIL_VIDEO_DURATION to true,
    SHOW_THUMBNAIL_FILE_TYPES to true,
    MARK_FAVORITE_ITEMS to true,
    SCROLL_HORIZONTALLY to false,
    ENABLE_PULL_TO_REFRESH to true,
    MAX_BRIGHTNESS to false,
    ULTRA_HDR_RENDERING to true,
    BLACK_BACKGROUND to true,
    HIDE_SYSTEM_UI to true,
    ALLOW_INSTANT_CHANGE to false,
    KEEP_SCREEN_ON to true,
    ALLOW_PHOTO_GESTURES to false,
    ALLOW_DOWN_GESTURE to true,
    ALLOW_ROTATING_WITH_GESTURES to true,
    SHOW_NOTCH to true,
    SCREEN_ROTATION to ROTATE_BY_SYSTEM_SETTING,
    ALLOW_ZOOMING_IMAGES to true,
    SHOW_HIGHEST_QUALITY to true,
    ALLOW_ONE_TO_ONE_ZOOM to false,
    SHOW_EXTENDED_DETAILS to true,
    HIDE_EXTENDED_DETAILS to true,
    EXTENDED_DETAILS to (EXT_NAME or EXT_SIZE or EXT_RESOLUTION or EXT_DATE_TAKEN),
    EXTENDED_DETAILS_WINDOW_SIZE to DEFAULT_EXTENDED_DETAILS_WINDOW_SIZE,
    EXTENDED_DETAILS_BACKGROUND_OPACITY to DEFAULT_EXTENDED_DETAILS_BACKGROUND_OPACITY,
    DELETE_EMPTY_FOLDERS to false,
    KEEP_LAST_MODIFIED to true,
    SKIP_DELETE_CONFIRMATION to false,
    BOTTOM_ACTIONS to true,
    VISIBLE_BOTTOM_ACTIONS to DEFAULT_BOTTOM_ACTIONS,
    USE_RECYCLE_BIN to true,
    SHOW_RECYCLE_BIN_AT_FOLDERS to false,
    SHOW_RECYCLE_BIN_LAST to false,
    SORT_ORDER to (SORT_BY_DATE_TAKEN or SORT_DESCENDING or SORT_USE_NUMERIC_VALUE),
    DIRECTORY_SORT_ORDER to SORT_BY_CUSTOM,
    GROUP_BY to GROUP_BY_NONE,
    GROUP_DIRECT_SUBFOLDERS to false,
    PINNED_FOLDERS to defaultPinnedFolders(),
    DISPLAY_FILE_NAMES to false,
    FILTER_MEDIA to getDefaultFileFilter(),
    DIR_COLUMN_CNT to DEFAULT_DIR_COLUMN_COUNT,
    MEDIA_COLUMN_CNT to DEFAULT_MEDIA_COLUMN_COUNT,
    SHOW_ALL to false,
    SHOW_WIDGET_FOLDER_NAME to true,
    VIEW_TYPE_FILES to VIEW_TYPE_GRID,
    VIEW_TYPE_FOLDERS to VIEW_TYPE_GRID,
    SLIDESHOW_INTERVAL to SLIDESHOW_DEFAULT_INTERVAL,
    SLIDESHOW_INCLUDE_VIDEOS to false,
    SLIDESHOW_INCLUDE_GIFS to false,
    SLIDESHOW_RANDOM_ORDER to false,
    SLIDESHOW_MOVE_BACKWARDS to false,
    SLIDESHOW_LOOP to false,
    LAST_EDITOR_CROP_ASPECT_RATIO to ASPECT_RATIO_FREE,
    LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_X to DEFAULT_EDITOR_CROP_RATIO_X,
    LAST_EDITOR_CROP_OTHER_ASPECT_RATIO_Y to DEFAULT_EDITOR_CROP_RATIO_Y,
    LAST_CONFLICT_RESOLUTION to DEFAULT_LAST_CONFLICT_RESOLUTION,
    LAST_CONFLICT_APPLY_TO_ALL to true,
    EDITOR_BRUSH_COLOR to -1,
    EDITOR_BRUSH_HARDNESS to DEFAULT_EDITOR_BRUSH_HARDNESS,
    EDITOR_BRUSH_SIZE to DEFAULT_EDITOR_BRUSH_SIZE,
    ALBUM_COVERS to "[]",
    FOLDER_THUMBNAIL_STYLE to FOLDER_STYLE_ROUNDED_CORNERS,
    FOLDER_MEDIA_COUNT to FOLDER_MEDIA_CNT_LINE,
    LIMIT_FOLDER_TITLE to false,
    THUMBNAIL_SPACING to DEFAULT_THUMBNAIL_SPACING_DP,
    FILE_ROUNDED_CORNERS to true,
    SEARCH_ALL_FILES_BY_DEFAULT to false,
    DOUBLE_TAP_ZOOM_POWER to 2f,
    VIDEO_DOUBLE_TAP_ZOOM to false,
    VIDEO_SPEED_BUTTON_SCREENSHOT to false,
    VIDEO_CONTROLS_STYLE to VIDEO_CONTROLS_STYLE_TRANSPARENT,
    VIDEO_CONTROLS_PANEL_OPACITY to DEFAULT_VIDEO_CONTROLS_OPACITY,
    VIDEO_CONTROLS_TOOLBAR_OPACITY to DEFAULT_VIDEO_CONTROLS_OPACITY,
    HIDDEN_MAIN_MENU_ITEMS to emptySet<String>(),
    HIDDEN_MEDIA_MENU_ITEMS to emptySet<String>(),
    HIDDEN_VIEWER_MENU_ITEMS to emptySet<String>()
)

fun applyDefaultSettings(context: Context) {
    val prefs = context.getSharedPrefs()
    if (!prefs.getBoolean(DEFAULT_SETTINGS_APPLIED, false)) {
        val editor = prefs.edit()
        DEFAULT_PREFERENCES.forEach { (key, value) ->
            if (prefs.contains(key)) {
                return@forEach
            }

            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toHashSet())
            }
        }
        editor.putBoolean(DEFAULT_SETTINGS_APPLIED, true)
        editor.apply()
    }
}

