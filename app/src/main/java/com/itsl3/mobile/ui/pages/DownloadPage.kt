package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import coil.compose.AsyncImage
import com.itsl3.mobile.R
import com.itsl3.mobile.core.mojang.VersionManifestEntry
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.desktop.ContentItem
import com.itsl3.mobile.desktop.InstanceItem
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel
import kotlinx.coroutines.launch

// 与桌面 DownloadsPage.qml 完全同构：版本下载 / Mod / 光影 / 整合包 四页签 + 版本详情页
@Composable
fun DownloadPage(vm: MainViewModel) {
    var topTab by remember { mutableIntStateOf(0) }
    var detailEntry by remember { mutableStateOf<VersionManifestEntry?>(null) }

    if (detailEntry != null) {
        VersionDetailView(vm, entry = detailEntry!!, onClose = { detailEntry = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "下载",
            subtitle = "下载游戏版本与加载器，搜索 Modrinth / CurseForge 上的内容",
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.weight(1f).background(ItsL3.field, RoundedCornerShape(10.dp)).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf("版本下载" to 0, "Mod" to 1, "光影" to 2, "整合包" to 3).forEach { (label, idx) ->
                    val sel = topTab == idx
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) ItsL3.surface else Color.Transparent)
                            .border(1.dp, if (sel) ItsL3.border else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { topTab = idx }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            label, fontSize = 12.sp,
                            color = if (sel) ItsL3.accentText else ItsL3.secondaryText,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            if (topTab == 3) {
                ImportMrpackButton(vm)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 10.dp, top = 6.dp)) {
            when (topTab) {
                0 -> VersionsTab(vm, onOpenDetail = { detailEntry = it })
                1 -> ContentSearchTab(vm, projectType = "mod")
                2 -> ContentSearchTab(vm, projectType = "shader")
                else -> ContentSearchTab(vm, projectType = "modpack")
            }
        }
    }
}

@Composable
private fun ImportMrpackButton(vm: MainViewModel) {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let { vm.importMrpack(it) } }
    ItsL3Button("导入本地整合包", onClick = { launcher.launch(arrayOf("*/*")) }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
}

// ---------------------------------------------------------------------------
// 版本下载页签（桌面 DownloadsPage「版本下载」页签同构）
// ---------------------------------------------------------------------------

private data class VersionFilter(val label: String, val value: String)

private val versionFilters = listOf(
    VersionFilter("全部", "全部"),
    VersionFilter("正式版", "release"),
    VersionFilter("快照", "snapshot"),
    VersionFilter("远古版", "old_alpha"),
)

private fun typeLabel(type: String): String = when (type) {
    "release" -> "正式版"
    "snapshot" -> "快照"
    "old_alpha" -> "远古版"
    else -> type.ifEmpty { "未知" }
}

private fun typeTone(type: String): Color = when (type) {
    "release" -> ItsL3.success
    "snapshot" -> ItsL3.warning
    "old_alpha" -> Color(0xFF8B5CF6)
    else -> ItsL3.mutedText
}

@Composable
private fun VersionsTab(vm: MainViewModel, onOpenDetail: (VersionManifestEntry) -> Unit) {
    val manifest by vm.manifestVersions.collectAsState()
    val tasks by vm.tasks.collectAsState()
    var filterText by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf("全部") }

    val filtered = remember(manifest, filterText, filterType) {
        val kw = filterText.trim().lowercase()
        manifest.filter { e ->
            (filterType == "全部" || e.type == filterType) && (kw.isEmpty() || e.id.lowercase().contains(kw))
        }.take(300)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItsL3TextField(
                value = filterText, onValueChange = { filterText = it },
                placeholder = "搜索版本号，例如 1.20.1 或 24w", modifier = Modifier.weight(1f),
            )
            Row(
                Modifier.background(ItsL3.field, RoundedCornerShape(10.dp)).padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                versionFilters.forEach { f ->
                    val sel = filterType == f.value
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (sel) ItsL3.surface else Color.Transparent)
                            .border(1.dp, if (sel) ItsL3.border else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { filterType = f.value }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) { Text(f.label, fontSize = 11.sp, color = if (sel) ItsL3.accentText else ItsL3.secondaryText, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal) }
                }
            }
            ItsL3Button("刷新版本", onClick = { vm.loadManifest() }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
        }

        LoaderQuickInstallCard(vm, onOpenDetail)

        if (tasks.any { !it.done }) TasksPanel(tasks, vm::clearFinishedTasks)

        if (manifest.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("正在获取版本清单…（可点右上角「刷新版本」重试）", fontSize = 12.sp, color = ItsL3.mutedText)
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                items(filtered, key = { it.id }) { e ->
                    VersionRow(vm, e, onOpenDetail)
                }
            }
        }
    }
}

