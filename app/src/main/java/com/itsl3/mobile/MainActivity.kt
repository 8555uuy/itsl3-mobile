package com.itsl3.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.ui.AnnouncementsDialog
import com.itsl3.mobile.ui.ItsL3
import com.itsl3.mobile.ui.ItsL3Theme
import com.itsl3.mobile.ui.pages.*
import com.itsl3.mobile.viewmodel.MainViewModel

private data class NavItem(val label: String, val icon: ImageVector, val idx: Int)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onResume() {
        super.onResume()
        vm.refreshCrashReport()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.parseColor("#14171C")
        window.navigationBarColor = android.graphics.Color.parseColor("#14171C")
        setContent {
            ItsL3Theme {
                val snackbarHostState = remember { SnackbarHostState() }
                val toast by vm.toast.collectAsState()
                LaunchedEffect(toast) {
                    val msg = toast
                    if (msg != null) {
                        snackbarHostState.showSnackbar(msg)
                        vm.consumeToast()
                    }
                }

                // 单一页面注册表（对齐电脑版 Main.qml builtinPages 的分组与顺序）
                val gameGroup = listOf(
                    NavItem("首页", Icons.Default.Home, 0),
                    NavItem("实例", Icons.Default.Widgets, 1),
                    NavItem("下载", Icons.Default.Download, 2),
                    NavItem("联机", Icons.Default.Group, 3),
                )
                val supportGroup = listOf(
                    NavItem("账号", Icons.Default.Person, 4),
                    NavItem("诊断", Icons.Default.MonitorHeart, 5),
                    NavItem("提问题", Icons.Default.ChatBubble, 6),
                    NavItem("任务中心", Icons.Default.Checklist, 7),
                    NavItem("运行时", Icons.Default.Memory, 8),
                    NavItem("插件", Icons.Default.Extension, 9),
                )

                var tab by remember { mutableIntStateOf(0) }
                val announcements by vm.announcements.collectAsState()
                var showStartupAnnouncements by remember { mutableStateOf(false) }
                var announcementChecked by remember { mutableStateOf(false) }

                LaunchedEffect(announcements) {
                    if (!announcementChecked && announcements.isNotEmpty()) {
                        announcementChecked = true
                        // 桌面 maybeShowAnnouncements：有未读重要公告时启动弹窗提醒
                        if (vm.hasUnreadAnnouncements(announcements) && announcements.any { it.level in listOf("important", "warning", "error") }) {
                            showStartupAnnouncements = true
                        } else if (vm.hasUnreadAnnouncements(announcements)) {
                            vm.markAnnouncementsSeen(announcements)
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = ItsL3.background,
                    snackbarHost = {
                        SnackbarHost(snackbarHostState) { data ->
                            Snackbar(
                                snackbarData = data,
                                containerColor = ItsL3.surfaceAlt,
                                contentColor = ItsL3.text,
                                actionColor = ItsL3.accentText,
                            )
                        }
                    },
                ) { padding ->
                    Row(Modifier.fillMaxSize().padding(padding).background(ItsL3.background)) {
                        // 左侧窄边栏：对齐电脑版侧栏 #14171c，分组 + 紧凑行高
                        Column(
                            modifier = Modifier
                                .width(78.dp)
                                .fillMaxHeight()
                                .background(ItsL3.sidebar)
                                .border(width = 1.dp, color = ItsL3.border)
                                .padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_art),
                                contentDescription = null,
                                modifier = Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)),
                            )
                            Text("itsl3", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                            Spacer(Modifier.height(6.dp))
                            Column(
                                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                NavGroupLabel("游戏")
                                gameGroup.forEach { NavItemRow(it, tab) { tab = it.idx } }
                                Spacer(Modifier.height(6.dp))
                                NavGroupLabel("支持")
                                supportGroup.forEach { NavItemRow(it, tab) { tab = it.idx } }
                                Spacer(Modifier.height(6.dp))
                                NavItemRow(NavItem("设置", Icons.Default.Settings, 10), tab) { tab = 10 }
                            }
                            Text("v0.3.0", fontSize = 9.sp, color = ItsL3.mutedText)
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            when (tab) {
                                0 -> HomePage(vm = vm, onNavigateTab = { tab = it })
                                1 -> InstancesPage(vm = vm)
                                2 -> DownloadPage(vm = vm)
                                3 -> MultiplayerPage(vm = vm)
                                4 -> AccountsPage(vm = vm)
                                5 -> DiagnosePage(vm = vm)
                                6 -> FeedbackPage(vm = vm)
                                7 -> TasksCenterPage(vm = vm)
                                8 -> RuntimePage(vm = vm)
                                9 -> PluginsPage(vm = vm)
                                else -> SettingsPage(vm = vm)
                            }
                        }
                    }
                }

                if (showStartupAnnouncements) {
                    AnnouncementsDialog(vm, announcements, onDismiss = { showStartupAnnouncements = false }, markSeen = true)
                }
            }
        }
    }
}

@Composable
private fun NavGroupLabel(label: String) {
    Text(label, fontSize = 8.sp, color = ItsL3.mutedText, letterSpacing = 2.sp, modifier = Modifier.padding(vertical = 2.dp))
}

@Composable
private fun NavItemRow(item: NavItem, tab: Int, onClick: () -> Unit) {
    val selected = tab == item.idx
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) ItsL3.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(item.icon, contentDescription = item.label, tint = if (selected) ItsL3.accentText else ItsL3.mutedText, modifier = Modifier.size(17.dp))
        Spacer(Modifier.height(1.dp))
        Text(item.label, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) ItsL3.accentText else ItsL3.secondaryText)
    }
    Spacer(Modifier.height(1.dp))
}
