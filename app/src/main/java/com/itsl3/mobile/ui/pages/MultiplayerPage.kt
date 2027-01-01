package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.terracotta.TerracottaService
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.MainViewModel
import kotlinx.coroutines.delay

/** 联机大厅（陶瓦 Terracotta）：创建房间 / 加入房间，状态与桌面联机大厅一致 */
@Composable
fun MultiplayerPage(vm: MainViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var state by remember { mutableStateOf<TerracottaService.TcState?>(null) }
    var player by remember { mutableStateOf(vm.currentAccount.value?.name ?: "Steve") }
    var roomInput by remember { mutableStateOf("") }
    var hostRoom by remember { mutableStateOf("") }
    var initializing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        if (!TerracottaService.initialized) {
            initializing = true
            vm.tcInitialize()
            // 初始化是后台任务，轮询直到可用或超时
            var waited = 0
            while (!TerracottaService.initialized && waited < 10000) { delay(300); waited += 300 }
            initializing = false
        }
    }
    // 500ms 轮询状态（官方建议间隔）
    LaunchedEffect(TerracottaService.initialized) {
        if (!TerracottaService.initialized) return@LaunchedEffect
        while (true) {
            state = TerracottaService.poll()
            // 房主开房成功后把邀请码回显到输入框
            if (state?.state == TerracottaService.STATE_HOST_OK && state?.room?.isNotEmpty() == true) {
                hostRoom = state?.room ?: hostRoom
            }
            delay(500)
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageHeader("联机大厅", "陶瓦 Terracotta · 与电脑版同一房间体系，局域网/异地均可")
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("当前状态", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                    Text(TerracottaService.stateLabel(state), fontSize = 12.sp, color = ItsL3.accentText)
                    TerracottaService.metadataInfo()?.let { Text(it, fontSize = 10.sp, color = ItsL3.mutedText) }
                    if (initializing) Text("正在初始化联机组件…", fontSize = 11.sp, color = ItsL3.secondaryText)
                    val st = state
                    if (st?.state == TerracottaService.STATE_HOST_OK || st?.state == TerracottaService.STATE_GUEST_OK) {
                        if (st.room.isNotEmpty()) Text("邀请码：${st.room}", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ItsL3.text)
                        if (st.url.isNotEmpty()) Text("虚拟网地址：${st.url}", fontSize = 11.sp, color = ItsL3.secondaryText)
                        if (st.profiles.isNotEmpty()) Text("在线成员：${st.profiles.joinToString("、")}", fontSize = 11.sp, color = ItsL3.secondaryText)
                    }
                    if (st?.state == TerracottaService.STATE_EXCEPTION) {
                        Text("请点击「返回待机」后重试；如多次失败，可在设置里导出日志反馈。", fontSize = 11.sp, color = ItsL3.warning)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ItsL3Button("返回待机", onClick = { vm.tcBackToWaiting() }, kind = ItsL3ButtonKind.Secondary, height = 32.dp)
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ItsL3Card(Modifier.weight(1f), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("创建房间", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        ItsL3TextField(value = hostRoom, onValueChange = { hostRoom = it }, label = "邀请码（留空自动生成）", modifier = Modifier.fillMaxWidth())
                        ItsL3Button("开房并等待加入", onClick = { vm.tcHost(hostRoom.trim(), player) }, height = 34.dp, modifier = Modifier.fillMaxWidth())
                        Text("开房后启动 Minecraft，对局域网开放即可被好友加入；异地好友通过邀请码加入。", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }
                ItsL3Card(Modifier.weight(1f), padding = 12.dp) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("加入房间", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                        ItsL3TextField(value = roomInput, onValueChange = { roomInput = it }, label = "好友的邀请码", modifier = Modifier.fillMaxWidth())
                        ItsL3Button("加入", onClick = { vm.tcJoin(roomInput.trim(), player) }, kind = ItsL3ButtonKind.Secondary, height = 34.dp, modifier = Modifier.fillMaxWidth())
                        Text("连接成功后游戏内直连即可（会显示虚拟网地址）。", fontSize = 10.sp, color = ItsL3.mutedText)
                    }
                }
            }

            ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("设置", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = ItsL3.text)
                    ItsL3TextField(value = player, onValueChange = { player = it }, label = "联机显示名（默认当前账号名）", modifier = Modifier.fillMaxWidth())
                    Text("首次使用会弹出系统 VPN 授权（陶瓦通过虚拟网卡组网），授权后即可正常联机。", fontSize = 10.sp, color = ItsL3.mutedText)
                    ItsL3Button("导出联机日志", onClick = { vm.copyText("terracotta-logs", TerracottaService.exportLogs(context).takeLast(4000)) }, kind = ItsL3ButtonKind.Ghost, height = 28.dp)
                }
            }
        }
    }
}
