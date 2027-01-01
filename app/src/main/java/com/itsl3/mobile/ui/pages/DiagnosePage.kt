package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

// 桌面 DiagnosePage.qml 同构：粘贴日志离线分析（itsl3_core CrashDoctor，本地处理）
@Composable
fun DiagnosePage(vm: MainViewModel) {
    var logText by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MainViewModel.DiagItem>>(emptyList()) }
    val crash by vm.crashSummary.collectAsState()

    Column(Modifier.fillMaxSize()) {
        PageHeader("诊断", "粘贴日志离线分析崩溃与启动错误，全程本地处理")
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.weight(1.1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("日志输入", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                    TagChip("仅本地处理", ItsL3.success.copy(alpha = 0.16f))
                    ItsL3Button("开始分析", onClick = { results = vm.diagnoseLog(logText) }, enabled = logText.isNotBlank(), height = 32.dp)
                    ItsL3Button("清空", onClick = { logText = ""; results = emptyList() }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(9.dp))
                        .background(ItsL3.field).border(1.dp, ItsL3.border, RoundedCornerShape(9.dp)),
                ) {
                    androidx.compose.material3.OutlinedTextField(
                        value = logText,
                        onValueChange = { logText = it },
                        modifier = Modifier.fillMaxSize().padding(4.dp),
                        placeholder = { Text("粘贴 latest.log、crash-report 或启动错误输出…（支持 20MB）", fontSize = 11.sp, color = ItsL3.mutedText) },
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp, color = ItsL3.text),
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ItsL3.accent, unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = ItsL3.field, unfocusedContainerColor = ItsL3.field, cursorColor = ItsL3.accent,
                        ),
                    )
                }
                val c = crash
                if (c != null && (c.summaries.isNotEmpty() || c.exitCode != 0)) {
                    ItsL3Card(Modifier.fillMaxWidth(), padding = 10.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("上次游戏退出诊断（返回码 ${if (c.exitCode == -999) "未知" else c.exitCode}）", color = ItsL3.warning, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            c.summaries.take(4).forEach { Text("• $it", color = ItsL3.secondaryText, fontSize = 11.sp) }
                        }
                    }
                }
            }

            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Text("分析结果", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                if (results.isEmpty()) {
                    Text("尚无结果。把日志贴到左侧点「开始分析」，CrashDoctor 规则引擎（与电脑版同一 C++ 核心）会给出原因与修复建议。", fontSize = 12.sp, color = ItsL3.mutedText)
                } else {
                    results.forEach { item ->
                        ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Box(Modifier.background(ItsL3.warning.copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                                        Text(item.ruleId, fontSize = 9.sp, color = ItsL3.warning, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(item.summary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text, modifier = Modifier.weight(1f))
                                }
                                if (item.evidence.isNotBlank()) {
                                    Text(item.evidence, fontSize = 10.sp, color = ItsL3.mutedText, maxLines = 4, lineHeight = 14.sp)
                                }
                                if (item.suggestions.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        item.suggestions.forEach { s -> Text("• $s", fontSize = 11.sp, color = ItsL3.secondaryText) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
