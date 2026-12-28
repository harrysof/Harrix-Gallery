package com.harrix.gallery.databases

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GalleryDatabaseMigrationTest {

    private lateinit var context: Context
    private val databaseName = "gallery-migration-test.db"

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.deleteDatabase(databaseName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(databaseName)
    }

    @Test
    fun migratesFromVersion4ToCurrentWithoutLosingMediaOrDirectories() {
        createLegacyDatabase(
            version = 4,
            statements = version4Schema() + listOf(
                "INSERT INTO directories (id, path, thumbnail, filename, media_count, last_modified, date_taken, size, location, media_types) " +
                    "VALUES (1, '/storage/emulated/0/Pictures/Trips', '/storage/emulated/0/Pictures/Trips/a.jpg', 'Trips', 1, 101, 202, 303, 0, 1)",
                "INSERT INTO media (id, filename, full_path, parent_path, last_modified, date_taken, size, type, is_favorite, deleted_ts) " +
                    "VALUES (1, 'a.jpg', '/storage/emulated/0/Pictures/Trips/a.jpg', '/storage/emulated/0/Pictures/Trips', 101, 202, 303, 1, 1, 0)",
            )
        )

        val database = GalleryDatabase.databaseBuilder(context, databaseName)
            .allowMainThreadQueries()
            .build()
        try {
            val directory = database.DirectoryDao().getAll().single()
            assertEquals("/storage/emulated/0/Pictures/Trips", directory.path)
            assertEquals("Trips", directory.name)
            assertEquals("", directory.sortValue)

            val medium = database.MediumDao().getMediaFromPath("/storage/emulated/0/Pictures/Trips").single()
            assertEquals("a.jpg", medium.name)
            assertEquals(0, medium.videoDuration)
            assertEquals(0L, medium.mediaStoreId)
            assertTrue(medium.isFavorite)

            assertTrue(database.WidgetsDao().getWidgets().isEmpty())
            assertTrue(database.FavoritesDao().getValidFavoritePaths().isEmpty())
        } finally {
            database.close()
        }
    }

    @Test
    fun migrationsPreserveWidgetsFavoritesAndOtherRowsThroughVersion10() {
        createLegacyDatabase(
            version = 7,
            statements = version7Schema() + listOf(
                "INSERT INTO widgets (id, widget_id, folder_path) VALUES (1, 42, '/storage/emulated/0/DCIM/Camera')",
                "INSERT INTO favorites (id, full_path, filename, parent_path) " +
                    "VALUES (1, '/storage/emulated/0/DCIM/Camera/favorite.jpg', 'favorite.jpg', '/storage/emulated/0/DCIM/Camera')",
                "INSERT INTO media (id, filename, full_path, parent_path, last_modified, date_taken, size, type, video_duration, is_favorite, deleted_ts) " +
                    "VALUES (1, 'favorite.jpg', '/storage/emulated/0/DCIM/Camera/favorite.jpg', '/storage/emulated/0/DCIM/Camera', 111, 222, 333, 1, 7, 1, 0)",
                "INSERT INTO date_takens (id, full_path, filename, parent_path, date_taken, last_fixed) " +
                    "VALUES (1, '/storage/emulated/0/DCIM/Camera/favorite.jpg', 'favorite.jpg', '/storage/emulated/0/DCIM/Camera', 222, 1)",
                "INSERT INTO directories (id, path, thumbnail, filename, media_count, last_modified, date_taken, size, location, media_types) " +
                    "VALUES (1, '/storage/emulated/0/DCIM/Camera', '/storage/emulated/0/DCIM/Camera/favorite.jpg', 'Camera', 1, 111, 222, 333, 0, 1)",
            )
        )

        val database = GalleryDatabase.databaseBuilder(context, databaseName)
            .allowMainThreadQueries()
            .build()
        try {
            val widget = database.WidgetsDao().getWidgets().single()
            assertEquals(42, widget.widgetId)
            assertEquals("/storage/emulated/0/DCIM/Camera", widget.folderPath)

            assertEquals(
                listOf("/storage/emulated/0/DCIM/Camera/favorite.jpg"),
                database.FavoritesDao().getValidFavoritePaths()
            )

            val medium = database.MediumDao().getMediaFromPath("/storage/emulated/0/DCIM/Camera").single()
            assertEquals("favorite.jpg", medium.name)
            assertEquals(7, medium.videoDuration)
            assertEquals(0L, medium.mediaStoreId)

            val dateTaken = database.DateTakensDao().getAllDateTakens().single()
            assertEquals("favorite.jpg", dateTaken.filename)
            assertEquals(0L, dateTaken.lastModified)

            val directory = database.DirectoryDao().getAll().single()
            assertEquals(1, directory.mediaCnt)
            assertEquals("", directory.sortValue)
        } finally {
            database.close()
        }
    }

    @Test
    fun unsupportedVersionFailsWithoutDestroyingData() {
        createLegacyDatabase(
            version = 3,
            statements = listOf(
                "CREATE TABLE marker_data (value TEXT NOT NULL)",
                "INSERT INTO marker_data (value) VALUES ('keep-me')",
            )
        )

        val database = GalleryDatabase.databaseBuilder(context, databaseName)
            .allowMainThreadQueries()
            .build()
        try {
            database.WidgetsDao().getWidgets()
            fail("Opening a database without a migration path must fail")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("Migration", ignoreCase = true))
        } finally {
            database.close()
        }

        val raw = SQLiteDatabase.openDatabase(
            context.getDatabasePath(databaseName).absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        try {
            assertEquals(3, raw.version)
            raw.rawQuery("SELECT value FROM marker_data", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("keep-me", cursor.getString(0))
                assertFalse(cursor.moveToNext())
            }
        } finally {
            raw.close()
        }
    }

    private fun createLegacyDatabase(version: Int, statements: List<String>) {
        val file = context.getDatabasePath(databaseName)
        file.parentFile?.mkdirs()
        val database = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            statements.forEach(database::execSQL)
            database.version = version
        } finally {
            database.close()
        }
    }

    private fun version4Schema() = listOf(
        "CREATE TABLE `directories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `path` TEXT NOT NULL, `thumbnail` TEXT NOT NULL, `filename` TEXT NOT NULL, `media_count` INTEGER NOT NULL, `last_modified` INTEGER NOT NULL, `date_taken` INTEGER NOT NULL, `size` INTEGER NOT NULL, `location` INTEGER NOT NULL, `media_types` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_directories_path` ON `directories` (`path`)",
        "CREATE TABLE `media` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `filename` TEXT NOT NULL, `full_path` TEXT NOT NULL, `parent_path` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `date_taken` INTEGER NOT NULL, `size` INTEGER NOT NULL, `type` INTEGER NOT NULL, `is_favorite` INTEGER NOT NULL, `deleted_ts` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_media_full_path` ON `media` (`full_path`)",
    )

    private fun version7Schema() = listOf(
        "CREATE TABLE `directories` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `path` TEXT NOT NULL, `thumbnail` TEXT NOT NULL, `filename` TEXT NOT NULL, `media_count` INTEGER NOT NULL, `last_modified` INTEGER NOT NULL, `date_taken` INTEGER NOT NULL, `size` INTEGER NOT NULL, `location` INTEGER NOT NULL, `media_types` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_directories_path` ON `directories` (`path`)",
        "CREATE TABLE `media` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `filename` TEXT NOT NULL, `full_path` TEXT NOT NULL, `parent_path` TEXT NOT NULL, `last_modified` INTEGER NOT NULL, `date_taken` INTEGER NOT NULL, `size` INTEGER NOT NULL, `type` INTEGER NOT NULL, `video_duration` INTEGER NOT NULL, `is_favorite` INTEGER NOT NULL, `deleted_ts` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_media_full_path` ON `media` (`full_path`)",
        "CREATE TABLE `widgets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `widget_id` INTEGER NOT NULL, `folder_path` TEXT NOT NULL)",
        "CREATE UNIQUE INDEX `index_widgets_widget_id` ON `widgets` (`widget_id`)",
        "CREATE TABLE `date_takens` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `full_path` TEXT NOT NULL, `filename` TEXT NOT NULL, `parent_path` TEXT NOT NULL, `date_taken` INTEGER NOT NULL, `last_fixed` INTEGER NOT NULL)",
        "CREATE UNIQUE INDEX `index_date_takens_full_path` ON `date_takens` (`full_path`)",
        "CREATE TABLE `favorites` (`id` INTEGER PRIMARY KEY AUTOINCREMENT, `full_path` TEXT NOT NULL, `filename` TEXT NOT NULL, `parent_path` TEXT NOT NULL)",
        "CREATE UNIQUE INDEX `index_favorites_full_path` ON `favorites` (`full_path`)",
    )
}
