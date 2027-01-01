package com.itsl3.mobile.ui.pages

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel

// 桌面 AccountsPage.qml 同构：离线账号 + 微软正版 + 皮肤站外置登录
@Composable
fun AccountsPage(vm: MainViewModel) {
    val accounts by vm.accounts.collectAsState()
    val current by vm.currentAccount.collectAsState()
    val deviceCode by vm.deviceCode.collectAsState()
    val deviceCodeUrl by vm.deviceCodeUrl.collectAsState()
    val msLoggingIn by vm.msLoggingIn.collectAsState()
    val context = LocalContext.current

    var newName by remember { mutableStateOf("") }
    var showMsDialog by remember { mutableStateOf(false) }
    var showAuthlibDialog by remember { mutableStateOf(false) }
    var authlibServer by remember { mutableStateOf("") }
    var authlibUser by remember { mutableStateOf("") }
    var authlibPass by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize()) {
        PageHeader("账号", "管理离线账号、微软正版登录与皮肤站外置登录")
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
            }

            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("在线登录", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        ItsL3Button("微软账号登录（设备码 OAuth · 已内置 Client ID）", onClick = { showMsDialog = true }, height = 36.dp, modifier = Modifier.fillMaxWidth())
                        Text("与电脑版同一套 OAuth 配置，登录后可与电脑版共用正版账号。", fontSize = 10.sp, color = ItsL3.mutedText)
                        ItsL3Button("皮肤站外置登录（authlib-injector）", onClick = { showAuthlibDialog = true }, kind = ItsL3ButtonKind.Secondary, height = 36.dp, modifier = Modifier.fillMaxWidth())
                        Text("支持 LittleSkin 等标准 Yggdrasil 皮肤站，账号数据与电脑版 accounts.json 互通。", fontSize = 10.sp, color = ItsL3.mutedText)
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

    if (showAuthlibDialog) {
        Dialog(onDismissRequest = { showAuthlibDialog = false }) {
            ItsL3DialogSurface(title = "皮肤站外置登录", onClose = { showAuthlibDialog = false }) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    ItsL3TextField(value = authlibServer, onValueChange = { authlibServer = it.trim() }, label = "皮肤站 API 地址（如 https://littleskin.cn/api/yggdrasil）", singleLine = true)
                    ItsL3TextField(value = authlibUser, onValueChange = { authlibUser = it }, label = "用户名 / 邮箱", singleLine = true)
                    ItsL3TextField(value = authlibPass, onValueChange = { authlibPass = it }, label = "密码", singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Spacer(Modifier.weight(1f))
                        ItsL3Button("取消", onClick = { showAuthlibDialog = false }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                        ItsL3Button("登录", onClick = {
                            vm.addExternalAccount(authlibServer, authlibUser, authlibPass)
                            showAuthlibDialog = false
                        }, height = 32.dp)
                    }
                }
            }
        }
    }
}
