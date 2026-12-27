package com.itsl3.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
        window.statusBarColor = android.graphics.Color.parseColor("#0F1318")
        window.navigationBarColor = android.graphics.Color.parseColor("#0F1318")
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
                    Triple("首页", Icons.Default.Home, 0),
                    Triple("实例", Icons.Default.Menu, 1),
                    Triple("资源", Icons.Default.Search, 2),
                    Triple("运行时", Icons.Default.Build, 3),
                    Triple("我的", Icons.Default.AccountCircle, 4),
                )
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar {
                            items.forEach { (label, icon, idx) ->
                                NavigationBarItem(
                                    selected = tab == idx,
                                    onClick = { tab = idx },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    },
                ) { padding ->
                    Surface(Modifier.fillMaxSize().padding(padding), color = MaterialTheme.colorScheme.background) {
                        when (tab) {
                            0 -> HomePage(vm = vm, onNavigateTab = { tab = it })
                            1 -> InstancesPage(vm = vm)
                            2 -> ResourcesPage(vm = vm)
                            3 -> RuntimePage(vm = vm)
                            4 -> ProfilePage(vm = vm)
                        }
                    }
                }
            }
        }
    }
}
