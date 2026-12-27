package com.itsl3.mobile.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.itsl3.mobile.core.instance.InstanceConfig
import com.itsl3.mobile.ui.PageHeader
import com.itsl3.mobile.ui.TagChip
import com.itsl3.mobile.ui.TasksPanel
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun ResourcesPage(vm: MainViewModel) {
    var subTab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PageHeader("资源中心", "Modrinth 模组 · 官方版本 · Fabric 一键安装")
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Modrinth", fontSize = 13.sp) })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("MC 版本", fontSize = 13.sp) })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Fabric", fontSize = 13.sp) })
        }
        Spacer(Modifier.height(10.dp))
        when (subTab) {
            0 -> ModrinthTab(vm)
            1 -> McVersionsTab(vm)
            else -> FabricTab(vm)
        }
    }
}

@Composable
private fun ModrinthTab(vm: MainViewModel) {
    val results by vm.searchResults.collectAsState()
    val searching by vm.searching.collectAsState()
    val instances by vm.instances.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var query by remember { mutableStateOf("") }
    var projectType by remember { mutableStateOf("mod") }
    var targetInstanceId by remember { mutableStateOf(vm.selectedInstance.value?.id) }
    val target: InstanceConfig? = instances.firstOrNull { it.id == targetInstanceId } ?: instances.firstOrNull()

    LaunchedEffect(projectType) {
        vm.searchMods(query, projectType)
    }

    val mrpackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importMrpack(it) }
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text("搜索模组 / 光影 / 资源包") },
                trailingIcon = {
                    IconButton(onClick = { vm.searchMods(query, projectType) }) {
                        Text("搜", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("mod" to "模组 Mod", "shader" to "光影", "resourcepack" to "资源包").forEach { (id, label) ->
                    FilterChip(selected = projectType == id, onClick = { projectType = id }, label = { Text(label) })
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("安装目标实例", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    if (instances.isEmpty()) {
                        Text("还没有实例，请先到「MC 版本」或「实例」页创建一个。", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    } else {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            instances.forEach { inst ->
                                FilterChip(
                                    selected = target?.id == inst.id,
                                    onClick = { targetInstanceId = inst.id },
                                    label = { Text(inst.name, fontSize = 11.sp) },
                                )
                            }
                        }
                        target?.let {
                            Text("将按 MC ${it.mcVersion.ifBlank { it.versionId }} · ${it.loader} 自动匹配并下载前置依赖", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedButton(onClick = { mrpackLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) {
                        Text("导入本地 .mrpack 整合包")
                    }
                }
            }
        }
        item { TasksPanel(tasks, vm::clearFinishedTasks) }
        if (searching) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
        if (results.isEmpty() && !searching) {
            item { Text("暂无搜索结果，换个关键词试试（例如 sodium、iris、fabric-api）。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(results, key = { it.projectId }) { p ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                    AsyncImage(
                        model = p.iconUrl,
                        contentDescription = p.title,
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(p.description, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            TagChip("下载 ${formatDownloads(p.downloads)}")
                            Spacer(Modifier.weight(1f))
                            Button(
                                onClick = { target?.let { vm.installModToInstance(p, it) } },
                                enabled = target != null && projectType == "mod",
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) { Text(if (projectType == "mod") "安装" else "仅模组直装", fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McVersionsTab(vm: MainViewModel) {
    val manifest by vm.manifestVersions.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var showSnapshots by remember { mutableStateOf(false) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showSnapshots, onClick = { showSnapshots = false }, label = { Text("正式版") })
                FilterChip(selected = showSnapshots, onClick = { showSnapshots = true }, label = { Text("含快照") })
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.loadManifest() }) { Text("刷新清单") }
            }
        }
        item { TasksPanel(tasks, vm::clearFinishedTasks) }
        val list = manifest.filter { showSnapshots || it.type == "release" }.take(120)
        if (list.isEmpty()) item { Text("版本清单加载中，若长时间空白请点击「刷新清单」。", fontSize = 12.sp) }
        items(list, key = { it.id }) { entry ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(entry.id, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(if (entry.type == "release") "正式版" else entry.type, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button(onClick = { vm.createInstance("MC ${entry.id}", entry.id) }) { Text("安装实例", fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun FabricTab(vm: MainViewModel) {
    val fabricLoaders by vm.fabricLoaders.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var mcVersion by remember { mutableStateOf("1.20.1") }
    var selectedLoader by remember { mutableStateOf("") }

    LaunchedEffect(fabricLoaders) {
        if (fabricLoaders.isNotEmpty()) selectedLoader = fabricLoaders.firstOrNull { it.stable }?.version ?: fabricLoaders.first().version
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Fabric Loader 快捷安装", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("输入 Minecraft 版本后拉取兼容的 Fabric Loader，一键创建已装好 Fabric 的独立实例。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = mcVersion, onValueChange = { mcVersion = it.trim() }, label = { Text("MC 版本，如 1.20.1 / 1.21.1") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { vm.loadFabricLoaders(mcVersion) }, modifier = Modifier.fillMaxWidth()) { Text("获取 Fabric Loader 列表") }
                    fabricLoaders.take(20).forEach { lv ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selectedLoader == lv.version, onClick = { selectedLoader = lv.version })
                            Column(Modifier.weight(1f)) {
                                Text(lv.version, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                Text(if (lv.stable) "稳定版" else "测试版", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (selectedLoader == lv.version) TagChip("已选")
                        }
                    }
                    if (fabricLoaders.isNotEmpty()) {
                        Button(
                            onClick = { vm.createInstance("Fabric $mcVersion", mcVersion, "fabric", selectedLoader) },
                            enabled = selectedLoader.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("创建 Fabric $selectedLoader 实例") }
                    }
                }
            }
        }
        item { TasksPanel(tasks, vm::clearFinishedTasks) }
    }
}

private fun formatDownloads(n: Long): String = when {
    n >= 10_000_000 -> "%.1f 千万".format(n / 10_000_000.0)
    n >= 100_000_000 -> "%.1f 亿".format(n / 100_000_000.0)
    n >= 10_000 -> "%.1f 万".format(n / 10_000.0)
    else -> n.toString()
}
