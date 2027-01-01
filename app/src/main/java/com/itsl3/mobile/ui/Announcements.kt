package com.itsl3.mobile.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.desktop.UpdateService
import com.itsl3.mobile.viewmodel.MainViewModel

// 桌面 announcementDialog 同构：公告列表 + 等级徽标 + 链接 + 我知道了（记录已读）
fun announcementLevelColor(level: String) = when (level) {
    "important", "warning" -> ItsL3.warning
    "success" -> ItsL3.success
    "error" -> ItsL3.danger
    else -> ItsL3.accentText
}

fun announcementLevelLabel(level: String) = when (level) {
    "important", "warning" -> "重要"
    "success" -> "动态"
    "error" -> "故障"
    else -> "信息"
}

@Composable
fun AnnouncementCard(a: UpdateService.Announcement, modifier: Modifier = Modifier, maxLines: Int = 4) {
    val context = LocalContext.current
    Column(modifier.fillMaxWidth().background(ItsL3.surfaceAlt, RoundedCornerShape(8.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.background(announcementLevelColor(a.level).copy(alpha = 0.18f), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                Text(announcementLevelLabel(a.level), fontSize = 9.sp, color = announcementLevelColor(a.level))
            }
            Text(a.title, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = ItsL3.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(a.date, fontSize = 10.sp, color = ItsL3.mutedText)
        }
        Text(a.content, fontSize = 11.sp, color = ItsL3.secondaryText, maxLines = maxLines)
        if (a.link.isNotEmpty()) Text(
            a.linkText.ifEmpty { "查看详情" }, fontSize = 11.sp, color = ItsL3.accentText, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(a.link))) } },
        )
    }
}

@Composable
fun AnnouncementsDialog(vm: MainViewModel, announcements: List<UpdateService.Announcement>, onDismiss: () -> Unit, markSeen: Boolean = false) {
    Dialog(onDismissRequest = onDismiss) {
        ItsL3DialogSurface(title = "公告", onClose = onDismiss, modifier = Modifier.fillMaxWidth(0.72f)) {
            if (announcements.isEmpty()) {
                Text("暂时没有公告。公告来自 GitHub 仓库 announcements.json。", fontSize = 12.sp, color = ItsL3.mutedText)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    announcements.forEach { a -> AnnouncementCard(a, maxLines = 8) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                ItsL3Button("我知道了", onClick = {
                    if (markSeen) vm.markAnnouncementsSeen(announcements)
                    onDismiss()
                }, height = 32.dp)
            }
        }
    }
}
