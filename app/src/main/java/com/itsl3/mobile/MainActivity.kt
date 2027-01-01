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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.ui.ItsL3
import com.itsl3.mobile.ui.ItsL3Theme
import com.itsl3.mobile.ui.pages.*
import com.itsl3.mobile.viewmodel.MainViewModel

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

                var tab by remember { mutableIntStateOf(0) }
                val items = listOf(
                    Quadruple("首页", Icons.Default.Home, 0),
                    Quadruple("实例", Icons.Default.Widgets, 1),
                    Quadruple("资源", Icons.Default.Storefront, 2),
                    Quadruple("联机", Icons.Default.Group, 3),
                    Quadruple("运行时", Icons.Default.Memory, 4),
                    Quadruple("我的", Icons.Default.Person, 5),
                )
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
                        // 左侧窄边栏：对齐电脑版侧栏 #14171c，节省横屏纵向空间
                        Column(
                            modifier = Modifier
                                .width(88.dp)
                                .fillMaxHeight()
                                .background(ItsL3.sidebar)
                                .border(width = 1.dp, color = ItsL3.border)
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Image(
                                    painter = painterResource(R.drawable.ic_launcher_art),
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)),
                                )
                            }
                            Spacer(Modifier.height(3.dp))
                            Text("itsl3", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
                            Spacer(Modifier.height(10.dp))
                            items.forEach { (label, icon, idx) ->
                                val selected = tab == idx
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(if (selected) ItsL3.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                        .clickable { tab = idx }
                                        .padding(vertical = 7.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Icon(icon, contentDescription = label, tint = if (selected) ItsL3.accentText else ItsL3.mutedText, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.height(2.dp))
                                    Text(label, fontSize = 10.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, color = if (selected) ItsL3.accentText else ItsL3.secondaryText)
                                }
                                Spacer(Modifier.height(2.dp))
                            }
                            Spacer(Modifier.weight(1f))
                            Text("v0.2.0", fontSize = 9.sp, color = ItsL3.mutedText)
                        }
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            when (tab) {
                                0 -> HomePage(vm = vm, onNavigateTab = { tab = it })
                                1 -> InstancesPage(vm = vm)
                                2 -> ResourcesPage(vm = vm)
                                3 -> MultiplayerPage(vm = vm)
                                4 -> RuntimePage(vm = vm)
                                5 -> ProfilePage(vm = vm)
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class Quadruple<A, B, C>(val first: A, val second: B, val third: C)
