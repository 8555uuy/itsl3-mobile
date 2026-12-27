package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.launch.RendererOption
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun RuntimePage(vm: MainViewModel) {
    val installed by vm.installedJava.collectAsState()
    val components by vm.runtimeComponents.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var sourceMode by remember { mutableStateOf(vm.settings.sourceMode) }
    var renderer by remember { mutableStateOf(vm.settings.renderer) }
    var sensitivity by remember { mutableStateOf(vm.settings.touchSensitivity) }

    LaunchedEffect(Unit) { vm.refreshRuntimeCatalog(true) }

    Column(Modifier.fillMaxSize()) {
        PageHeader("运行时与渲染", "Java 8 / 17 / 21 按需下载 · Ed25519 签名清单与 SHA-256 双重校验") {
            ItsL3Button("刷新组件目录", onClick = { vm.refreshRuntimeCatalog(true) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
        }
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                Modifier.weight(1.05f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val javaInfo = listOf(
                    Triple(8, "MC 1.7.10 ~ 1.16.5 老版本与经典整合包", "1.8"),
                    Triple(17, "MC 1.17 ~ 1.20.4 主力运行时", "17"),
                    Triple(21, "MC 1.20.5 及以上新版本", "21"),
                )
                javaInfo.forEach { (major, desc, verLabel) ->
                    val isInstalled = major in installed
                    val comp = components.firstOrNull { it.javaVersion == major }
                    ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.width(3.dp).height(16.dp).background(if (isInstalled) ItsL3.success else ItsL3.accent, RoundedCornerShape(2.dp)),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Java $major", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ItsL3.text)
                                Text("  $verLabel", fontSize = 11.sp, color = ItsL3.mutedText)
                                Spacer(Modifier.weight(1f))
                                Text(if (isInstalled) "已安装" else "未安装", fontSize = 11.sp, color = if (isInstalled) ItsL3.success else ItsL3.mutedText)
                            }
                            Text(desc, fontSize = 11.sp, color = ItsL3.secondaryText)
                            if (comp != null) Text("组件版本 ${comp.version} · 官方签名源", fontSize = 10.sp, color = ItsL3.mutedText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ItsL3Button(if (isInstalled) "校验 / 重新安装" else "下载 Java $major", onClick = { vm.installJre(major) }, height = 32.dp)
                            }
                        }
                    }
                }
            }

            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("游戏下载源", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DownloadSourceMode.entries.forEach { m ->
                                ItsL3Chip(m.label, selected = sourceMode == m, onClick = { sourceMode = m; vm.settings.sourceMode = m })
                            }
                        }
                        Text("国内网络推荐 BMCLAPI 镜像，失败自动回退官方源。", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("OpenGL 渲染器", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text)
                        RendererOption.entries.forEach { opt ->
                            val sel = renderer == opt
                            Row(
                                Modifier.fillMaxWidth().background(if (sel) ItsL3.accentSoft else ItsL3.surfaceAlt, RoundedCornerShape(8.dp))
                                    .clickable { renderer = opt; vm.settings.renderer = opt }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).background(if (sel) ItsL3.accent else ItsL3.mutedText, CircleShape))
                                Spacer(Modifier.width(8.dp))
                                Text(opt.label, fontSize = 12.sp, color = if (sel) ItsL3.text else ItsL3.secondaryText, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                        Text("画面异常或卡顿时可换 GL4ES / NG-GL4ES 尝试。", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("视角触控灵敏度：${"%.2f".format(sensitivity)}x", fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = ItsL3.text)
                        Slider(
                            value = sensitivity,
                            onValueChange = { sensitivity = (it * 100).toInt() / 100f; vm.settings.touchSensitivity = sensitivity },
                            valueRange = 0.4f..3.5f,
                            colors = SliderDefaults.colors(thumbColor = ItsL3.accent, activeTrackColor = ItsL3.accent, inactiveTrackColor = ItsL3.hover),
                        )
                    }
                }

                TasksPanel(tasks, vm::clearFinishedTasks)
            }
        }
    }
}
