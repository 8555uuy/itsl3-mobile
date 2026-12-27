package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.core.java.JavaRuntimeRule
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.ui.PageHeader
import com.itsl3.mobile.ui.TagChip
import com.itsl3.mobile.ui.TasksPanel
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun HomePage(vm: MainViewModel, onNavigateTab: (Int) -> Unit) {
    val account by vm.currentAccount.collectAsState()
    val instances by vm.instances.collectAsState()
    val selected by vm.selectedInstance.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val installedJava by vm.installedJava.collectAsState()
    val crash by vm.crashSummary.collectAsState()
    val renderer by remember { mutableStateOf(vm.settings.renderer) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Box(
                modifier = Modifier.fillMaxWidth()
                    .background(Brush.linearGradient(listOf(Color(0xFF1E5A30), Color(0xFF163A3F))), RoundedCornerShape(20.dp))
                    .padding(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(48.dp).background(Color(0xFF8BC34A), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text("MC", color = Color(0xFF2E2A1F), fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("itsl3 手机版", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Text("Kotlin + Compose 原生触屏端 · 移动 JVM 游戏底座", fontSize = 12.sp, color = Color(0xFFD0E8D6))
                        }
                        Surface(color = Color(0x33FFFFFF), shape = RoundedCornerShape(8.dp)) {
                            Text("v0.1.0", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                    HorizontalDivider(color = Color(0x22FFFFFF))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(36.dp).background(Color(0x66FFFFFF), CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { Text((account?.username?.take(1) ?: "游").uppercase(), color = Color.White, fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account?.username ?: "尚未登录", color = Color.White, fontWeight = FontWeight.SemiBold)
                            Text(if (account == null) "启动时将自动创建离线账号 Steve" else if (account!!.type.name == "MICROSOFT") "微软正版登录" else "离线账号（免登录直连单机）", color = Color(0xBFFFFFFF), fontSize = 11.sp)
                        }
                        OutlinedButton(onClick = { onNavigateTab(4) }) { Text("切换账号", color = Color.White, fontSize = 12.sp) }
                    }
                }
            }
        }

        item {
            val inst = selected
            if (inst == null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("还没有游戏实例", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text("可以一键安装最经典的 1.20.1（Java 17，优化模组生态成熟），或到「实例」页自选版本与 Fabric。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                        Button(onClick = { vm.createInstance("我的生存", "1.20.1", "vanilla") }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("一键创建并安装 1.20.1 实例")
                        }
                        OutlinedButton(onClick = { onNavigateTab(1) }, modifier = Modifier.fillMaxWidth()) { Text("自选 MC 版本 / 安装整合包") }
                    }
                }
            } else {
                val reqJava = runCatching { JavaRuntimeRule.requiredJavaMajor(inst.mcVersion.ifBlank { inst.versionId }) }.getOrDefault(17)
                val jreReady = reqJava in installedJava
                val tpName = TouchPresets.byId(inst.touchPresetId).name
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("准备启动", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.weight(1f))
                            if (instances.size > 1) {
                                val idx = instances.indexOfFirst { it.id == inst.id }
                                TextButton(onClick = { vm.selectInstance(instances[(idx - 1 + instances.size) % instances.size].id) }) { Text("上一个", fontSize = 12.sp) }
                                TextButton(onClick = { vm.selectInstance(instances[(idx + 1) % instances.size].id) }) { Text("下一个", fontSize = 12.sp) }
                            }
                        }
                        Text(inst.name, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TagChip("MC ${inst.mcVersion.ifBlank { inst.versionId }}")
                            TagChip(if (inst.loader == "fabric") "Fabric ${inst.loaderVersion}" else "原版 Vanilla")
                            TagChip("${inst.ramMb} MB")
                        }
                        Text("触控方案：$tpName   ·   渲染器：MobileGlues / 可在运行时页切换", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        Row(
                            modifier = Modifier.fillMaxWidth().background(
                                if (jreReady) Color(0x222E7D32) else Color(0x22FF9800), RoundedCornerShape(8.dp),
                            ).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (jreReady) Icons.Default.CheckCircle else Icons.Default.Warning,
                                contentDescription = null,
                                tint = if (jreReady) Color(0xFF81C784) else Color(0xFFFFB74D),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (jreReady) "Java $reqJava 运行时已就绪" else "Java $reqJava 运行时将在启动时自动下载（带官方签名）",
                                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface,
                            )
                        }

                        Button(onClick = { vm.launchInstance(inst) }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("启动游戏", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(onClick = { vm.repairInstanceFiles(inst) }, modifier = Modifier.fillMaxWidth()) {
                            Text("检查并补齐游戏文件")
                        }
                    }
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickActionCard("新建实例", "版本 / Fabric", Icons.Default.Add, Modifier.weight(1f)) { onNavigateTab(1) }
                QuickActionCard("下载 Mod", "Modrinth 前置自动装", Icons.Default.Search, Modifier.weight(1f)) { onNavigateTab(2) }
                QuickActionCard("Java 运行时", "JRE 8 / 17 / 21", Icons.Default.Build, Modifier.weight(1f)) { onNavigateTab(3) }
            }
        }

        val c = crash
        if (c != null && (c.summaries.isNotEmpty() || c.exitCode != 0)) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF2A2118)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("上次游戏退出提示（返回码 ${if (c.exitCode == -999) "未知" else c.exitCode}）", color = Color(0xFFFFCC80), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        c.summaries.forEach { Text("• $it", color = Color(0xFFE8E0D5), fontSize = 12.sp) }
                        TextButton(onClick = { vm.clearCrashReport() }) { Text("知道了") }
                    }
                }
            }
        }

        val running = tasks.filter { !it.done }
        if (running.isNotEmpty()) {
            item { TasksPanel(running, vm::clearFinishedTasks) }
        }
    }
}

@Composable
private fun QuickActionCard(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
    }
}
