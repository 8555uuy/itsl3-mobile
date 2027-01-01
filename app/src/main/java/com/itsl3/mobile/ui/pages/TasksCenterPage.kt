package com.itsl3.mobile.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.ui.*
import com.itsl3.mobile.viewmodel.AppTask
import com.itsl3.mobile.viewmodel.MainViewModel

// 桌面 TasksPage.qml 同构：所有下载、修复、备份任务的进度与失败原因
@Composable
fun TasksCenterPage(vm: MainViewModel) {
    val tasks by vm.tasks.collectAsState()
    val instances by vm.instances.collectAsState()

    Column(Modifier.fillMaxSize()) {
        PageHeader(
            title = "任务中心",
            subtitle = "所有下载、修复、备份任务的进度与失败原因",
            trailing = {
                ItsL3Button("清除已完成", onClick = { vm.clearFinishedTasks() }, kind = ItsL3ButtonKind.Secondary, height = 30.dp)
            },
        )
        Column(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tasks.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("暂无任务。安装版本、下载 Mod、修复文件、备份实例时这里会显示进度。", fontSize = 12.sp, color = ItsL3.mutedText)
                }
            } else {
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(tasks, key = { it.id }) { t ->
                        TaskRow(t, onRetry = {
                            if (t.failed && t.id.startsWith("repair_")) {
                                val instId = t.id.removePrefix("repair_")
                                instances.firstOrNull { it.id == instId }?.let { vm.repairInstanceFiles(it) }
                            } else {
                                vm.showToast("该任务请回到原入口重新发起")
                            }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskRow(t: AppTask, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(ItsL3.surface)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                t.failed -> {
                    Box(Modifier.background(ItsL3.danger.copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text("失败", fontSize = 9.sp, color = ItsL3.danger)
                    }
                    Text("重试", fontSize = 11.sp, color = ItsL3.accentText, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickableNoRipple { onRetry() }.padding(3.dp))
                }
                t.done -> {
                    Box(Modifier.background(ItsL3.success.copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                        Text("完成", fontSize = 9.sp, color = ItsL3.success)
                    }
                }
                else -> Text("进行中", fontSize = 10.sp, color = ItsL3.accentText)
            }
        }
        Text(t.status, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (!t.done && t.progress != null) {
            LinearProgressIndicator(
                progress = { t.progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                color = if (t.failed) ItsL3.danger else ItsL3.accent,
                trackColor = ItsL3.field,
            )
            Text("${(t.progress.coerceIn(0f, 1f) * 100).toInt()}%", fontSize = 10.sp, color = ItsL3.mutedText)
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier = this.clickable(onClick = onClick)
