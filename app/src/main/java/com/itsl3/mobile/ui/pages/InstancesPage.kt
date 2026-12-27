package com.itsl3.mobile.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.core.instance.InstanceConfig
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.PageHeader
import com.itsl3.mobile.ui.TagChip
import com.itsl3.mobile.ui.TasksPanel
import com.itsl3.mobile.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@Composable
fun InstancesPage(vm: MainViewModel) {
    val instances by vm.instances.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val manifest by vm.manifestVersions.collectAsState()
    val scope = rememberCoroutineScope()

    var showCreate by remember { mutableStateOf(false) }
    var detailFor by remember { mutableStateOf<InstanceConfig?>(null) }
    var shareTextDialog by remember { mutableStateOf<String?>(null) }
    var deleteConfirm by remember { mutableStateOf<InstanceConfig?>(null) }

    val mrpackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importMrpack(it) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        PageHeader("游戏实例", "${instances.size} 个实例 · 独立目录互不污染") {
            OutlinedButton(onClick = { mrpackLauncher.launch(arrayOf("*/*")) }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                Text("整合包", fontSize = 12.sp)
            }
            Button(onClick = { showCreate = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) {
                Text("+ 新建", fontSize = 12.sp)
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
            val activeTasks = tasks.filter { !it.done }
            if (activeTasks.isNotEmpty()) item { TasksPanel(tasks, vm::clearFinishedTasks) }
            if (instances.isEmpty() && activeTasks.isEmpty()) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("还没有实例", fontWeight = FontWeight.SemiBold)
                            Text("可点击右上角「新建」自选 MC 版本与 Fabric，或点「整合包」导入 Modrinth .mrpack 整合包。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            OutlinedButton(onClick = { vm.loadManifest() }) { Text("刷新官方版本清单") }
                        }
                    }
                }
            }
            items(instances, key = { it.id }) { inst ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(50.dp).background(
                                    if (inst.loader == "fabric") Color(0xFF8D6E63) else Color(0xFF4CAF50), RoundedCornerShape(12.dp),
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text(if (inst.loader == "fabric") "F" else "草", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(inst.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("MC ${inst.mcVersion.ifBlank { inst.versionId }} · ${if (inst.loader == "fabric") "Fabric ${inst.loaderVersion}" else "原版"}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { detailFor = inst }) { Icon(Icons.Default.Settings, contentDescription = "设置") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TagChip("${inst.ramMb} MB")
                            if (inst.isolation) TagChip("目录隔离")
                            TagChip(TouchPresets.byId(inst.touchPresetId).name)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { vm.launchInstance(inst) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("启动")
                            }
                            OutlinedButton(onClick = { detailFor = inst }) { Text("详情与 Mod") }
                            OutlinedButton(onClick = { shareTextDialog = vm.exportShareCode(inst) }) { Text("分享码") }
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateInstanceDialog(
            vm = vm,
            onDismiss = { showCreate = false },
            onCreated = { showCreate = false },
        )
    }

    detailFor?.let { inst ->
        InstanceDetailDialog(
            vm = vm,
            instance = inst,
            onDismiss = { detailFor = null },
            onRequestDelete = { deleteConfirm = it },
        )
    }

    shareTextDialog?.let { code ->
        AlertDialog(
            onDismissRequest = { shareTextDialog = null },
            title = { Text("实例分享码") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("发给朋友，他可在「我的 → 分享码导入」一键复刻版本、加载器、内存与按键预设（不含存档文件本身）。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = code, onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = { Button(onClick = { vm.copyText("itsl3-share", code); shareTextDialog = null }) { Text("复制分享码") } },
            dismissButton = { TextButton(onClick = { shareTextDialog = null }) { Text("关闭") } },
        )
    }

    deleteConfirm?.let { inst ->
        AlertDialog(
            onDismissRequest = { deleteConfirm = null },
            title = { Text("删除实例「${inst.name}」？") },
            text = { Text("将删除该实例隔离目录下的配置、Mod 与存档（共享 libraries/assets 保留）。此操作不可恢复。") },
            confirmButton = { Button(onClick = { vm.deleteInstance(inst.id); deleteConfirm = null }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("确认删除") } },
            dismissButton = { TextButton(onClick = { deleteConfirm = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun CreateInstanceDialog(vm: MainViewModel, onDismiss: () -> Unit, onCreated: () -> Unit) {
    val manifest by vm.manifestVersions.collectAsState()
    val fabricLoaders by vm.fabricLoaders.collectAsState()
    var name by remember { mutableStateOf("我的生存") }
    var mcVersion by remember { mutableStateOf("1.20.1") }
    var loader by remember { mutableStateOf("vanilla") }
    var loaderVersion by remember { mutableStateOf("") }
    var ram by remember { mutableIntStateOf(vm.settings.defaultRamMb) }
    var isolation by remember { mutableStateOf(true) }
    var touchPreset by remember { mutableStateOf(vm.settings.touchPresetId) }
    var showMcPicker by remember { mutableStateOf(false) }
    var releasesOnly by remember { mutableStateOf(true) }

    LaunchedEffect(manifest, mcVersion, loader) {
        if (manifest.isEmpty()) vm.loadManifest()
        if (loader == "fabric" && mcVersion.isNotBlank()) vm.loadFabricLoaders(mcVersion)
    }
    LaunchedEffect(fabricLoaders) {
        if (loader == "fabric" && loaderVersion.isBlank() && fabricLoaders.isNotEmpty()) {
            loaderVersion = fabricLoaders.firstOrNull { it.stable }?.version ?: fabricLoaders.first().version
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建游戏实例") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("实例名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = mcVersion, onValueChange = { mcVersion = it.trim() },
                    label = { Text("MC 版本（可直接填或点右侧选择）") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    trailingIcon = { IconButton(onClick = { showMcPicker = !showMcPicker }) { Icon(Icons.Default.ArrowDropDown, contentDescription = null) } },
                )
                if (showMcPicker) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
                        Column(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(selected = releasesOnly, onClick = { releasesOnly = true }, label = { Text("正式版", fontSize = 11.sp) })
                                FilterChip(selected = !releasesOnly, onClick = { releasesOnly = false }, label = { Text("含快照", fontSize = 11.sp) })
                                TextButton(onClick = { vm.loadManifest() }) { Text("刷新列表", fontSize = 11.sp) }
                            }
                            val list = manifest.filter { it.type == "release" || !releasesOnly }.take(60)
                            for (e in list) {
                                TextButton(onClick = { mcVersion = e.id; showMcPicker = false }, modifier = Modifier.fillMaxWidth()) {
                                    Text("${e.id}（${if (e.type == "release") "正式版" else "快照"}）", fontSize = 12.sp, modifier = Modifier.fillMaxWidth())
                                }
                            }
                            if (list.isEmpty()) Text("尚未加载版本清单，点击「刷新列表」拉取", fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = loader == "vanilla", onClick = { loader = "vanilla" }, label = { Text("原版 Vanilla") })
                    FilterChip(selected = loader == "fabric", onClick = { loader = "fabric" }, label = { Text("Fabric Loader") })
                }

                if (loader == "fabric") {
                    Text("Fabric Loader 版本", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (fabricLoaders.isEmpty()) {
                        OutlinedButton(onClick = { vm.loadFabricLoaders(mcVersion) }) { Text("拉取 $mcVersion 的 Fabric 版本列表") }
                    } else {
                        Column(Modifier.horizontalScroll(rememberScrollState())) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                fabricLoaders.take(8).forEach { lv ->
                                    FilterChip(selected = loaderVersion == lv.version, onClick = { loaderVersion = lv.version }, label = { Text(lv.version, fontSize = 11.sp) })
                                }
                            }
                        }
                    }
                }

                Column {
                    Text("分配内存：$ram MB（建议 3072~4096 MB）", fontSize = 13.sp)
                    Slider(value = ram.toFloat(), onValueChange = { ram = (it.roundToInt() / 256) * 256 }, valueRange = 1024f..8192f)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("实例目录隔离（推荐开启）", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(checked = isolation, onCheckedChange = { isolation = it })
                }
                Text("触控布局方案", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TouchPresets.all().forEach { tp ->
                        FilterChip(selected = touchPreset == tp.id, onClick = { touchPreset = tp.id }, label = { Text(tp.name, fontSize = 11.sp) })
                    }
                }
                Text("提示：创建后会立即在后台下载该版本所需 jar、库文件与资源（进度见任务中心），下载完即可离线启动。", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
            }
        },
        confirmButton = {
            Button(onClick = {
                onCreated()
                vm.createInstance(name, mcVersion, loader, loaderVersion, ram, isolation, touchPreset)
            }) { Text("创建并下载") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun InstanceDetailDialog(
    vm: MainViewModel,
    instance: InstanceConfig,
    onDismiss: () -> Unit,
    onRequestDelete: (InstanceConfig) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    var draft by remember(instance.id) { mutableStateOf(instance) }
    val mods by vm.instanceMods.collectAsState()
    var shareOut by remember { mutableStateOf<String?>(null) }
    var importCode by remember { mutableStateOf("") }
    var showTouchEditor by remember { mutableStateOf(false) }

    LaunchedEffect(instance.id) { vm.refreshMods(instance) }

    val modLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importLocalMod(it, draft) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("实例详情：${instance.name}") },
        text = {
            Column(Modifier.fillMaxWidth()) {
                TabRow(selectedTabIndex = tab) {
                    Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("设置", fontSize = 12.sp) })
                    Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Mod 管理", fontSize = 12.sp) })
                    Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("分享/备份", fontSize = 12.sp) })
                }
                Spacer(Modifier.height(12.dp))
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        0 -> {
                            OutlinedTextField(value = draft.name, onValueChange = { draft = draft.copy(name = it) }, label = { Text("实例名称") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Text("内存：${draft.ramMb} MB", fontSize = 13.sp)
                            Slider(value = draft.ramMb.toFloat(), onValueChange = { draft = draft.copy(ramMb = (it.roundToInt() / 256) * 256) }, valueRange = 1024f..8192f)
                            OutlinedTextField(value = draft.jvmArgs, onValueChange = { draft = draft.copy(jvmArgs = it) }, label = { Text("自定义 JVM 参数（可空）") }, modifier = Modifier.fillMaxWidth())
                            Text("触控布局方案", fontSize = 12.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TouchPresets.all().forEach { tp ->
                                    FilterChip(selected = draft.touchPresetId == tp.id, onClick = { draft = draft.copy(touchPresetId = tp.id) }, label = { Text(tp.name, fontSize = 11.sp) })
                                }
                            }
                            OutlinedButton(onClick = { showTouchEditor = true }, modifier = Modifier.fillMaxWidth()) { Text("编辑触控按键布局…") }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("目录隔离", modifier = Modifier.weight(1f), fontSize = 13.sp)
                                Switch(checked = draft.isolation, onCheckedChange = { draft = draft.copy(isolation = it) })
                            }
                            Button(onClick = { vm.updateInstance(draft); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text("保存修改") }
                            OutlinedButton(onClick = { vm.repairInstanceFiles(draft); onDismiss() }, modifier = Modifier.fillMaxWidth()) { Text("检查并补齐游戏文件") }
                        }
                        1 -> {
                            Button(onClick = { modLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("从手机导入本地 Mod (.jar)") }
                            if (mods.isEmpty()) Text("mods 目录暂无 Mod，可去「资源」页搜索 Modrinth 一键安装。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            for (m in mods) {
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(m.fileName, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(if (m.enabled) "已启用 · ${"%.1f".format(m.sizeBytes / 1048576.0)} MB" else "已禁用", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(checked = m.enabled, onCheckedChange = { on -> vm.toggleMod(draft.id, m.fileName, on) })
                                }
                                HorizontalDivider()
                            }
                        }
                        2 -> {
                            OutlinedButton(onClick = { shareOut = vm.exportShareCode(draft) }, modifier = Modifier.fillMaxWidth()) { Text("生成本实例分享码") }
                            shareOut?.let { c ->
                                OutlinedTextField(value = c, onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth())
                                Button(onClick = { vm.copyText("itsl3-share", c) }, modifier = Modifier.fillMaxWidth()) { Text("复制分享码") }
                            }
                            HorizontalDivider()
                            Text("导入朋友发来的分享码", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            OutlinedTextField(value = importCode, onValueChange = { importCode = it }, label = { Text("ITSL3-XXXX-...") }, modifier = Modifier.fillMaxWidth())
                            Button(onClick = { vm.importShareCode(importCode); onDismiss() }, enabled = importCode.startsWith("ITSL3-"), modifier = Modifier.fillMaxWidth()) { Text("导入分享码并新建实例") }
                            Text("分享码包含版本、Fabric、内存、JVM 参数、触控预设与 Mod 清单，采用 Base32 + CRC32 校验防损坏。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            TextButton(onClick = { onDismiss(); onRequestDelete(draft) }) { Text("删除实例", color = MaterialTheme.colorScheme.error) }
        },
    )

    if (showTouchEditor) {
        TouchLayoutPreviewDialog(
            initialPresetId = draft.touchPresetId,
            onDismiss = { showTouchEditor = false },
            onSaved = { savedId -> draft = draft.copy(touchPresetId = savedId); vm.updateInstance(draft.copy(touchPresetId = savedId)) },
        )
    }
}

private fun Float.roundToInt(): Int = kotlin.math.round(this).toInt()
