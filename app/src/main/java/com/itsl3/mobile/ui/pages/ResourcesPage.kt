package com.itsl3.mobile.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun ResourcesPage(vm: MainViewModel) {
    var subTab by remember { mutableIntStateOf(0) }
    val mrpackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importMrpack(it) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("资源中心", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
            Spacer(Modifier.width(14.dp))
            Row(Modifier.background(ItsL3.surfaceAlt, RoundedCornerShape(9.dp)).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("Modrinth", "MC 版本", "Fabric").forEachIndexed { idx, label ->
                    val sel = subTab == idx
                    Box(
                        Modifier.clip(RoundedCornerShape(7.dp)).background(if (sel) ItsL3.accent else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { subTab = idx }.padding(horizontal = 14.dp, vertical = 6.dp),
                    ) { Text(label, fontSize = 12.sp, color = if (sel) androidx.compose.ui.graphics.Color.White else ItsL3.secondaryText, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
            }
            Spacer(Modifier.weight(1f))
            ItsL3Button("导入 .mrpack 整合包", onClick = { mrpackLauncher.launch(arrayOf("*/*")) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp)) {
            when (subTab) {
                0 -> ModrinthTab(vm, mrpackLauncher)
                1 -> McVersionsTab(vm)
                else -> FabricTab(vm)
            }
        }
    }
}

@Composable
private fun ModrinthTab(vm: MainViewModel, mrpackLauncher: androidx.activity.result.ActivityResultLauncher<Array<String>>) {
    val results by vm.searchResults.collectAsState()
    val searching by vm.searching.collectAsState()
    val instances by vm.instances.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var query by remember { mutableStateOf("") }
    var projectType by remember { mutableStateOf("mod") }
    var targetInstanceId by remember { mutableStateOf(vm.selectedInstance.value?.id) }
    val target: InstanceConfig? = instances.firstOrNull { it.id == targetInstanceId } ?: instances.firstOrNull()

    LaunchedEffect(projectType) { vm.searchMods(query, projectType) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItsL3TextField(value = query, onValueChange = { query = it }, placeholder = "搜索模组 / 光影 / 资源包（如 sodium、iris）", modifier = Modifier.weight(1f), trailing = {
                Text("搜索", fontSize = 12.sp, color = ItsL3.accentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { vm.searchMods(query, projectType) }.padding(8.dp))
            })
            listOf("mod" to "模组", "shader" to "光影", "resourcepack" to "资源包").forEach { (id, label) ->
                ItsL3Chip(label, selected = projectType == id, onClick = { projectType = id })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            Text("安装到：", fontSize = 11.sp, color = ItsL3.mutedText)
            if (instances.isEmpty()) {
                Text("暂无实例（请先去实例页创建）", fontSize = 11.sp, color = ItsL3.warning)
            } else {
                instances.forEach { inst ->
                    ItsL3Chip(inst.name, selected = target?.id == inst.id, onClick = { targetInstanceId = inst.id })
                }
            }
            Spacer(Modifier.width(6.dp))
            target?.let { Text("MC ${it.mcVersion.ifBlank { it.versionId }} · ${it.loader}（自动装前置）", fontSize = 10.sp, color = ItsL3.mutedText) }
        }
        if (tasks.any { !it.done }) TasksPanel(tasks, vm::clearFinishedTasks)
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = ItsL3.accent)
        if (results.isEmpty() && !searching) {
            Text("暂无搜索结果，试试 sodium、fabric-api、iris 等关键词。", fontSize = 12.sp, color = ItsL3.mutedText)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(results, key = { it.projectId }) { p ->
                ItsL3Card(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Row(verticalAlignment = Alignment.Top) {
                        AsyncImage(
                            model = p.iconUrl, contentDescription = p.title,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(ItsL3.surfaceAlt),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.description, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("下载 ${formatDownloads(p.downloads)}", fontSize = 10.sp, color = ItsL3.mutedText, modifier = Modifier.weight(1f))
                                ItsL3Button(if (projectType == "mod") "安装" else "安装到实例", onClick = { target?.let { vm.installModToInstance(p, it) } }, enabled = target != null && projectType == "mod", height = 28.dp)
                            }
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

    LaunchedEffect(Unit) { if (manifest.isEmpty()) vm.loadManifest() }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItsL3Chip("仅正式版", selected = !showSnapshots) { showSnapshots = false }
            ItsL3Chip("含快照", selected = showSnapshots) { showSnapshots = true }
            Spacer(Modifier.weight(1f))
            ItsL3Button("刷新官方清单", onClick = { vm.loadManifest() }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
        }
        if (tasks.any { !it.done }) TasksPanel(tasks, vm::clearFinishedTasks)
        val list = manifest.filter { showSnapshots || it.type == "release" }.take(120)
        if (list.isEmpty()) Text("版本清单加载中，若长时间空白请点击「刷新官方清单」。", fontSize = 12.sp, color = ItsL3.mutedText)
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(list, key = { it.id }) { entry ->
                ItsL3Card(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.id, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (entry.type == "release") "正式版" else "快照", fontSize = 10.sp, color = ItsL3.mutedText)
                        }
                        ItsL3Button("安装", onClick = { vm.createInstance("MC ${entry.id}", entry.id) }, height = 28.dp)
                    }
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

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxSize()) {
        ItsL3Card(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Fabric Loader 快捷安装", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                Text("输入 MC 版本拉取兼容 Loader，一键创建独立 Fabric 实例。", fontSize = 11.sp, color = ItsL3.secondaryText)
                ItsL3TextField(value = mcVersion, onValueChange = { mcVersion = it.trim() }, label = "MC 版本（如 1.20.1）", modifier = Modifier.fillMaxWidth())
                ItsL3Button("获取 Loader 列表", onClick = { vm.loadFabricLoaders(mcVersion) }, kind = ItsL3ButtonKind.Secondary, modifier = Modifier.fillMaxWidth(), height = 34.dp)
                if (fabricLoaders.isNotEmpty()) {
                    ItsL3Button("创建 Fabric ${selectedLoader.ifBlank { "" }} 实例", onClick = { vm.createInstance("Fabric $mcVersion", mcVersion, "fabric", selectedLoader) }, enabled = selectedLoader.isNotBlank(), modifier = Modifier.fillMaxWidth(), height = 36.dp)
                }
                TasksPanel(tasks, vm::clearFinishedTasks)
            }
        }
        ItsL3Card(Modifier.weight(1f).fillMaxHeight(), padding = 12.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("选择 Loader 版本（共 ${fabricLoaders.size}）", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text)
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f)) {
                    items(fabricLoaders) { lv ->
                        ItsL3Chip("${lv.version}${if (lv.stable) " · 稳定" else " · 测试"}", selected = selectedLoader == lv.version, onClick = { selectedLoader = lv.version }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

private fun formatDownloads(n: Long): String = when {
    n >= 100_000_000 -> "%.1f 亿".format(n / 100_000_000.0)
    n >= 10_000_000 -> "%.1f 千万".format(n / 10_000_000.0)
    n >= 10_000 -> "%.1f 万".format(n / 10_000.0)
    else -> n.toString()
}
