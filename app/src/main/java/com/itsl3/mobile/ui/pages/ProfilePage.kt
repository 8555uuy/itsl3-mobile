package com.itsl3.mobile.ui.pages

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.core.account.AccountType
import com.itsl3.mobile.core.touch.TouchPresets
import com.itsl3.mobile.touch.TouchLayoutPreviewDialog
import com.itsl3.mobile.ui.PageHeader
import com.itsl3.mobile.ui.TagChip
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

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { PageHeader("我的与设置", "账号管理 · 默认启动参数 · 插件预留与许可") }

        // 账号
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("游戏账号", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Row {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it }, modifier = Modifier.weight(1f),
                            label = { Text("离线用户名（英文/数字/_）") }, singleLine = true,
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { vm.addOfflineAccount(newName); newName = "" }, modifier = Modifier.align(Alignment.CenterVertically)) { Text("添加") }
                    }
                    OutlinedButton(onClick = { showMsDialog = true }, modifier = Modifier.fillMaxWidth()) { Text("微软账号登录（设备码 OAuth）") }

                    accounts.forEach { acc ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = current?.id == acc.id, onClick = { vm.selectAccount(acc.id) })
                            Column(Modifier.weight(1f)) {
                                Text(acc.username, fontWeight = FontWeight.Medium)
                                Text(if (acc.type == AccountType.OFFLINE) "离线模式" else "Microsoft 正版", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (accounts.size > 1 || current?.id != acc.id) {
                                TextButton(onClick = { vm.removeAccount(acc.id) }) { Text("移除", color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
                            }
                        }
                    }
                    if (accounts.isEmpty()) Text("尚未添加账号。首次启动游戏会自动创建离线 Steve，也可手动添加。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        // 默认偏好
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("新建实例默认值", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("默认内存：$ramDefault MB", fontSize = 13.sp)
                    Slider(value = ramDefault.toFloat(), onValueChange = { ramDefault = ((it.toInt() / 256) * 256).coerceIn(1024, 8192); vm.settings.defaultRamMb = ramDefault }, valueRange = 1024f..8192f)
                    Text("默认触控方案", fontSize = 13.sp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TouchPresets.all().forEach { tp ->
                            FilterChip(selected = defaultTouch == tp.id, onClick = { defaultTouch = tp.id; vm.settings.touchPresetId = tp.id }, label = { Text(tp.name, fontSize = 11.sp) })
                        }
                    }
                    OutlinedButton(onClick = { showTouchEditor = true }, modifier = Modifier.fillMaxWidth()) { Text("自定义并预览触控按键布局…") }
                }
            }
        }

        // 分享码
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("分享码导入（跨设备互通）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("粘贴朋友发来的 ITSL3- 开头分享码，一键按相同版本、加载器、内存与触控预设建实例。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = shareInput, onValueChange = { shareInput = it }, label = { Text("ITSL3-XXXX-...") }, modifier = Modifier.fillMaxWidth())
                    Button(onClick = { vm.importShareCode(shareInput.trim()); shareInput = "" }, enabled = shareInput.startsWith("ITSL3-"), modifier = Modifier.fillMaxWidth()) { Text("导入并创建实例") }
                }
            }
        }

        // 插件预留桥
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("插件接口（预留 · 权限收敛审查）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text("手机版沿用电脑版 .itslpack 清单规范，但屏蔽子进程调用与全盘文件读写。第二阶段将接入 QuickJS 沙箱运行时。现在可预览权限审查结果：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { pluginLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("选择 .itslpack 进行权限审查") }
                    pluginReview?.let { r ->
                        HorizontalDivider()
                        Text("${r.info.name} v${r.info.version}（${r.info.id}）", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        if (r.info.description.isNotBlank()) Text(r.info.description, fontSize = 12.sp)
                        Text("允许权限（${r.review.granted.size}）：", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        r.review.granted.forEach { Text("✓ $it", fontSize = 12.sp) }
                        if (r.review.rejected.isNotEmpty()) {
                            Text("已拦截权限（${r.review.rejected.size}）：", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                            r.review.rejected.forEach { (p, why) -> Text("✕ $p — $why", fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                        }
                        TextButton(onClick = { vm.clearPluginReview() }) { Text("收起结果", fontSize = 12.sp) }
                    }
                }
            }
        }

        // 关于与许可
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("关于 itsl3 手机版", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TagChip("0.1.0")
                        TagChip("arm64-v8a")
                        TagChip("GPL-3.0")
                    }
                    Text("itsl3 官方独立实现的开源 Minecraft 启动器，非 Mojang / Microsoft 官方产品。界面采用 Kotlin + Jetpack Compose 原生触屏设计；Java 游戏进程运行于内嵌 OpenJDK 与补丁 LWJGL。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("运行底座与原生图形转译桥致谢：Zalith Launcher 2、PojavLauncher、MobileGlues、GL4ES / NG-GL4ES、OpenJDK（详见 THIRD_PARTY_NOTICES.md）。", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (showMsDialog) {
        AlertDialog(
            onDismissRequest = { showMsDialog = false; if (!msLoggingIn) vm.cancelMicrosoftUi() },
            title = { Text("微软设备码登录") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("不内置第三方 clientId，请填入你在 Azure 注册的公共客户端 ID（需开启“允许公共客户端流”），或自填测试客户端。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(value = clientId, onValueChange = { clientId = it }, label = { Text("OAuth Client ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    deviceCode?.let { dc ->
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("请在浏览器打开：${dc.verificationUri}", fontSize = 12.sp)
                                Text("输入代码：${dc.userCode}", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { vm.copyText("code", dc.userCode) }) { Text("复制代码", fontSize = 12.sp) }
                                    OutlinedButton(onClick = {
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dc.verificationUri))) }
                                    }) { Text("打开浏览器", fontSize = 12.sp) }
                                }
                            }
                        }
                    }
                    if (msLoggingIn && deviceCode == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (msLoggingIn && deviceCode != null) Text("正在轮询等待你完成授权…", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = { Button(onClick = { vm.startMicrosoftLogin(clientId) }, enabled = !msLoggingIn) { Text(if (msLoggingIn) "登录中…" else "开始登录") } },
            dismissButton = { TextButton(onClick = { showMsDialog = false }) { Text("关闭窗口") } },
        )
    }

    if (showTouchEditor) {
        TouchLayoutPreviewDialog(initialPresetId = defaultTouch, onDismiss = { showTouchEditor = false }, onSaved = { defaultTouch = it; vm.settings.touchPresetId = it })
    }
}
