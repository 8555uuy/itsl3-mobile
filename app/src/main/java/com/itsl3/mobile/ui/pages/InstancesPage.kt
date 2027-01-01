package com.itsl3.mobile.ui.pages

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.desktop.InstanceItem
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel
import kotlinx.coroutines.launch

@Composable
fun InstancesPage(vm: MainViewModel) {
    val instances by vm.instances.collectAsState()
    val tasks by vm.tasks.collectAsState()

    var showCreate by remember { mutableStateOf(false) }
    var detailFor by remember { mutableStateOf<InstanceItem?>(null) }
    var shareTextDialog by remember { mutableStateOf<String?>(null) }
    var deleteConfirm by remember { mutableStateOf<InstanceItem?>(null) }

    val mrpackLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.importMrpack(it) }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader("游戏实例", "${instances.size} 个实例 · 独立目录互不污染") {
            ItsL3Button("导入整合包", onClick = { mrpackLauncher.launch(arrayOf("*/*")) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
            ItsL3Button("新建实例", onClick = { showCreate = true }, icon = Icons.Default.Add, height = 32.dp)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val activeTasks = tasks.filter { !it.done }
            if (activeTasks.isNotEmpty()) item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) { TasksPanel(activeTasks, vm::clearFinishedTasks) }
            if (instances.isEmpty() && activeTasks.isEmpty()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
                    ItsL3Card(Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("还没有实例", fontWeight = FontWeight.SemiBold, color = ItsL3.text, fontSize = 14.sp)
                            Text("点击右上角「新建实例」自选 MC 版本与 Fabric，或「导入整合包」安装 Modrinth .mrpack。", fontSize = 12.sp, color = ItsL3.secondaryText)
                        }
                    }
                }
            }
            items(instances, key = { it.id }) { inst ->
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(36.dp).background(if (inst.loader == "fabric") Color(0xFF4A362E) else ItsL3.accentSoft, RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text(if (inst.loader == "fabric") "F" else "MC", color = if (inst.loader == "fabric") Color(0xFFE6C9B8) else ItsL3.accentText, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(inst.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("MC ${inst.gameVersion.ifBlank { inst.id }} · ${if (inst.loader == "fabric") "Fabric" else "原版"}", fontSize = 11.sp, color = ItsL3.mutedText, maxLines = 1)
                            }
                            ItsL3Button("详情", onClick = { detailFor = inst }, kind = ItsL3ButtonKind.Ghost, height = 28.dp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            TagChip("${inst.memoryMb} MB")
                            TagChip(TouchPresets.byId(inst.touchPresetId).name)
                            if (inst.isolated) TagChip("目录隔离")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ItsL3Button("启动", onClick = { vm.launchInstance(inst) }, icon = Icons.Default.PlayArrow, height = 32.dp, modifier = Modifier.weight(1f))
                            ItsL3Button("Mod / 设置", onClick = { detailFor = inst }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                            ItsL3Button("分享码", onClick = { shareTextDialog = vm.exportShareCode(inst) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        CreateInstanceDialog(vm = vm, onDismiss = { showCreate = false }, onCreated = { showCreate = false })
    }
    detailFor?.let { inst ->
        InstanceDetailDialog(vm = vm, instance = inst, onDismiss = { detailFor = null }, onRequestDelete = { detailFor = null; deleteConfirm = it })
    }

    shareTextDialog?.let { code ->
        Dialog(onDismissRequest = { shareTextDialog = null }) {
            ItsL3DialogSurface(title = "实例分享码", onClose = { shareTextDialog = null }, modifier = Modifier.fillMaxWidth(0.6f)) {
                Text("发给朋友，可在「我的 → 分享码导入」或电脑版「分享码」弹窗一键复刻配置。", fontSize = 12.sp, color = ItsL3.secondaryText)
                Spacer(Modifier.height(8.dp))
                ItsL3TextField(value = code, onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                ItsL3Button("复制分享码", onClick = { vm.copyText("itsl3-share", code); shareTextDialog = null })
            }
        }
    }

    deleteConfirm?.let { inst ->
        Dialog(onDismissRequest = { deleteConfirm = null }) {
            ItsL3DialogSurface(title = "删除实例「${inst.name}」？", onClose = { deleteConfirm = null }) {
                Text("将删除该实例隔离目录下的配置、Mod 与存档（共享 libraries/assets 保留）。此操作不可恢复。", fontSize = 12.sp, color = ItsL3.secondaryText)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.weight(1f))
                    ItsL3Button("取消", onClick = { deleteConfirm = null }, kind = ItsL3ButtonKind.Secondary)
                    ItsL3Button("确认删除", onClick = { vm.deleteInstance(inst.id); deleteConfirm = null }, kind = ItsL3ButtonKind.Danger)
                }
            }
        }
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
            loaderVersion = fabricLoaders.first()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        ItsL3DialogSurface(title = "新建游戏实例", onClose = onDismiss) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ItsL3TextField(value = name, onValueChange = { name = it }, label = "实例名称", modifier = Modifier.fillMaxWidth())
                    ItsL3TextField(
                        value = mcVersion, onValueChange = { mcVersion = it.trim() },
                        label = "MC 版本", modifier = Modifier.fillMaxWidth(),
                        trailing = { Text("选择", fontSize = 11.sp, color = ItsL3.accentText, modifier = Modifier.clickableNoRipple { showMcPicker = !showMcPicker }.padding(6.dp)) },
                    )
                    if (showMcPicker) {
                        Column(Modifier.heightIn(max = 140.dp).background(ItsL3.field, RoundedCornerShape(8.dp)).verticalScroll(rememberScrollState()).padding(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ItsL3Chip("正式版", releasesOnly) { releasesOnly = true }
                                ItsL3Chip("含快照", !releasesOnly) { releasesOnly = false }
                            }
                            manifest.filter { it.type == "release" || !releasesOnly }.take(40).forEach { e ->
                                Text("${e.id}（${if (e.type == "release") "正式版" else "快照"}）", fontSize = 11.sp, color = ItsL3.text, modifier = Modifier.fillMaxWidth().clickableNoRipple { mcVersion = e.id; showMcPicker = false }.padding(vertical = 5.dp, horizontal = 4.dp))
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ItsL3Chip("原版 Vanilla", loader == "vanilla") { loader = "vanilla" }
                        ItsL3Chip("Fabric Loader", loader == "fabric") { loader = "fabric" }
                    }
                    if (loader == "fabric") {
                        if (fabricLoaders.isEmpty()) {
                            ItsL3Button("拉取 $mcVersion 的 Fabric 列表", onClick = { vm.loadFabricLoaders(mcVersion) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                        } else {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                fabricLoaders.take(10).forEach { lv ->
                                    ItsL3Chip(lv, loaderVersion == lv) { loaderVersion = lv }
                                }
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("分配内存：$ram MB", fontSize = 12.sp, color = ItsL3.secondaryText)
                    Slider(value = ram.toFloat(), onValueChange = { ram = (it.roundToInt() / 256) * 256 }, valueRange = 1024f..8192f, colors = SliderDefaults.colors(thumbColor = ItsL3.accent, activeTrackColor = ItsL3.accent, inactiveTrackColor = ItsL3.hover))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("实例目录隔离（推荐）", fontSize = 12.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                        Switch(checked = isolation, onCheckedChange = { isolation = it }, colors = SwitchDefaults.colors(checkedTrackColor = ItsL3.accent, uncheckedTrackColor = ItsL3.hover))
                    }
                    Text("触控布局方案", fontSize = 11.sp, color = ItsL3.mutedText)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TouchPresets.all().forEach { tp ->
                            ItsL3Chip(tp.name, touchPreset == tp.id) { touchPreset = tp.id }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        ItsL3Button("取消", onClick = onDismiss, kind = ItsL3ButtonKind.Secondary, modifier = Modifier.weight(1f))
                        ItsL3Button("创建并下载", onClick = { onCreated(); vm.createInstance(name, mcVersion, loader, loaderVersion, ram, isolation, touchPreset) }, modifier = Modifier.weight(1.4f))
                    }
                }
            }
        }
    }
}

@Composable
private fun InstanceDetailDialog(
    vm: MainViewModel,
    instance: InstanceItem,
    onDismiss: () -> Unit,
    onRequestDelete: (InstanceItem) -> Unit,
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

    Dialog(onDismissRequest = onDismiss) {
        ItsL3DialogSurface(title = "实例详情：${instance.name}", onClose = onDismiss) {
            Column(Modifier.fillMaxSize()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ItsL3Chip("设置", tab == 0) { tab = 0 }
                    ItsL3Chip("Mod 管理", tab == 1) { tab = 1 }
                    ItsL3Chip("分享 / 备份", tab == 2) { tab = 2 }
                    Spacer(Modifier.weight(1f))
                    ItsL3Button("删除实例", onClick = { onDismiss(); onRequestDelete(draft) }, kind = ItsL3ButtonKind.Danger, height = 28.dp)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    when (tab) {
                        0 -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    ItsL3TextField(value = draft.name, onValueChange = { draft = draft.copy(name = it) }, label = "实例名称", modifier = Modifier.weight(1f))
                                    ItsL3TextField(value = draft.jvmArgs, onValueChange = { draft = draft.copy(jvmArgs = it) }, label = "JVM 参数（可空）", modifier = Modifier.weight(1f))
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("内存：${draft.memoryMb} MB", fontSize = 12.sp, color = ItsL3.secondaryText)
                                    Slider(value = draft.memoryMb.toFloat(), onValueChange = { draft = draft.copy(memoryMb = (it.roundToInt() / 256) * 256) }, valueRange = 1024f..8192f, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), colors = SliderDefaults.colors(thumbColor = ItsL3.accent, activeTrackColor = ItsL3.accent))
                                    Text("目录隔离", fontSize = 12.sp, color = ItsL3.text)
                                    Switch(checked = draft.isolated, onCheckedChange = { draft = draft.copy(isolated = it) }, colors = SwitchDefaults.colors(checkedTrackColor = ItsL3.accent))
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TouchPresets.all().forEach { tp ->
                                        ItsL3Chip(tp.name, draft.touchPresetId == tp.id) { draft = draft.copy(touchPresetId = tp.id) }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("GC 模式", fontSize = 12.sp, color = ItsL3.secondaryText)
                                    ItsL3Chip("自动", draft.gcMode == "auto") { draft = draft.copy(gcMode = "auto") }
                                    ItsL3Chip("G1", draft.gcMode == "g1") { draft = draft.copy(gcMode = "g1") }
                                    ItsL3Chip("ZGC", draft.gcMode == "zgc") { draft = draft.copy(gcMode = "zgc") }
                                    ItsL3Chip("无", draft.gcMode == "none") { draft = draft.copy(gcMode = "none") }
                                }
                                ItsL3TextField(value = draft.serverAddress, onValueChange = { draft = draft.copy(serverAddress = it) }, label = "启动后自动进入服务器地址（host:port，可空）", modifier = Modifier.fillMaxWidth())
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ItsL3Button("保存修改", onClick = { vm.updateInstance(draft); onDismiss() }, height = 32.dp)
                                    ItsL3Button("编辑触控布局…", onClick = { showTouchEditor = true }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                                    ItsL3Button("检查补齐文件", onClick = { vm.repairInstanceFiles(draft); onDismiss() }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                                }
                            }
                        }
                        1 -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    ItsL3Button("导入本地 Mod (.jar)", onClick = { modLauncher.launch(arrayOf("*/*")) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                                    ItsL3Button("检查 Mod 更新", onClick = { vm.checkModUpdates(draft) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                                }
                                if (mods.isEmpty()) Text("mods 目录暂无 Mod，可去「资源」页搜索 Modrinth / CurseForge 一键安装。", fontSize = 11.sp, color = ItsL3.mutedText)
                                mods.forEach { m ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(m.file, fontSize = 12.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                buildString {
                                                    append(if (m.enabled) "已启用" else "已禁用")
                                                    if (m.version.isNotBlank()) append(" · v${m.version}")
                                                    append(" · ${"%.1f".format(m.size / 1048576.0)} MB")
                                                    if (m.hasUpdate) append(" · 可更新到 ${m.updateVersion}")
                                                },
                                                fontSize = 10.sp, color = if (m.hasUpdate) ItsL3.accentText else ItsL3.mutedText,
                                            )
                                        }
                                        Text("删除", color = ItsL3.danger, fontSize = 11.sp, modifier = Modifier.clickableNoRipple { vm.deleteMod(draft.id, m.file) }.padding(5.dp))
                                        Switch(checked = m.enabled, onCheckedChange = { on -> vm.toggleMod(draft.id, m.file, on) }, colors = SwitchDefaults.colors(checkedTrackColor = ItsL3.accent))
                                    }
                                }
                            }
                        }
                        2 -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("导出当前实例配置", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text)
                                    ItsL3Button("生成分享码", onClick = { shareOut = vm.exportShareCode(draft) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                                    shareOut?.let { c ->
                                        ItsL3TextField(value = c, onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth())
                                        ItsL3Button("复制分享码", onClick = { vm.copyText("itsl3-share", c) }, height = 32.dp)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("导入朋友分享码", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text)
                                    ItsL3TextField(value = importCode, onValueChange = { importCode = it }, placeholder = "ITSL3-XXXX-...", modifier = Modifier.fillMaxWidth())
                                    ItsL3Button("导入并新建实例", onClick = { vm.importShareCode(importCode); onDismiss() }, enabled = importCode.startsWith("ITSL3-"), height = 32.dp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTouchEditor) {
        TouchLayoutPreviewDialog(
            initialPresetId = draft.touchPresetId,
            onDismiss = { showTouchEditor = false },
            onSaved = { savedId -> draft = draft.copy(touchPresetId = savedId); vm.updateInstance(draft.copy(touchPresetId = savedId)) },
        )
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)

private fun Float.roundToInt(): Int = kotlin.math.round(this).toInt()