/** 桌面「安装加载器」卡片：需先有对应原版；未安装时确认后会先自动下载原版 */
@Composable
private fun LoaderQuickInstallCard(vm: MainViewModel, onOpenDetail: (VersionManifestEntry) -> Unit) {
    val manifest by vm.manifestVersions.collectAsState()
    var gameVersion by remember { mutableStateOf("1.20.1") }
    var loader by remember { mutableStateOf("fabric") }
    val busy by vm.loaderProbeBusy.collectAsState()

    ItsL3Card(Modifier.fillMaxWidth(), padding = 10.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(36.dp).background(ItsL3.accentSoft, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_art), null, Modifier.size(22.dp))
            }
            Column(Modifier.width(150.dp)) {
                Text("安装加载器", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                Text("Fabric / Quilt / Forge / NeoForge", fontSize = 10.sp, color = ItsL3.mutedText, maxLines = 1)
            }
            ItsL3TextField(value = gameVersion, onValueChange = { gameVersion = it.trim() }, placeholder = "原版版本号，如 1.20.1", modifier = Modifier.weight(1f))
            listOf("fabric" to "Fabric", "quilt" to "Quilt", "forge" to "Forge", "neoforge" to "NeoForge").forEach { (id, label) ->
                ItsL3Chip(label, loader == id) { loader = id }
            }
            ItsL3Button(
                "安装",
                onClick = {
                    val entry = manifest.firstOrNull { it.id == gameVersion }
                        ?: VersionManifestEntry(gameVersion, "release", "", "", "")
                    onOpenDetail(entry)
                },
                enabled = !busy && gameVersion.isNotBlank(),
                height = 32.dp,
            )
        }
    }
}

