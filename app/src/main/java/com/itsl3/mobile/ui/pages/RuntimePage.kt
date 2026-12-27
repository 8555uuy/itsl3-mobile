package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.launch.RendererOption
import com.itsl3.mobile.ui.PageHeader
import com.itsl3.mobile.ui.TagChip
import com.itsl3.mobile.ui.TasksPanel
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

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item { PageHeader("运行时与渲染", "Java 8 / 17 / 21 按需下载 · 签名与哈希双重校验") }

        item {
            Text("Java 运行时（arm64 签名组件源）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        val javaInfo = listOf(
            Triple(8, "Minecraft 1.7.10 ~ 1.16.5 老版本与多数老整合包", "1.8"),
            Triple(17, "Minecraft 1.17 ~ 1.20.4 主力运行时", "17"),
            Triple(21, "Minecraft 1.20.5 及以上新版本", "21"),
        )
        items(javaInfo.size) { i ->
            val (major, desc, verLabel) = javaInfo[i]
            val isInstalled = major in installed
            val comp = components.firstOrNull { it.javaVersion == major }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Java $major（$verLabel）", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (isInstalled) TagChip("已安装可用") else TagChip("未安装")
                    }
                    if (comp != null) Text("组件包版本 ${comp.version} · Ed25519 清单验签 + 文件 SHA-256", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { vm.installJre(major) }) { Text(if (isInstalled) "重新校验 / 修复" else "下载安装 Java $major") }
                        if (isInstalled) TextButton(onClick = { vm.installJre(major) }) { Text("校验完整性", fontSize = 12.sp) }
                    }
                }
            }
        }
        item {
            OutlinedButton(onClick = { vm.refreshRuntimeCatalog(true) }, modifier = Modifier.fillMaxWidth()) { Text("刷新运行时组件目录") }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("游戏下载源", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadSourceMode.entries.forEach { m ->
                            FilterChip(
                                selected = sourceMode == m,
                                onClick = { sourceMode = m; vm.settings.sourceMode = m },
                                label = { Text(m.label, fontSize = 12.sp) },
                            )
                        }
                    }
                    Text("国内网络默认 BMCLAPI 镜像，下载失败会自动回退官方源。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("OpenGL 渲染器（OpenGL → GLES 转译）", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    RendererOption.entries.forEach { opt ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = renderer == opt, onClick = { renderer = opt; vm.settings.renderer = opt })
                            Text(opt.label, fontSize = 13.sp)
                        }
                    }
                    Text("卡顿或画面异常时可在三种渲染器间切换尝试；MobileGlues 对新版本与光影兼容性最好。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("视角触控灵敏度：${"%.2f".format(sensitivity)}x", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Slider(
                        value = sensitivity,
                        onValueChange = { sensitivity = (it * 100).toInt() / 100f; vm.settings.touchSensitivity = sensitivity },
                        valueRange = 0.4f..3.5f,
                    )
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        Text("进入游戏内「菜单 → 鼠标」可开关鼠标模式与视角控制。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item { TasksPanel(tasks, vm::clearFinishedTasks) }
    }
}
