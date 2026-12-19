package com.example.viewmodel

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h844dp")
class ControlNavigationTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var root: View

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
            root = LocalView.current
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

    @Test
    fun dockScrubPreviewsBeforeReleaseAndCanReverseDirection() {
        val model = showConsole(showPreview = false)
        val dock = compose.onNodeWithTag("control_dock")
        dock.performTouchInput {
            down(Offset(width * 0.125f, centerY))
            advanceEventTime(550L)
            moveTo(Offset(width * 0.875f, centerY))
        }
        compose.onNodeWithTag("cockpit_tab_diagnostics").assertIsSelected()
        compose.onNodeWithTag("diagnostics_deck_panel").assertIsDisplayed()
        compose.runOnIdle { assertEquals(ControlTab.DRIVE, model.uiState.value.selectedTab) }

        dock.performTouchInput {
            moveTo(Offset(width * 0.59f, centerY))
            up()
        }
        compose.onNodeWithTag("cockpit_tab_lift").assertIsSelected()
        compose.onNodeWithTag("lift_control_strip").assertIsDisplayed()
        compose.runOnIdle { assertEquals(ControlTab.LIFT, model.uiState.value.selectedTab) }
    }

    @Test
    fun cancellingDockScrubRestoresPageAndDoesNotTriggerTap() {
        val model = showConsole(showPreview = false)
        val dock = compose.onNodeWithTag("control_dock")
        dock.performTouchInput {
            down(Offset(width * 0.375f, centerY))
            moveTo(Offset(width * 0.875f, centerY))
        }
        compose.onNodeWithTag("cockpit_tab_diagnostics").assertIsSelected()
        dock.performTouchInput { cancel() }
        compose.onNodeWithTag("cockpit_tab_drive").assertIsSelected()
        compose.runOnIdle { assertEquals(ControlTab.DRIVE, model.uiState.value.selectedTab) }
    }

    @Test
    fun dockTicksOnCrossingAndEmergencyStopUsesDistinctFeedback() {
        showConsole(showPreview = false)
        val dock = compose.onNodeWithTag("control_dock")
        dock.performTouchInput {
            down(Offset(width * 0.125f, centerY))
            moveTo(Offset(width * 0.375f, centerY))
        }
        compose.runOnIdle {
            assertEquals(HapticFeedbackConstants.SEGMENT_TICK, shadowOf(root).lastHapticFeedbackPerformed())
        }
        dock.performTouchInput { up() }
        compose.onNodeWithTag("cockpit_tab_lift").performClick()
        compose.runOnIdle {
            assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, shadowOf(root).lastHapticFeedbackPerformed())
        }
        compose.onNodeWithTag("stop_all_button").performClick()
        compose.runOnIdle {
            assertEquals(HapticFeedbackConstants.LONG_PRESS, shadowOf(root).lastHapticFeedbackPerformed())
        }
    }

    @Test
    fun rapidRetargetingFinishesOnLastTappedPage() {
        val model = showConsole(showPreview = false)
        compose.mainClock.autoAdvance = false
        try {
            compose.onNodeWithTag("cockpit_tab_diagnostics").performClick()
            compose.mainClock.advanceTimeBy(48)
            compose.onNodeWithTag("cockpit_tab_drive").performClick()
            compose.mainClock.advanceTimeBy(32)
            compose.onNodeWithTag("cockpit_tab_gimbal").performClick()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithTag("cockpit_tab_gimbal").assertIsSelected()
        compose.onNodeWithTag("damiao_can_status_strip").assertIsDisplayed()
        compose.runOnIdle { assertEquals(ControlTab.GIMBAL, model.uiState.value.selectedTab) }
    }
}
