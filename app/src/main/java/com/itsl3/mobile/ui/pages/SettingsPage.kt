package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.BuildConfig
import com.itsl3.mobile.R
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel
import kotlin.math.roundToInt

// 桌面 SettingsPage.qml 手机适配版：更新与公告 / 下载与网络 / 启动与触控 / 关于
@Composable
fun SettingsPage(vm: MainViewModel) {
    val announcements by vm.announcements.collectAsState()
    val latestUpdate by vm.latestUpdate.collectAsState()
    var downloadSource by remember { mutableStateOf(vm.settings.downloadSource) }
    var ramDefault by remember { mutableIntStateOf(vm.settings.defaultRamMb) }
    var defaultTouch by remember { mutableStateOf(vm.settings.touchPresetId) }
    var showTouchEditor by remember { mutableStateOf(false) }
    var showAllAnnouncements by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        PageHeader("设置", "下载、启动与外观偏好 · 更新与公告")
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 左列：更新与公告 + 下载与网络
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("更新与公告", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("自动检查 GitHub Releases 新版本，并接收启动器公告", fontSize = 11.sp, color = ItsL3.mutedText)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("当前版本 v${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                            ItsL3Button("检查更新", onClick = { vm.checkUpdateNow() }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
                        }
                        latestUpdate?.let { m ->
                            val hasNew = runCatching { com.itsl3.mobile.corebridge.ItsL3Core.appVersionIsNewer(m.version, BuildConfig.VERSION_NAME) }.getOrDefault(false)
                            if (hasNew) {
                                Column(Modifier.fillMaxWidth().background(ItsL3.accentSoft, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("发现新版本 v${m.version}（${m.publishedAt}）", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.accentText)
                                    Text(m.notes, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 4)
                                    ItsL3Button("下载并安装更新", onClick = { vm.downloadAndInstallUpdate() }, height = 32.dp)
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("启动器公告", fontSize = 12.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                            ItsL3Button(
                                "查看全部${if (announcements.isEmpty()) "" else "（${announcements.size}）"}",
                                onClick = { showAllAnnouncements = true },
                                kind = ItsL3ButtonKind.Secondary, height = 28.dp,
                            )
                        }
                        announcements.take(2).forEach { a -> AnnouncementCard(a) }
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("下载与网络", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("下载源、镜像与重试策略（与电脑版 DownloadSource 同源）", fontSize = 11.sp, color = ItsL3.mutedText)
                        listOf(
                            "auto" to ("自动选择（智能测速）" to "自动测速并优先使用更快的下载源，失败时自动切换备用源"),
                            "official" to ("直连 Mojang" to "只使用 Mojang 官方源，不使用镜像"),
                            "mirror" to ("仅使用镜像" to "只使用 BMCLAPI 镜像源"),
                        ).forEach { (value, pair) ->
                            val (title, desc) = pair
                            val sel = downloadSource == value
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                    .background(if (sel) ItsL3.accentSoft else ItsL3.surfaceAlt)
                                    .border(1.dp, if (sel) ItsL3.accent else ItsL3.border, RoundedCornerShape(9.dp))
                                    .clickable {
                                        downloadSource = value
                                        vm.settings.downloadSource = value
                                    }
                                    .padding(horizontal = 11.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                Box(Modifier.size(15.dp).background(Color.Transparent, CircleShape).border(if (sel) 4.5.dp else 1.5.dp, if (sel) ItsL3.accent else ItsL3.mutedText, CircleShape))
                                Column(Modifier.weight(1f)) {
                                    Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text)
                                    Text(desc, fontSize = 10.sp, color = ItsL3.secondaryText, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            }

            // 右列：启动与触控 + 关于
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("新建实例默认值", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("默认内存：$ramDefault MB", fontSize = 12.sp, color = ItsL3.secondaryText)
                        Slider(
                            value = ramDefault.toFloat(),
                            onValueChange = { ramDefault = ((it.roundToInt() / 256) * 256).coerceIn(1024, 8192); vm.settings.defaultRamMb = ramDefault },
                            valueRange = 1024f..8192f,
                            colors = SliderDefaults.colors(thumbColor = ItsL3.accent, activeTrackColor = ItsL3.accent, inactiveTrackColor = ItsL3.hover),
                        )
                        Text("触控布局方案", fontSize = 12.sp, color = ItsL3.secondaryText)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TouchPresets.all().forEach { tp ->
                                ItsL3Chip(tp.name, selected = defaultTouch == tp.id) { defaultTouch = tp.id; vm.settings.touchPresetId = tp.id }
                            }
                        }
                        ItsL3Button("自定义并预览触控按键布局…", onClick = { showTouchEditor = true }, kind = ItsL3ButtonKind.Secondary, height = 32.dp, modifier = Modifier.fillMaxWidth())
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text("关于", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            androidx.compose.foundation.Image(painter = painterResource(R.drawable.ic_launcher_art), contentDescription = null, modifier = Modifier.size(34.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("itsl3", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ItsL3.text)
                                    TagChip("v${BuildConfig.VERSION_NAME}")
                                    TagChip("arm64-v8a")
                                    TagChip("GPL-3.0")
                                }
                                Text("itsl3 官方开源启动器 · 与电脑版同一品牌、数据与账号体系", fontSize = 11.sp, color = ItsL3.secondaryText)
                                Text("运行底座致谢：Zalith Launcher 2 / PojavLauncher / MobileGlues / GL4ES / OpenJDK / 陶瓦联机", fontSize = 10.sp, color = ItsL3.mutedText)
                            }
                        }
                        Text("数据目录：${vm.mcRoot.absolutePath}", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }
            }
        }
    }

    if (showAllAnnouncements) {
        AnnouncementsDialog(vm, announcements, onDismiss = { showAllAnnouncements = false })
    }
    if (showTouchEditor) {
        TouchLayoutPreviewDialog(initialPresetId = defaultTouch, onDismiss = { showTouchEditor = false }, onSaved = { defaultTouch = it; vm.settings.touchPresetId = it })
    }
}
