package com.itsl3.mobile

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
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

    /** 遍历左栏全部 11 个页面（游戏组 + 支持组 + 设置），每页点一两个无害控件 */
    @Test
    fun launchMainActivityAndSwitchTabs() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        composeRule.waitForIdle()
        println("=== HOME OK ===")

        // 游戏组
        clickIfExists("下载")        // 下载页 4 页签 + 版本列表
        for (btn in listOf("Mod", "光影", "整合包", "版本下载")) clickIfExists(btn)
        clickIfExists("联机")
        clickIfExists("实例")
        for (btn in listOf("新建实例", "新建", "分享码", "导入整合包")) clickIfExists(btn)
        composeRule.waitForIdle()
        controller.get().onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        clickIfExists("首页")

        // 支持组
        clickIfExists("账号")
        clickIfExists("诊断")
        clickIfExists("提问题")
        clickIfExists("任务中心")
        clickIfExists("运行时")
        clickIfExists("插件")
        clickIfExists("设置")
        for (btn in listOf("检查更新", "查看全部")) clickIfExists(btn)

        clickIfExists("首页")
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        composeRule.waitForIdle()
        println("SMOKE TEST PASSED")
        controller.pause().stop().destroy()
    }
}
