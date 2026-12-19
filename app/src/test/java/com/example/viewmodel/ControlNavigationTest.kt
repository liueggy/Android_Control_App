package com.example.viewmodel

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.ui.ChassisControlScreen
import com.example.ui.theme.MyApplicationTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ControlNavigationTest {
    @get:Rule val compose = createComposeRule()

    private fun showConsole(showPreview: Boolean): ChassisViewModel {
        val model = ChassisViewModel(
            ApplicationProvider.getApplicationContext(),
            FakeBleTransport(),
            startBackgroundLoops = false,
            persistPreferences = false,
            clockMs = { 1000L }
        )
        model.setShow3dPreview(showPreview)
        compose.setContent {
            MyApplicationTheme(dynamicColor = false) { ChassisControlScreen(model) }
        }

        return model
    }

    @Test
    @Config(qualifiers = "w844dp-h390dp-land")
    fun landscapeSliderDragChangesSpeedWithoutPaging() {
        val model = showConsole(showPreview = true)
        val initialSpeed = model.uiState.value.maxV
        compose.onNodeWithTag("robot_3d_preview_card").assertIsDisplayed()
        compose.onNodeWithTag("slider_max_v").performScrollTo().assertIsDisplayed()
            .performTouchInput {
                // Material 3 extends the semantics bounds 10 dp beyond each end of the track.
                swipeLeft(startX = width - 12.dp.toPx(), endX = 12.dp.toPx())
            }
        compose.onNodeWithTag("cockpit_tab_drive").assertIsSelected()
        compose.onNodeWithTag("stop_all_button").assertIsDisplayed()
        compose.runOnIdle { assertTrue(model.uiState.value.maxV < initialSpeed) }
    }

    @Test
    fun dockAndSwipesKeepSelectionInSyncAndStopVisible() {
        val model = showConsole(showPreview = false)
        fun checkPage(tab: ControlTab) {
            compose.onNodeWithTag("cockpit_tab_${tab.name.lowercase()}").assertIsSelected()
            compose.onNodeWithTag("stop_all_button").assertIsDisplayed()
            compose.runOnIdle { assertEquals(tab, model.uiState.value.selectedTab) }
        }

        checkPage(ControlTab.DRIVE)
        compose.onNodeWithTag("control_pager").performTouchInput { swipeLeft() }
        checkPage(ControlTab.GIMBAL)
        compose.onNodeWithTag("cockpit_tab_lift").performClick()
        checkPage(ControlTab.LIFT)
        compose.onNodeWithTag("control_pager").performTouchInput { swipeRight() }
        checkPage(ControlTab.GIMBAL)
        compose.onNodeWithTag("cockpit_tab_diagnostics").performClick()
        checkPage(ControlTab.DIAGNOSTICS)
        compose.onNodeWithTag("reduce_motion_chip").performScrollTo().assertIsOff()
            .performClick().assertIsOn()
        compose.onNodeWithTag("cockpit_tab_drive").performClick()
        checkPage(ControlTab.DRIVE)
    }
}