@Composable
private fun VersionRow(vm: MainViewModel, e: VersionManifestEntry, onOpenDetail: (VersionManifestEntry) -> Unit) {
    var installed by remember(e.id) { mutableStateOf(vm.isVersionInstalled(e.id)) }
    val tasks by vm.tasks.collectAsState()
    val busy = tasks.any { !it.done && it.title.contains(e.id) }
    Row(
        Modifier.fillMaxWidth().height(52.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(ItsL3.surface)
            .border(1.dp, ItsL3.border, RoundedCornerShape(9.dp))
            .clickable { onOpenDetail(e) }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(Modifier.size(32.dp).background(ItsL3.accentSoft, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_launcher_art), null, Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.id, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.background(typeTone(e.type).copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                    Text(typeLabel(e.type), fontSize = 9.sp, color = typeTone(e.type))
                }
                Text(e.releaseTime.take(10), fontSize = 10.sp, color = ItsL3.mutedText)
                if (installed) {
                    Box(Modifier.background(ItsL3.success.copy(alpha = 0.16f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text("已安装", fontSize = 9.sp, color = ItsL3.success)
                    }
                }
            }
        }
        ItsL3Button(
            if (busy) "下载中" else "安装",
            onClick = {
                if (installed) onOpenDetail(e) else vm.installVersionFromCatalog(e, "", "", "auto", e.id, vm.settings.defaultRamMb, true, vm.settings.touchPresetId)
            },
            enabled = !busy,
            kind = if (installed) ItsL3ButtonKind.Secondary else ItsL3ButtonKind.Primary,
            height = 30.dp,
        )
    }
}

// ---------------------------------------------------------------------------
// 版本详情页（桌面 VersionDetailView.qml 同构）
// ---------------------------------------------------------------------------

private data class LoaderOption(val kind: String, val name: String, val color: Color)

private val loaderOptions = listOf(
    LoaderOption("", "不安装（原版）", ItsL3.mutedText),
    LoaderOption("forge", "Forge", Color(0xFFD97706)),
    LoaderOption("neoforge", "NeoForge", Color(0xFFEA580C)),
    LoaderOption("fabric", "Fabric", Color(0xFFA98467)),
    LoaderOption("quilt", "Quilt", Color(0xFF8B5CF6)),
    LoaderOption("optifine", "OptiFine", ItsL3.mutedText),
)

private data class SourceOption(val value: String, val title: String, val desc: String)

private val sourceOptions = listOf(
    SourceOption("auto", "自动选择（智能测速）", "自动测速并优先使用更快的下载源，失败时自动切换备用源"),
    SourceOption("official", "直连 Mojang", "只使用 Mojang 官方源，不使用镜像"),
    SourceOption("mirror", "仅使用镜像", "只使用 BMCLAPI 镜像源"),
)

@Composable
private fun VersionDetailView(vm: MainViewModel, entry: VersionManifestEntry, onClose: () -> Unit) {
    val probe by vm.loaderProbe.collectAsState()
    val probeBusy by vm.loaderProbeBusy.collectAsState()
    var selectedLoader by remember { mutableStateOf("") }
    var loaderVersionOverride by remember { mutableStateOf("") }
    var loaderVersions by remember { mutableStateOf<List<String>>(emptyList()) }
    var loadingVersions by remember { mutableStateOf(false) }
    var sourceMode by remember { mutableStateOf("auto") }
    var instanceName by remember { mutableStateOf(entry.id) }
    var ramMb by remember { mutableIntStateOf(vm.settings.defaultRamMb) }
    var isolated by remember { mutableStateOf(true) }
    var touchPreset by remember { mutableStateOf(vm.settings.touchPresetId) }
    var showVersionPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(entry.id) {
        selectedLoader = ""
        loaderVersionOverride = ""
        vm.probeLoaders(entry.id)
    }

    fun availability(kind: String): String = when {
        kind.isEmpty() -> "ok"
        kind == "optifine" -> "none"
        probe == null || probe?.game != entry.id -> ""
        else -> when (kind) {
            "fabric" -> probe!!.fabric
            "quilt" -> probe!!.quilt
            "forge" -> probe!!.forge
            "neoforge" -> probe!!.neoforge
            else -> "none"
        }
    }

    fun loaderStatusText(op: LoaderOption): String = when {
        op.kind.isEmpty() -> "纯净的 Minecraft，无任何模组加载器"
        op.kind == "optifine" -> "暂不支持此版本（可在光影页安装 Iris / OptiFine）"
        else -> when (val a = availability(op.kind)) {
            "", "ok" -> "正在检测可用版本…"
            "none" -> "暂不支持此版本"
            "error" -> "版本检测失败，仍可尝试安装"
            else -> "${op.name} $a 可用"
        }
    }

    Column(Modifier.fillMaxSize()) {
        // 顶部：返回 + 版本标题
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItsL3Button("返回", onClick = onClose, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
            Box(Modifier.size(44.dp).background(ItsL3.surfaceAlt, RoundedCornerShape(10.dp)).border(1.dp, ItsL3.border, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Image(painterResource(R.drawable.ic_launcher_art), null, Modifier.size(28.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.id, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                    Box(Modifier.background(typeTone(entry.type).copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                        Text(typeLabel(entry.type), fontSize = 10.sp, color = typeTone(entry.type))
                    }
                }
                Text("Minecraft 版本详情 · 选择下载源与模组加载器", fontSize = 11.sp, color = ItsL3.secondaryText)
            }
            if (selectedLoader.isNotEmpty() && selectedLoader != "optifine") {
                Column(horizontalAlignment = Alignment.End) {
                    Text("所选加载器", fontSize = 10.sp, color = ItsL3.mutedText)
                    val a = availability(selectedLoader)
                    Text(
                        loaderOptions.first { it.kind == selectedLoader }.name + if (a.isNotEmpty() && a != "none" && a != "error" && a != "ok") " $a" else "",
                        fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.accentText,
                    )
                }
            }
        }

        Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // 左列：下载源 + 实例选项
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("下载源", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                            Text("当前：" + sourceOptions.first { it.value == sourceMode }.title.substringBefore("（"), fontSize = 11.sp, color = ItsL3.mutedText)
                        }
                        sourceOptions.forEach { op ->
                            val sel = sourceMode == op.value
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                    .background(if (sel) ItsL3.accentSoft else ItsL3.surfaceAlt)
                                    .border(1.dp, if (sel) ItsL3.accent else ItsL3.border, RoundedCornerShape(9.dp))
                                    .clickable { sourceMode = op.value }
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Box(Modifier.size(16.dp).background(Color.Transparent, CircleShape).border(if (sel) 5.dp else 1.5.dp, if (sel) ItsL3.accent else ItsL3.mutedText, CircleShape))
                                Column(Modifier.weight(1f)) {
                                    Text(op.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text)
                                    Text(op.desc, fontSize = 10.sp, color = ItsL3.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("实例选项", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                        ItsL3TextField(value = instanceName, onValueChange = { instanceName = it }, label = "实例名称", modifier = Modifier.fillMaxWidth())
                        Text("分配内存：$ramMb MB", fontSize = 12.sp, color = ItsL3.secondaryText)
                        Slider(
                            value = ramMb.toFloat(),
                            onValueChange = { ramMb = ((it.roundToInt() / 256) * 256).coerceIn(1024, 8192) },
                            valueRange = 1024f..8192f, colors = SliderDefaults.colors(activeTrackColor = ItsL3.accent, thumbColor = ItsL3.accentText),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text("实例目录隔离（推荐）", fontSize = 12.sp, color = ItsL3.text)
                            Switch(checked = isolated, onCheckedChange = { isolated = it }, colors = SwitchDefaults.colors(checkedTrackColor = ItsL3.accent))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("触控布局方案", fontSize = 12.sp, color = ItsL3.secondaryText)
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TouchPresets.all().forEach { p ->
                                    ItsL3Chip(p.name, touchPreset == p.id) { touchPreset = p.id }
                                }
                            }
                        }
                    }
                }
            }

            // 右列：模组加载器
            Column(Modifier.weight(1.05f).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 11.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("模组加载器", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ItsL3.text, modifier = Modifier.weight(1f))
                            if (probeBusy) Text("正在检测各加载器可用版本…", fontSize = 11.sp, color = ItsL3.mutedText)
                        }
                        loaderOptions.forEach { op ->
                            val avail = availability(op.kind)
                            val selectable = op.kind.isEmpty() || (avail != "none" && avail != "ok" && avail != "")
                            val sel = selectedLoader == op.kind
                            Row(
                                Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (sel) ItsL3.accentSoft else ItsL3.surfaceAlt)
                                    .border(1.dp, if (sel) ItsL3.accent else ItsL3.border, RoundedCornerShape(9.dp))
                                    .clickable(enabled = selectable) {
                                        selectedLoader = op.kind
                                        loaderVersionOverride = ""
                                        loaderVersions = emptyList()
                                        showVersionPicker = false
                                    }
                                    .padding(horizontal = 11.dp, vertical = 8.dp)
                                    .alpha(if (selectable) 1f else 0.55f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Box(Modifier.size(34.dp).background(if (sel) ItsL3.surface else ItsL3.hover, RoundedCornerShape(8.dp)).border(1.dp, if (sel) ItsL3.accent else ItsL3.border, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                    Text(
                                        when (op.kind) { "forge" -> "F"; "neoforge" -> "N"; "fabric" -> "Fb"; "quilt" -> "Q"; "optifine" -> "O"; else -> "MC" },
                                        fontSize = 12.sp, fontWeight = FontWeight.Bold, color = op.color,
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(op.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text)
                                    Text(loaderStatusText(op), fontSize = 10.sp, color = if (selectable) ItsL3.secondaryText else ItsL3.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (sel) Text("✓", fontSize = 14.sp, color = ItsL3.accentText, fontWeight = FontWeight.Bold)
                            }
                        }

                        // 高级：指定加载器版本（默认自动推荐，与桌面一致）
                        if (selectedLoader in listOf("fabric", "quilt", "forge", "neoforge")) {
                            val a = availability(selectedLoader)
                            if (a.isNotEmpty() && a != "none" && a != "ok") {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ItsL3Chip(
                                        if (showVersionPicker) "收起版本列表" else "指定加载器版本（默认 $a）",
                                        showVersionPicker,
                                    ) { showVersionPicker = !showVersionPicker }
                                }
                                if (showVersionPicker) {
                                    if (loadingVersions) {
                                        Text("正在获取 ${loaderOptions.first { it.kind == selectedLoader }.name} 版本列表…", fontSize = 11.sp, color = ItsL3.mutedText)
                                    } else if (loaderVersions.isEmpty()) {
                                        Text("暂无可选版本", fontSize = 11.sp, color = ItsL3.mutedText)
                                    } else {
                                        Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            loaderVersions.take(24).forEach { v ->
                                                ItsL3Chip(v, loaderVersionOverride == v) { loaderVersionOverride = if (loaderVersionOverride == v) "" else v }
                                            }
                                        }
                                        Text("不选则自动使用推荐版本", fontSize = 10.sp, color = ItsL3.mutedText)
                                    }
                                }
                                LaunchedEffect(selectedLoader, showVersionPicker) {
                                    if (showVersionPicker && loaderVersions.isEmpty()) {
                                        loadingVersions = true
                                        loaderVersions = runCatching { vm.listLoaderVersions(selectedLoader, entry.id) }.getOrDefault(emptyList())
                                        loadingVersions = false
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部操作栏（桌面同款文案）
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(10.dp)).background(ItsL3.surface).border(1.dp, ItsL3.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val installed = vm.isVersionInstalled(entry.id)
            val summary = when {
                selectedLoader == "optifine" -> "OptiFine 暂不支持此版本"
                selectedLoader.isEmpty() -> "将安装原版 Minecraft ${entry.id}"
                else -> "将安装 ${entry.id} + ${loaderOptions.first { it.kind == selectedLoader }.name}" + if (installed) "" else "（会先自动下载原版）"
            }
            Text(summary, fontSize = 12.sp, color = ItsL3.secondaryText, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ItsL3Button("取消", onClick = onClose, kind = ItsL3ButtonKind.Secondary, height = 34.dp)
            ItsL3Button(
                "确认下载",
                onClick = {
                    scope.launch {
                        vm.installVersionFromCatalog(
                            entry, selectedLoader, loaderVersionOverride, sourceMode,
                            instanceName, ramMb, isolated, touchPreset,
                        ) { ok, _ -> if (ok) onClose() }
                    }
                },
                enabled = selectedLoader != "optifine" && (selectedLoader.isEmpty() || availability(selectedLoader) !in listOf("none", "ok", "")),
                height = 34.dp,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Mod / 光影 / 整合包 搜索页签（双源 + 中文索引，桌面 ContentPage 同构）
// ---------------------------------------------------------------------------

@Composable
private fun ContentSearchTab(vm: MainViewModel, projectType: String) {
    val results by vm.searchResults.collectAsState()
    val searching by vm.searching.collectAsState()
    val instances by vm.instances.collectAsState()
    val tasks by vm.tasks.collectAsState()
    val contentSource by vm.contentSource.collectAsState()
    var query by remember(projectType) { mutableStateOf("") }
    var targetInstanceId by remember { mutableStateOf(vm.selectedInstance.value?.id) }
    val target: InstanceItem? = instances.firstOrNull { it.id == targetInstanceId } ?: instances.firstOrNull()

    val placeholder = when (projectType) {
        "shader" -> "搜索光影（如 iris、complementary）"
        "modpack" -> "搜索整合包（如 Simply Optimized）"
        else -> "搜索模组（如 sodium、fabric-api）"
    }

    LaunchedEffect(projectType, contentSource) { vm.searchMods(query, projectType) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItsL3TextField(value = query, onValueChange = { query = it }, placeholder = placeholder, modifier = Modifier.weight(1f), trailing = {
                Text("搜索", fontSize = 12.sp, color = ItsL3.accentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { vm.searchMods(query, projectType) }.padding(8.dp))
            })
            ItsL3Chip("Modrinth", contentSource == "modrinth") { vm.setContentSource("modrinth") }
            ItsL3Chip("CurseForge", contentSource == "curseforge") { vm.setContentSource("curseforge") }
        }
        if (projectType != "modpack") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                Text("安装到：", fontSize = 11.sp, color = ItsL3.mutedText)
                if (instances.isEmpty()) {
                    Text("暂无实例（请先在「实例」或「下载」页创建）", fontSize = 11.sp, color = ItsL3.warning)
                } else {
                    instances.forEach { inst ->
                        ItsL3Chip(inst.name, selected = target?.id == inst.id) { targetInstanceId = inst.id }
                    }
                }
                Spacer(Modifier.width(6.dp))
                target?.let { Text("MC ${it.gameVersion.ifBlank { it.id }} · ${it.loader}", fontSize = 10.sp, color = ItsL3.mutedText) }
            }
        } else {
            Text("点击整合包卡片上的「安装」会自动下载 .mrpack 并按桌面同源流程导入（CurseForge / Modrinth 均支持）。", fontSize = 11.sp, color = ItsL3.mutedText)
        }
        if (tasks.any { !it.done }) TasksPanel(tasks, vm::clearFinishedTasks)
        if (searching) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = ItsL3.accent)
        if (results.isEmpty() && !searching) {
            Text("暂无搜索结果，试试 sodium、iris、fabric-api 等关键词。", fontSize = 12.sp, color = ItsL3.mutedText)
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(results, key = { it.id }) { p ->
                ItsL3Card(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Row(verticalAlignment = Alignment.Top) {
                        AsyncImage(
                            model = p.icon, contentDescription = p.title,
                            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)).background(ItsL3.surfaceAlt),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(p.title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.description, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("下载 ${formatDownloads(p.downloads)}", fontSize = 10.sp, color = ItsL3.mutedText, modifier = Modifier.weight(1f))
                                ItsL3Button(
                                    "安装",
                                    onClick = {
                                        if (projectType == "modpack") {
                                            vm.installContentPack(p)
                                        } else {
                                            target?.let { vm.installModToInstance(p, it, projectType) }
                                        }
                                    },
                                    enabled = projectType == "modpack" || (target != null && instances.isNotEmpty()),
                                    height = 28.dp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDownloads(n: Long): String = when {
    n >= 1_000_000 -> "%.1fM".format(n / 1_000_000.0)
    n >= 1_000 -> "%.1fk".format(n / 1_000.0)
    else -> n.toString()
}

