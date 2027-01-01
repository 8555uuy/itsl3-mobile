package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

// 桌面 PluginsPage.qml / PluginMarketPage.qml 对应入口（QuickJS 插件运行时按计划放到后续版本）
@Composable
fun PluginsPage(vm: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        PageHeader("插件", "浏览、安装与管理扩展插件（即将开放）")
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItsL3Card(Modifier.fillMaxWidth(), padding = 14.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("插件系统正在适配手机端", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ItsL3.text)
                    Text(
                        "电脑版 itsl3 的 QuickJS 插件运行时（插件市场、权限面板、热重载）将按计划移植到手机版。" +
                            "手机端会提供移动版权限子集：实例、存档、下载与网络能力可用；桌面专属的 shell、窗口能力会被安全隔离。",
                        fontSize = 12.sp, color = ItsL3.secondaryText,
                    )
                    Text("届时电脑版已安装的官方签名插件（如 JVM 参数调优助手）将可直接在手机版插件市场安装同款。", fontSize = 11.sp, color = ItsL3.mutedText)
                    Box(Modifier.fillMaxWidth().background(ItsL3.surfaceAlt, RoundedCornerShape(8.dp)).padding(12.dp), contentAlignment = Alignment.Center) {
                        Text("敬请期待后续版本", fontSize = 12.sp, color = ItsL3.mutedText)
                    }
                }
            }
        }
    }
}
