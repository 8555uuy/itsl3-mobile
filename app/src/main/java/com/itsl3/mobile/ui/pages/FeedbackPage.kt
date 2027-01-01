package com.itsl3.mobile.ui.pages

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.BuildConfig
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel
import java.net.URLEncoder

// 桌面 FeedbackPage.qml 同构：问题类型/标题/描述/复现步骤 → 预填 GitHub Issue
@Composable
fun FeedbackPage(vm: MainViewModel) {
    val context = LocalContext.current
    val instances by vm.instances.collectAsState()
    var type by remember { mutableStateOf("启动失败") }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var includeEnvironment by remember { mutableStateOf(true) }

    fun issueUrl(): String {
        val body = buildString {
            appendLine("## 问题类型")
            appendLine(type)
            appendLine()
            appendLine("## 问题描述")
            appendLine(description)
            appendLine()
            appendLine("## 复现步骤")
            appendLine(steps)
            if (includeEnvironment) {
                appendLine()
                appendLine("## 环境信息")
                appendLine("- itsl3 (mobile): ${BuildConfig.VERSION_NAME}")
                appendLine("- 系统: Android ${android.os.Build.VERSION.RELEASE}（${android.os.Build.MODEL}）")
                appendLine("- 实例数: ${instances.size}${instances.firstOrNull()?.let { "，当前：${it.name}（MC ${it.gameVersion} / ${it.loader}）" } ?: ""}")
                appendLine("- 数据目录: ${vm.mcRoot.absolutePath}")
                appendLine()
                appendLine("日志请脱敏后另行附加。")
            }
        }
        val repo = "https://github.com/8555uuy/itsl3-mobile"
        return repo + "/issues/new?title=" + URLEncoder.encode("[$type] $title", "UTF-8") +
            "&body=" + URLEncoder.encode(body, "UTF-8")
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader("提问题", "整理信息并生成 GitHub Issue 草稿")
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("问题类型", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.secondaryText)
                    Row(Modifier.background(ItsL3.field, RoundedCornerShape(9.dp)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        listOf("启动失败", "下载失败", "Mod 冲突", "界面异常", "功能建议", "其他").forEach { t ->
                            ItsL3Chip(t, type == t) { type = t }
                        }
                    }
                }
                ItsL3TextField(value = title, onValueChange = { title = it }, label = "标题（用一句话概括遇到的问题）", modifier = Modifier.fillMaxWidth())
                ItsL3TextField(value = description, onValueChange = { description = it }, label = "问题描述（发生了什么？期望的结果是什么？）", singleLine = false, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp))
                ItsL3TextField(value = steps, onValueChange = { steps = it }, label = "复现步骤（1. …\n2. …\n3. …）", singleLine = false, modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp))
            }

            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("提交到 GitHub Issues", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("点击提交后会打开浏览器并预填 Issue，请检查内容、移除令牌等隐私信息后再确认提交。", fontSize = 11.sp, color = ItsL3.mutedText)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            androidx.compose.material3.Switch(
                                checked = includeEnvironment,
                                onCheckedChange = { includeEnvironment = it },
                                colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = ItsL3.accent),
                            )
                            Text("附带基础环境信息（不含账号令牌）", fontSize = 12.sp, color = ItsL3.secondaryText)
                        }
                        if (includeEnvironment) {
                            Text(
                                "将附带：版本 v${BuildConfig.VERSION_NAME}、Android ${android.os.Build.VERSION.RELEASE}（${android.os.Build.MODEL}）、实例列表与数据目录。",
                                fontSize = 10.sp, color = ItsL3.mutedText,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ItsL3Button(
                                "提交到 GitHub",
                                enabled = title.isNotBlank() && description.isNotBlank(),
                                onClick = {
                                    vm.copyText("itsl3-issue", issueUrl())
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(issueUrl()))) }
                                },
                                height = 36.dp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        Text("已同时复制 Issue 链接到剪贴板，浏览器未打开时也可手动粘贴。", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }
            }
        }
    }
}
