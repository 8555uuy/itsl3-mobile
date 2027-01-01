package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.R
import com.itsl3.mobile.core.java.JavaRuntimeRule
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun HomePage(vm: MainViewModel, onNavigateTab: (Int) -> Unit) {
    var showAllAnnouncements by remember { mutableStateOf(false) }
    val announcements by vm.announcements.collectAsState()
    val account by vm.currentAccount.collectAsState()
    val instances by vm.instances.collectAsState()
    val selected by vm.selectedInstance.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val installedJava by vm.installedJava.collectAsState()
    val crash by vm.crashSummary.collectAsState()
    val renderer = vm.settings.renderer

    Row(
        modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1.3f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val inst = selected
            Box(
                modifier = Modifier.fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color(0xFF192338), ItsL3.surface)),
                        RoundedCornerShape(12.dp),
                    )
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.ic_launcher_art),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text("itsl3", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                        Spacer(Modifier.width(10.dp))
                        Text("当前实例", fontSize = 11.sp, color = ItsL3.accentText, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.weight(1f))
                        if (instances.size > 1) {
                            ItsL3Button("切换实例 (${instances.indexOfFirst { it.id == inst?.id } + 1}/${instances.size})", onClick = {
                                val idx = instances.indexOfFirst { it.id == inst?.id }.coerceAtLeast(0)
                                vm.selectInstance(instances[(idx + 1) % instances.size].id)
                            }, kind = ItsL3ButtonKind.Secondary, height = 28.dp)
                        } else {
                            ItsL3Button("全部实例", onClick = { onNavigateTab(1) }, kind = ItsL3ButtonKind.Ghost, height = 28.dp)
                        }
                    }

                    if (inst == null) {
                        Text("还没有游戏实例", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                        Text("一键安装经典 1.20.1（Java 17、Mod 生态最成熟），或自选 MC 版本 / Fabric / 导入整合包。", fontSize = 12.sp, color = ItsL3.secondaryText)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ItsL3Button("一键创建并安装 1.20.1", onClick = { vm.createInstance("我的生存", "1.20.1", "vanilla") }, icon = Icons.Default.Download, height = 44.dp, modifier = Modifier.weight(1.3f))
                            ItsL3Button("去「下载」选版本", onClick = { onNavigateTab(2) }, kind = ItsL3ButtonKind.Secondary, height = 44.dp, modifier = Modifier.weight(1f))
                        }
                    } else {
                        Text(inst.name, fontSize = 25.sp, fontWeight = FontWeight.Bold, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TagChip("MC ${inst.gameVersion.ifBlank { inst.id }}", ItsL3.accentSoft)
                            TagChip(if (inst.loader == "fabric") "Fabric ${inst.loaderVersion}" else "原版 Vanilla")
                            TagChip("${inst.memoryMb} MB")
                            TagChip(TouchPresets.byId(inst.touchPresetId).name)
                        }
                        val reqJava = runCatching { JavaRuntimeRule.requiredJavaMajor(inst.gameVersion.ifBlank { inst.id }) }.getOrDefault(17)
                        val jreReady = reqJava in installedJava
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).background(if (jreReady) ItsL3.success else ItsL3.warning, CircleShape))
                            Spacer(Modifier.width(7.dp))
                            Text(
                                if (jreReady) "Java $reqJava 运行时已就绪 · 渲染器 $renderer" else "Java $reqJava 将在启动时自动下载（签名校验） · 渲染器 $renderer",
                                fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ItsL3Button("启动游戏", onClick = { vm.launchInstance(inst) }, icon = Icons.Default.PlayArrow, height = 48.dp, modifier = Modifier.weight(1.4f))
                            ItsL3Button("补齐文件", onClick = { vm.repairInstanceFiles(inst) }, kind = ItsL3ButtonKind.Secondary, height = 48.dp, modifier = Modifier.weight(0.7f))
                        }
                    }
                }
            }

            val activeTasks = tasks.filter { !it.done }
            if (activeTasks.isNotEmpty()) TasksPanel(activeTasks, vm::clearFinishedTasks)
        }

        Column(
            modifier = Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(36.dp).background(ItsL3.accentSoft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text((account?.name?.take(1) ?: "S").uppercase(), color = ItsL3.accentText, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(account?.name ?: "尚未登录", color = ItsL3.text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text(
                            if (account == null) "首次启动自动创建离线 Steve" else if (account!!.type.lowercase() == "microsoft") "微软正版账号" else "离线账号 · 免登录",
                            fontSize = 11.sp, color = ItsL3.mutedText,
                        )
                    }
                    ItsL3Button("账号", onClick = { onNavigateTab(4) }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
                }
            }

            if (announcements.isNotEmpty()) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp, onClick = { showAllAnnouncements = true }) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("公告", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                            Text("查看全部（${announcements.size}）", fontSize = 10.sp, color = ItsL3.accentText)
                        }
                        com.itsl3.mobile.ui.AnnouncementCard(announcements.first(), maxLines = 3)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickTile("新建实例", "原版 / Fabric", Icons.Default.AddBox, Modifier.weight(1f)) { onNavigateTab(1) }
                QuickTile("下载版本", "版本 / 加载器", Icons.Default.Download, Modifier.weight(1f)) { onNavigateTab(2) }
                QuickTile("联机大厅", "陶瓦组网开黑", Icons.Default.Group, Modifier.weight(1f)) { onNavigateTab(3) }
                QuickTile("诊断日志", "离线分析崩溃", Icons.Default.MonitorHeart, Modifier.weight(1f)) { onNavigateTab(5) }
            }

            val c = crash
            if (c != null && (c.summaries.isNotEmpty() || c.exitCode != 0)) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("上次退出诊断（返回码 ${if (c.exitCode == -999) "未知" else c.exitCode}）", color = ItsL3.warning, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        c.summaries.take(3).forEach { Text("• $it", color = ItsL3.secondaryText, fontSize = 11.sp) }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            ItsL3Button("知道了", onClick = { vm.clearCrashReport() }, kind = ItsL3ButtonKind.Ghost, height = 26.dp)
                        }
                    }
                }
            }
        }
    }

    if (showAllAnnouncements) {
        com.itsl3.mobile.ui.AnnouncementsDialog(vm, announcements, onDismiss = { showAllAnnouncements = false })
    }
}

@Composable
private fun QuickTile(title: String, sub: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    ItsL3Card(modifier = modifier, onClick = onClick, padding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, tint = ItsL3.accentText, modifier = Modifier.size(18.dp))
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ItsL3.text, maxLines = 1)
            Text(sub, fontSize = 10.sp, color = ItsL3.mutedText, maxLines = 1)
        }
    }
}
