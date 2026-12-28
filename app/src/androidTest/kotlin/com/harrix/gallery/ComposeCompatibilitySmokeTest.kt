package com.harrix.gallery

import android.graphics.Color
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.fossify.commons.activities.CustomizationActivity
import org.fossify.commons.compose.alert_dialog.rememberAlertDialogState
import org.fossify.commons.compose.theme.AppThemeSurface
import org.fossify.commons.dialogs.ColorPickerAlertDialog
import org.fossify.commons.dialogs.LineColorPickerAlertDialog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ComposeCompatibilitySmokeTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var result by mutableStateOf("pending")

    @Test
    fun commonsColorPickerDialogRendersAndConfirms() {
        runDialogTest(linePicker = false, expectedResult = "color-confirmed")
    }

    @Test
    fun commonsLineColorPickerDialogRendersAndConfirms() {
        runDialogTest(linePicker = true, expectedResult = "line-confirmed")
    }

    private fun runDialogTest(linePicker: Boolean, expectedResult: String) {
        result = "pending"
        ActivityScenario.launch(CustomizationActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val composeView = ComposeView(activity)
                activity.setContentView(composeView)
                composeView.setContent {
                    AppThemeSurface {
                        val dialogState = rememberAlertDialogState()
                        if (linePicker) {
                            LineColorPickerAlertDialog(
                                alertDialogState = dialogState,
                                color = Color.CYAN,
                                isPrimaryColorPicker = true,
                                onActiveColorChange = {},
                                onButtonPressed = { positive, _ ->
                                    result = if (positive) "line-confirmed" else "line-cancelled"
                                }
                            )
                        } else {
                            ColorPickerAlertDialog(
                                alertDialogState = dialogState,
                                color = Color.MAGENTA,
                                onActiveColorChange = {},
                                onButtonPressed = { positive, _ ->
                                    result = if (positive) "color-confirmed" else "color-cancelled"
                                }
                            )
                        }
                    }
                }
            }

            composeRule.onAllNodesWithText("OK")
                .filter(hasClickAction())
                .onFirst()
                .assertIsDisplayed()
                .performClick()
            composeRule.waitUntil(timeoutMillis = 5_000) { result != "pending" }
            assertEquals(expectedResult, result)
        }
    }
}
