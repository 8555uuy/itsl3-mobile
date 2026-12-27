package com.itsl3.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itsl3.mobile.viewmodel.AppTask

enum class ItsL3ButtonKind { Primary, Secondary, Ghost, Danger }

@Composable
fun ItsL3Button(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ItsL3ButtonKind = ItsL3ButtonKind.Primary,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 36.dp,
) {
    val bg = when (kind) {
        ItsL3ButtonKind.Primary -> ItsL3.accent
        ItsL3ButtonKind.Secondary -> ItsL3.surfaceAlt
        ItsL3ButtonKind.Ghost -> Color.Transparent
        ItsL3ButtonKind.Danger -> Color(0x24DC3D43)
    }
    val fg = when (kind) {
        ItsL3ButtonKind.Primary -> Color.White
        ItsL3ButtonKind.Secondary -> ItsL3.text
        ItsL3ButtonKind.Ghost -> ItsL3.secondaryText
        ItsL3ButtonKind.Danger -> Color(0xFFFF9094)
    }
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.4f))
            .then(if (kind == ItsL3ButtonKind.Secondary) Modifier.border(1.dp, ItsL3.border, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (height < 34.dp) 10.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(if (height < 34.dp) 15.dp else 17.dp))
            Spacer(Modifier.width(5.dp))
        }
        Text(text, color = if (enabled) fg else fg.copy(alpha = 0.5f), fontSize = if (height < 34.dp) 11.sp else 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
fun ItsL3Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val base = modifier
        .clip(shape)
        .background(ItsL3.surface)
        .border(1.dp, ItsL3.border, shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    Column(base.padding(padding), content = content)
}

@Composable
fun ItsL3Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (selected) ItsL3.accentSoft else ItsL3.surfaceAlt
    val fg = if (selected) ItsL3.accentText else ItsL3.secondaryText
    val bd = if (selected) ItsL3.accent.copy(alpha = 0.45f) else ItsL3.border
    Box(
        modifier = modifier
            .height(28.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(bg)
            .border(1.dp, bd, RoundedCornerShape(7.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 11.sp, color = fg, maxLines = 1, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
fun ItsL3TextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    readOnly: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = singleLine,
        readOnly = readOnly,
        shape = RoundedCornerShape(8.dp),
        label = label?.let { { Text(it, fontSize = 12.sp) } },
        placeholder = placeholder?.let { { Text(it, fontSize = 12.sp, color = ItsL3.mutedText) } },
        trailingIcon = trailing,
        textStyle = LocalTextStyle.current.copy(fontSize = 13.sp, color = ItsL3.text),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = ItsL3.text,
            unfocusedTextColor = ItsL3.text,
            focusedContainerColor = ItsL3.field,
            unfocusedContainerColor = ItsL3.field,
            focusedBorderColor = ItsL3.accent,
            unfocusedBorderColor = ItsL3.border,
            focusedLabelColor = ItsL3.accentText,
            unfocusedLabelColor = ItsL3.mutedText,
            cursorColor = ItsL3.accent,
        ),
    )
}

@Composable
fun ItsL3DialogSurface(title: String, onClose: () -> Unit, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = ItsL3.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, ItsL3.border),
        modifier = modifier.widthIn(max = 720.dp).fillMaxWidth(0.94f).fillMaxHeight(0.9f),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = ItsL3.text, modifier = Modifier.weight(1f))
                ItsL3Button("关闭", onClick = onClose, kind = ItsL3ButtonKind.Ghost, height = 28.dp)
            }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.weight(1f), content = content)
        }
    }
}

@Composable
fun PageHeader(title: String, subtitle: String? = null, trailing: (@Composable RowScope.() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = ItsL3.text)
            if (subtitle != null) Text(subtitle, fontSize = 11.sp, color = ItsL3.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

@Composable
fun TagChip(text: String, color: Color = ItsL3.surfaceAlt) {
    Box(
        Modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(text, fontSize = 10.sp, color = ItsL3.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TasksPanel(tasks: List<AppTask>, onClearDone: () -> Unit) {
    if (tasks.isEmpty()) return
    ItsL3Card(Modifier.fillMaxWidth(), padding = 12.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("任务中心（${tasks.count { !it.done }} 进行中）", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = ItsL3.text, modifier = Modifier.weight(1f))
                ItsL3Button("清除已完成", onClick = onClearDone, kind = ItsL3ButtonKind.Ghost, height = 28.dp)
            }
            tasks.take(6).forEach { t ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.title, fontSize = 12.sp, color = ItsL3.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            if (t.failed) "失败" else if (t.done) "完成" else "${((t.progress ?: 0f) * 100).toInt()}%",
                            fontSize = 11.sp, color = if (t.failed) ItsL3.danger else ItsL3.accentText,
                        )
                    }
                    if (!t.done) LinearProgressIndicator(progress = { t.progress ?: 0f }, modifier = Modifier.fillMaxWidth().height(3.dp), color = ItsL3.accent, trackColor = ItsL3.surfaceAlt)
                    Text(t.status, fontSize = 10.sp, color = ItsL3.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
