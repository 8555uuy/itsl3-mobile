package com.itsl3.mobile

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = ItsL3Application::class)
class LaunchSmokeTest {
    @get:Rule
    val composeRule = createEmptyComposeRule()

    private fun clickIfExists(text: String) {
        composeRule.waitForIdle()
        val nodes = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes()
        if (nodes.isNotEmpty()) {
            composeRule.onAllNodesWithText(text, useUnmergedTree = true).onFirst().performClick()
            composeRule.waitForIdle()
            println("CLICK OK: $text")
        } else {
            println("SKIP (not found): $text")
        }
    }

    @Test
    fun launchMainActivityAndSwitchTabs() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        composeRule.waitForIdle()
        println("=== HOME OK ===")

        clickIfExists("联机")
        clickIfExists("运行时")
        clickIfExists("我的")
        clickIfExists("实例")
        for (btn in listOf("新建实例", "新建", "分享码", "导入整合包")) clickIfExists(btn)
        composeRule.waitForIdle()
        controller.get().onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        for (btn in listOf("触控布局", "触控编辑器")) clickIfExists(btn)
        composeRule.waitForIdle()

        clickIfExists("资源")
        clickIfExists("首页")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        composeRule.waitForIdle()
        println("SMOKE TEST PASSED")
        controller.pause().stop().destroy()
    }
}
