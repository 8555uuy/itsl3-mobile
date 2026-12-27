package com.itsl3.mobile.ui.pages

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import com.itsl3.mobile.core.account.AccountType
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

@Composable
fun ProfilePage(vm: MainViewModel) {
    val accounts by vm.accounts.collectAsState()
    val current by vm.currentAccount.collectAsState()
    val deviceCode by vm.deviceCode.collectAsState()
    val msLoggingIn by vm.msLoggingIn.collectAsState()
    val pluginReview by vm.pluginReview.collectAsState()
    val context = LocalContext.current

    var newName by remember { mutableStateOf("") }
    var clientId by remember { mutableStateOf(vm.settings.oauthClientId) }
    var showMsDialog by remember { mutableStateOf(false) }
    var shareInput by remember { mutableStateOf("") }
    var ramDefault by remember { mutableIntStateOf(vm.settings.defaultRamMb) }
    var defaultTouch by remember { mutableStateOf(vm.settings.touchPresetId) }
    var showTouchEditor by remember { mutableStateOf(false) }

    val pluginLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.reviewPluginPack(it) }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader("我的与设置", "账号管理 · 默认启动参数 · 插件接口与许可")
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
                        ItsL3Button("微软账号登录（设备码 OAuth）", onClick = { showMsDialog = true }, kind = ItsL3ButtonKind.Secondary, height = 34.dp, modifier = Modifier.fillMaxWidth())
                        accounts.forEach { acc ->
                            Row(
                                Modifier.fillMaxWidth().background(if (current?.id == acc.id) ItsL3.accentSoft else ItsL3.surfaceAlt, RoundedCornerShape(8.dp))
                                    .clickable { vm.selectAccount(acc.id) }.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.size(8.dp).background(if (current?.id == acc.id) ItsL3.accent else ItsL3.mutedText, CircleShape))
                                Spacer(Modifier.width(9.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(acc.username, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = ItsL3.text)
                                    Text(if (acc.type == AccountType.OFFLINE) "离线模式" else "Microsoft 正版", fontSize = 10.sp, color = ItsL3.mutedText)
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

            // 右列：默认偏好 + 插件审查 + 关于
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
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text("插件接口（权限收敛审查）", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        Text("沿用电脑版 .itslpack 清单规范，屏蔽子进程与全盘文件权限；插件沙箱运行时在下一阶段开放。", fontSize = 11.sp, color = ItsL3.secondaryText)
                        ItsL3Button("选择 .itslpack 预览权限审查", onClick = { pluginLauncher.launch(arrayOf("*/*")) }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                        pluginReview?.let { r ->
                            HorizontalDivider(color = ItsL3.border)
                            Text("${r.info.name} v${r.info.version}（${r.info.id}）", fontWeight = FontWeight.Bold, fontSize = 12.sp, color = ItsL3.text)
                            Text("允许 ${r.review.granted.size} 项 · 拦截 ${r.review.rejected.size} 项", fontSize = 11.sp, color = ItsL3.accentText)
                            r.review.rejected.entries.take(4).forEach { (p, why) -> Text("✕ $p — $why", fontSize = 10.sp, color = ItsL3.danger) }
                            ItsL3Button("收起结果", onClick = { vm.clearPluginReview() }, kind = ItsL3ButtonKind.Ghost, height = 26.dp)
                        }
                    }
                }

                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painter = painterResource(R.drawable.ic_launcher_art), contentDescription = null, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("itsl3", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = ItsL3.text)
                                TagChip("v0.1.2")
                                TagChip("arm64-v8a")
                                TagChip("GPL-3.0")
                            }
                            Text("itsl3 官方开源启动器 · 与电脑版同一品牌与账号体系", fontSize = 11.sp, color = ItsL3.secondaryText)
                            Text("运行底座致谢：Zalith Launcher 2 / PojavLauncher / MobileGlues / GL4ES / OpenJDK", fontSize = 10.sp, color = ItsL3.mutedText)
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
                    Text("不内置第三方 clientId，请填入你在 Azure 注册的公共客户端 ID（开启“允许公共客户端流”）。", fontSize = 12.sp, color = ItsL3.secondaryText)
                    ItsL3TextField(value = clientId, onValueChange = { clientId = it }, label = "OAuth Client ID", modifier = Modifier.fillMaxWidth())
                    deviceCode?.let { dc ->
                        Column(Modifier.fillMaxWidth().background(ItsL3.field, RoundedCornerShape(8.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("浏览器打开：${dc.verificationUri}", fontSize = 12.sp, color = ItsL3.secondaryText)
                            Text("代码：${dc.userCode}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = ItsL3.accentText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ItsL3Button("复制代码", onClick = { vm.copyText("code", dc.userCode) }, height = 32.dp)
                                ItsL3Button("打开浏览器", onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dc.verificationUri))) } }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                            }
                        }
                    }
                    if (msLoggingIn) LinearProgressIndicator(Modifier.fillMaxWidth(), color = ItsL3.accent, trackColor = ItsL3.field)
                    ItsL3Button(if (msLoggingIn) "登录中…" else "开始登录", onClick = { vm.startMicrosoftLogin(clientId) }, enabled = !msLoggingIn, height = 36.dp)
                }
            }
        }
    }

    if (showTouchEditor) {
        TouchLayoutPreviewDialog(initialPresetId = defaultTouch, onDismiss = { showTouchEditor = false }, onSaved = { defaultTouch = it; vm.settings.touchPresetId = it })
    }
}
