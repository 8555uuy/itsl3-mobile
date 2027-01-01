package com.itsl3.mobile.ui.pages

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.R
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun ProfilePage(vm: MainViewModel) {
    val accounts by vm.accounts.collectAsState()
    val current by vm.currentAccount.collectAsState()
    val deviceCode by vm.deviceCode.collectAsState()
    val deviceCodeUrl by vm.deviceCodeUrl.collectAsState()
    val msLoggingIn by vm.msLoggingIn.collectAsState()
    val announcements by vm.announcements.collectAsState()
    val latestUpdate by vm.latestUpdate.collectAsState()
    val context = LocalContext.current

    var newName by remember { mutableStateOf("") }
    var showMsDialog by remember { mutableStateOf(false) }
    var shareInput by remember { mutableStateOf("") }
    var ramDefault by remember { mutableIntStateOf(vm.settings.defaultRamMb) }
    var defaultTouch by remember { mutableStateOf(vm.settings.touchPresetId) }
    var showTouchEditor by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        PageHeader("我的与设置", "账号管理 · 默认启动参数 · 更新与公告")
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 左列：账号 + 分享码
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("游戏账号", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ItsL3TextField(value = newName, onValueChange = { newName = it }, placeholder = "离线用户名（英文/数字/_）", modifier = Modifier.weight(1f))
                            ItsL3Button("添加", onClick = { vm.addOfflineAccount(newName); newName = "" }, height = 36.dp)
                        }
                        ItsL3Button("微软账号登录（设备码 OAuth，免配置）", onClick = { showMsDialog = true }, kind = ItsL3ButtonKind.Secondary, height = 34.dp, modifier = Modifier.fillMaxWidth())
                        accounts.forEach { acc ->
                            Row(
                                Modifier.fillMaxWidth().background(if (current?.id == acc.id) ItsL3.accentSoft else ItsL3.surfaceAlt, RoundedCornerShape(8.dp))
                                    .clickable { vm.selectAccount(acc.id) }.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).background(if (current?.id == acc.id) ItsL3.accent else ItsL3.mutedText, CircleShape))
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(acc.name, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = ItsL3.text)
                                    Text(
                                        when (acc.type.lowercase()) {
                                            "offline" -> "离线模式"
                                            "microsoft" -> "Microsoft 正版"
                                            else -> "外置登录 · ${acc.server}"
                                        },
                                        fontSize = 10.sp, color = ItsL3.mutedText,
                                    )
                                }
                                if (accounts.size > 1 || current?.id != acc.id) {
                                    Text("移除", color = ItsL3.danger, fontSize = 11.sp, modifier = Modifier.clickable { vm.removeAccount(acc.id) }.padding(4.dp))
                                }
                            }
                        }
                        if (accounts.isEmpty()) Text("尚未添加账号，首次启动游戏会自动创建离线 Steve。", fontSize = 11.sp, color = ItsL3.mutedText)
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("分享码导入（与电脑版互通）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ItsL3TextField(value = shareInput, onValueChange = { shareInput = it }, placeholder = "ITSL3-XXXX-...", modifier = Modifier.weight(1f))
                            ItsL3Button("导入实例", onClick = { vm.importShareCode(shareInput.trim()); shareInput = "" }, enabled = shareInput.startsWith("ITSL3-"), height = 36.dp)
                        }
                    }
                }
            }

            // 右列：更新与公告 + 默认偏好 + 关于
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("应用更新", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        latestUpdate?.let { m ->
                            if (m.version > updateServiceVersion(vm)) {
                                Text("发现新版本 v${m.version}（${m.publishedAt}）", fontSize = 12.sp, color = ItsL3.accentText)
                                Text(m.notes, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 4)
                                ItsL3Button("下载并安装更新", onClick = { vm.downloadAndInstallUpdate() }, height = 32.dp)
                            } else {
                                Text("已是最新版本 v${m.version}", fontSize = 12.sp, color = ItsL3.secondaryText)
                            }
                        } ?: Text("未获取到更新信息", fontSize = 11.sp, color = ItsL3.mutedText)
                        ItsL3Button("检查更新", onClick = { vm.checkUpdateNow() }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("公告（与电脑版同步）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        if (announcements.isEmpty()) {
                            Text("暂无公告", fontSize = 11.sp, color = ItsL3.mutedText)
                        } else {
                            announcements.take(4).forEach { a ->
                                Column(Modifier.fillMaxWidth().background(ItsL3.surfaceAlt, RoundedCornerShape(8.dp)).padding(9.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(a.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = ItsL3.text, modifier = Modifier.weight(1f), maxLines = 1)
                                        TagChip(a.date)
                                    }
                                    Text(a.content, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 4)
                                    if (a.link.isNotEmpty()) Text(
                                        a.linkText, fontSize = 11.sp, color = ItsL3.accentText,
                                        modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.link))) } },
                                    )
                                }
                            }
                        }
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("新建实例默认值", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("默认内存：$ramDefault MB", fontSize = 12.sp, color = ItsL3.secondaryText)
                        Slider(
                            value = ramDefault.toFloat(),
                            onValueChange = { ramDefault = ((it.toInt() / 256) * 256).coerceIn(1024, 8192); vm.settings.defaultRamMb = ramDefault },
                            valueRange = 1024f..8192f,
                            colors = SliderDefaults.colors(thumbColor = ItsL3.accent, activeTrackColor = ItsL3.accent, inactiveTrackColor = ItsL3.hover),
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TouchPresets.all().forEach { tp ->
                                ItsL3Chip(tp.name, selected = defaultTouch == tp.id, onClick = { defaultTouch = tp.id; vm.settings.touchPresetId = tp.id })
                            }
                        }
                        ItsL3Button("自定义并预览触控按键布局…", onClick = { showTouchEditor = true }, kind = ItsL3ButtonKind.Secondary, height = 32.dp, modifier = Modifier.fillMaxWidth())
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painter = painterResource(R.drawable.ic_launcher_art), contentDescription = null, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("itsl3", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ItsL3.text)
                                TagChip("v0.2.0")
                                TagChip("arm64-v8a")
                                TagChip("GPL-3.0")
                            }
                            Text("itsl3 官方开源启动器 · 与电脑版同一品牌、数据与账号体系", fontSize = 11.sp, color = ItsL3.secondaryText)
                            Text("运行底座致谢：Zalith Launcher 2 / PojavLauncher / MobileGlues / GL4ES / OpenJDK / 陶瓦联机", fontSize = 10.sp, color = ItsL3.mutedText)
                        }
                    }
                }
            }
        }
    }

    if (showMsDialog) {
        Dialog(onDismissRequest = { showMsDialog = false; if (!msLoggingIn) vm.cancelMicrosoftUi() }) {
            ItsL3DialogSurface(title = "微软设备码登录", onClose = { showMsDialog = false }) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("已内置电脑版同款 OAuth Client ID，直接登录即可，无需任何配置。", fontSize = 12.sp, color = ItsL3.secondaryText)
                    deviceCode?.let { code ->
                        Column(Modifier.fillMaxWidth().background(ItsL3.field, RoundedCornerShape(8.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("浏览器打开：$deviceCodeUrl", fontSize = 12.sp, color = ItsL3.secondaryText)
                            Text("代码：$code", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ItsL3.accentText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ItsL3Button("复制代码", onClick = { vm.copyText("code", code) }, height = 32.dp)
                                ItsL3Button("打开浏览器", onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(deviceCodeUrl))) } }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                            }
                        }
                    }
                    if (msLoggingIn) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ItsL3.accent, trackColor = ItsL3.field)
                    ItsL3Button(if (msLoggingIn) "登录中…" else "开始登录", onClick = { vm.startMicrosoftLogin() }, enabled = !msLoggingIn, height = 36.dp)
                }
            }
        }
    }

    if (showTouchEditor) {
        TouchLayoutPreviewDialog(initialPresetId = defaultTouch, onDismiss = { showTouchEditor = false }, onSaved = { defaultTouch = it; vm.settings.touchPresetId = it })
    }
}

private fun updateServiceVersion(vm: MainViewModel): String = vm.updateService.currentVersion()
