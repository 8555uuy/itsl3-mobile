package com.itsl3.mobile.touch

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.itsl3.mobile.core.touch.GlfwKeys
import com.itsl3.mobile.core.touch.TouchButton
import com.itsl3.mobile.core.touch.TouchLayoutCodec
import com.itsl3.mobile.core.touch.TouchPreset
import com.itsl3.mobile.core.touch.TouchPresets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

interface TouchInputSink {
    fun key(key: Int, down: Boolean)
    fun mouse(button: Int, down: Boolean)
    fun cursorPos(x: Float, y: Float)
    fun char(c: Char)
    fun scroll(dx: Double, dy: Double)
    fun reset()
}

/** 按键状态管理：确保重复帧不会重复发送 GLFW_PRESS */
internal class TouchKeyTracker(private val sink: TouchInputSink) {
    private val downKeys = mutableSetOf<Int>()
    private val downMouse = mutableSetOf<Int>()

    fun setKey(code: Int, pressed: Boolean) {
        if (code < 0) return
        if (pressed) {
            if (downKeys.add(code)) sink.key(code, true)
        } else {
            if (downKeys.remove(code)) sink.key(code, false)
        }
    }

    fun setMouse(button: Int, pressed: Boolean) {
        if (pressed) {
            if (downMouse.add(button)) sink.mouse(button, true)
        } else {
            if (downMouse.remove(button)) sink.mouse(button, false)
        }
    }

    fun releaseAll() {
        downKeys.toList().forEach { sink.key(it, false) }
        downMouse.toList().forEach { sink.mouse(it, false) }
        downKeys.clear()
        downMouse.clear()
    }
}

@Composable
fun TouchOverlayHost(
    preset: TouchPreset,
    sensitivity: Float,
    sink: TouchInputSink,
    onPresetChange: (TouchPreset) -> Unit,
    editMode: Boolean = false,
    onExitEditMode: () -> Unit = {},
    onExitGame: (() -> Unit)? = null,
    onToggleLog: (() -> Unit)? = null,
    showLogState: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var containerPx by remember { mutableStateOf(IntSizeCompat(1280, 720)) }
    var mouseMode by remember { mutableStateOf(false) }
    var virtualCursor by remember { mutableStateOf(Offset(640f, 360f)) }
    var toggleStates by remember(preset.id) { mutableStateOf(mapOf<String, Boolean>()) }
    var selectedBtnId by remember { mutableStateOf<String?>(null) }
    var showChat by remember { mutableStateOf(false) }
    var showKeyboard by remember { mutableStateOf(false) }
    var showPanel by remember { mutableStateOf(false) }
    var showAddBtn by remember { mutableStateOf(false) }
    val keyTracker = remember(sink) { TouchKeyTracker(sink) }

    LaunchedEffect(editMode) {
        if (!editMode) {
            selectedBtnId = null
            keyTracker.releaseAll()
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerPx = IntSizeCompat(it.width, it.height) },
    ) {
        val wPx = containerPx.w.toFloat().coerceAtLeast(1f)
        val hPx = containerPx.h.toFloat().coerceAtLeast(1f)
        LaunchedEffect(wPx, hPx) {
            virtualCursor = Offset(wPx / 2f, hPx / 2f)
        }

        // 底层空白区域：视角滑动 + 轻点左键（编辑模式下禁用避免误触）
        if (!editMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(sensitivity, mouseMode, wPx, hPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startMs = System.currentTimeMillis()
                            var last = down.position
                            var moved = false
                            val pointerId = down.id
                            try {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val change = ev.changes.firstOrNull { it.id == pointerId } ?: break
                                    if (!change.pressed) {
                                        if (!moved && System.currentTimeMillis() - startMs < 280) {
                                            keyTracker.setMouse(0, true)
                                            keyTracker.setMouse(0, false)
                                        }
                                        break
                                    }
                                    val delta = change.position - last
                                    if (delta.getDistance() > 3f) {
                                        moved = true
                                        change.consume()
                                    }
                                    if (moved) {
                                        val nx = (virtualCursor.x + delta.x * sensitivity).coerceIn(0f, wPx)
                                        val ny = (virtualCursor.y + delta.y * sensitivity).coerceIn(0f, hPx)
                                        virtualCursor = Offset(nx, ny)
                                        sink.cursorPos(nx, ny)
                                    }
                                    last = change.position
                                }
                            } catch (_: CancellationException) {
                                // 手势被打断时静默释放
                            }
                        }
                    },
            )
        }

        // 鼠标模式准星
        if (mouseMode && !editMode) {
            Box(
                modifier = Modifier
                    .offset { IntOffset((virtualCursor.x - 18f).roundToInt(), (virtualCursor.y - 18f).roundToInt()) }
                    .size(36.dp)
                    .border(1.5.dp, Color(0xAAFFFFFF), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(4.dp).background(Color.White, CircleShape))
            }
        }

        for (b in preset.buttons) {
            val btnWpx = with(density) { b.wDp.dp.toPx() }
            val btnHpx = with(density) { b.hDp.dp.toPx() }
            val cx = (b.x * wPx - btnWpx / 2f).coerceIn(-btnWpx * 0.2f, wPx - btnWpx * 0.8f)
            val cy = (b.y * hPx - btnHpx / 2f).coerceIn(-btnHpx * 0.2f, hPx - btnHpx * 0.8f)
            key(b.id) {
                when (b.kind) {
                    "joy" -> JoystickButton(
                        b = b,
                        editMode = editMode,
                        modifier = Modifier.offset { IntOffset(cx.roundToInt(), cy.roundToInt()) }.size(b.wDp.dp, b.hDp.dp),
                        onMoveKey = { code, pressed -> keyTracker.setKey(code, pressed) },
                        onDragBy = { dx, dy -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == b.id) it.copy(x = (it.x + dx).coerceIn(0.03f, 0.97f), y = (it.y + dy).coerceIn(0.03f, 0.97f)) else it })) },
                    )
                    "key", "mouse" -> ActionButton(
                        b = b,
                        pressed = toggleStates[b.id] == true,
                        selected = editMode && selectedBtnId == b.id,
                        editMode = editMode,
                        modifier = Modifier.offset { IntOffset(cx.roundToInt(), cy.roundToInt()) }.size(b.wDp.dp, b.hDp.dp),
                        onTapDown = { down ->
                            if (b.kind == "mouse") {
                                val btn = when (b.actionArg) { "right" -> 1; "middle" -> 2; else -> 0 }
                                if (b.toggle) {
                                    if (!down) {
                                        val next = toggleStates[b.id] != true
                                        toggleStates = toggleStates + (b.id to next)
                                        keyTracker.setMouse(btn, next)
                                    }
                                } else keyTracker.setMouse(btn, down)
                            } else {
                                if (b.toggle) {
                                    if (!down) {
                                        val next = toggleStates[b.id] != true
                                        toggleStates = toggleStates + (b.id to next)
                                        keyTracker.setKey(b.keyCode, next)
                                    }
                                } else keyTracker.setKey(b.keyCode, down)
                            }
                        },
                        onSelect = { selectedBtnId = b.id },
                        onDragBy = { dx, dy -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == b.id) it.copy(x = (it.x + dx).coerceIn(0.03f, 0.97f), y = (it.y + dy).coerceIn(0.03f, 0.97f)) else it })) },
                    )
                    else -> SpecialButton(
                        b = b,
                        active = (b.actionArg == "mouseMode" && mouseMode),
                        selected = editMode && selectedBtnId == b.id,
                        editMode = editMode,
                        modifier = Modifier.offset { IntOffset(cx.roundToInt(), cy.roundToInt()) }.size(b.wDp.dp, b.hDp.dp),
                        onClick = {
                            when (b.actionArg) {
                                "chat" -> showChat = true
                                "keyboard" -> showKeyboard = true
                                "mouseMode" -> mouseMode = !mouseMode
                                "panel" -> showPanel = true
                            }
                        },
                        onSelect = { selectedBtnId = b.id },
                        onDragBy = { dx, dy -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == b.id) it.copy(x = (it.x + dx).coerceIn(0.03f, 0.97f), y = (it.y + dy).coerceIn(0.03f, 0.97f)) else it })) },
                    )
                }
            }
        }

        // 编辑模式顶部工具条 + 底部选中项设置栏
        if (editMode) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopCenter)
                    .background(Color(0xDD161B22), RoundedCornerShape(12.dp)).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("布局编辑中（拖动按钮调整位置）", color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Button(onClick = { showAddBtn = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("+ 按键", fontSize = 12.sp) }
                OutlinedButton(onClick = onExitEditMode, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text("完成", fontSize = 12.sp, color = Color.White) }
            }
            val sel = preset.buttons.firstOrNull { it.id == selectedBtnId }
            if (sel != null) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                    color = Color(0xEE1B222B), shape = RoundedCornerShape(14.dp),
                ) {
                    var labelText by remember(sel.id, sel.label) { mutableStateOf(sel.label) }
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = labelText, onValueChange = { v ->
                                labelText = v.take(8)
                                onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == sel.id) it.copy(label = labelText.ifBlank { "键" }) else it }))
                            },
                            modifier = Modifier.width(96.dp), singleLine = true, label = { Text("名称", fontSize = 10.sp) },
                        )
                        Text("宽 ${sel.wDp}", color = Color.White, fontSize = 12.sp)
                        Slider(value = sel.wDp.toFloat(), onValueChange = { v -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == sel.id) it.copy(wDp = v.roundToInt()) else it })) }, valueRange = 36f..150f, modifier = Modifier.width(110.dp))
                        Text("高 ${sel.hDp}", color = Color.White, fontSize = 12.sp)
                        Slider(value = sel.hDp.toFloat(), onValueChange = { v -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == sel.id) it.copy(hDp = v.roundToInt()) else it })) }, valueRange = 32f..150f, modifier = Modifier.width(110.dp))
                        Text("透明度", color = Color.White, fontSize = 12.sp)
                        Slider(value = sel.alpha, onValueChange = { v -> onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == sel.id) it.copy(alpha = v) else it })) }, valueRange = 0.2f..1.0f, modifier = Modifier.width(100.dp))
                        if (sel.kind == "key") {
                            FilterChip(selected = sel.toggle, onClick = { onPresetChange(preset.copy(buttons = preset.buttons.map { if (it.id == sel.id) it.copy(toggle = !sel.toggle) else it })) }, label = { Text("切换键") })
                        }
                        TextButton(onClick = {
                            onPresetChange(preset.copy(buttons = preset.buttons.filterNot { it.id == sel.id && it.kind != "joy" }))
                            selectedBtnId = null
                        }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }

        if (showChat) {
            TextSendDialog(
                title = "发送聊天 / 指令",
                hint = "输入聊天内容，或输入 / 开头的指令",
                onDismiss = { showChat = false },
                onSend = { text ->
                    for (ch in text) sink.char(ch)
                    keyTracker.setKey(GlfwKeys.ENTER, true)
                    keyTracker.setKey(GlfwKeys.ENTER, false)
                    showChat = false
                },
            )
        }
        if (showKeyboard) {
            TextSendDialog(
                title = "键盘输入",
                hint = "使用系统输入法输入文字，按发送键传给游戏",
                onDismiss = { showKeyboard = false },
                onSend = { text ->
                    for (ch in text) sink.char(ch)
                    showKeyboard = false
                },
            )
        }

        if (showAddBtn) {
            AlertDialog(
                onDismissRequest = { showAddBtn = false },
                title = { Text("选择要添加的按键") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        GlfwKeys.PRESETS_FOR_PICKER.forEach { (label, code) ->
                            TextButton(onClick = {
                                val newId = "custom_${System.currentTimeMillis() % 100000}"
                                onPresetChange(preset.copy(buttons = preset.buttons + TouchButton(newId, label.take(4), code, x = 0.5f, y = 0.5f, toggle = code == GlfwKeys.LEFT_SHIFT)))
                                showAddBtn = false
                            }) { Text(label) }
                        }
                        HorizontalDivider()
                        TextButton(onClick = {
                            val newId = "mleft_${System.currentTimeMillis() % 100000}"
                            onPresetChange(preset.copy(buttons = preset.buttons + TouchButton(newId, "左键", kind = "mouse", actionArg = "left", x = 0.5f, y = 0.45f)))
                            showAddBtn = false
                        }) { Text("鼠标左键") }
                        TextButton(onClick = {
                            val newId = "mright_${System.currentTimeMillis() % 100000}"
                            onPresetChange(preset.copy(buttons = preset.buttons + TouchButton(newId, "右键", kind = "mouse", actionArg = "right", x = 0.55f, y = 0.45f)))
                            showAddBtn = false
                        }) { Text("鼠标右键") }
                    }
                },
                confirmButton = { TextButton(onClick = { showAddBtn = false }) { Text("取消") } },
            )
        }

        if (showPanel) {
            AlertDialog(
                onDismissRequest = { showPanel = false },
                title = { Text("游戏内菜单") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("触控方案：${preset.name}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TouchPresets.all().forEach { tp ->
                                FilterChip(selected = tp.id == preset.id, onClick = { onPresetChange(tp) }, label = { Text(tp.name, fontSize = 11.sp) })
                            }
                        }
                        OutlinedButton(onClick = { mouseMode = !mouseMode; showPanel = false }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (mouseMode) "关闭鼠标光标模式" else "开启鼠标光标模式")
                        }
                        if (onToggleLog != null) {
                            OutlinedButton(onClick = { onToggleLog(); showPanel = false }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (showLogState) "隐藏游戏日志浮窗" else "显示游戏日志浮窗")
                            }
                        }
                        OutlinedButton(onClick = {
                            sink.reset()
                            keyTracker.releaseAll()
                            showPanel = false
                        }, modifier = Modifier.fillMaxWidth()) { Text("释放全部卡住的按键") }
                        if (onExitGame != null) {
                            Button(onClick = { showPanel = false; onExitGame() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error), modifier = Modifier.fillMaxWidth()) {
                                Text("结束游戏并返回")
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showPanel = false }) { Text("返回游戏") } },
            )
        }
    }
}

private data class IntSizeCompat(val w: Int, val h: Int)

@Composable
private fun JoystickButton(
    b: TouchButton,
    editMode: Boolean,
    modifier: Modifier,
    onMoveKey: (Int, Boolean) -> Unit,
    onDragBy: (Float, Float) -> Unit,
) {
    var thumb by remember { mutableStateOf(Offset.Zero) }
    val activeKeys = remember { mutableSetOf<Int>() }
    val containerSize = remember { mutableStateOf(IntSizeCompat(1, 1)) }

    Box(
        modifier = modifier
            .onSizeChanged { containerSize.value = IntSizeCompat(it.width, it.height) }
            .alpha(b.alpha)
            .pointerInput(editMode) {
                val parentSize = containerSize.value
                if (editMode) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onDragBy(dragAmount.x / size.width.toFloat(), dragAmount.y / size.height.toFloat())
                    }
                } else {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val radius = (minOf(size.width, size.height) / 2f).coerceAtLeast(10f)
                        fun updateKeys(pos: Offset) {
                            val nx = ((pos.x - cx) / radius).coerceIn(-1f, 1f)
                            val ny = ((pos.y - cy) / radius).coerceIn(-1f, 1f)
                            val len = sqrt(nx * nx + ny * ny)
                            thumb = if (len > 1f) Offset(nx / len * 0.65f, ny / len * 0.65f) else Offset(nx * 0.65f, ny * 0.65f)
                            val dz = 0.30f
                            val next = setOf(
                                GlfwKeys.W to (ny < -dz),
                                GlfwKeys.S to (ny > dz),
                                GlfwKeys.A to (nx < -dz),
                                GlfwKeys.D to (nx > dz),
                            )
                            for ((code, should) in next) {
                                if (should && code !in activeKeys) { activeKeys.add(code); onMoveKey(code, true) }
                                else if (!should && code in activeKeys) { activeKeys.remove(code); onMoveKey(code, false) }
                            }
                        }
                        updateKeys(down.position)
                        val pid = down.id
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == pid } ?: break
                                if (!ch.pressed) break
                                ch.consume()
                                updateKeys(ch.position)
                            }
                        } catch (_: CancellationException) {
                        } finally {
                            activeKeys.toList().forEach { onMoveKey(it, false) }
                            activeKeys.clear()
                            thumb = Offset.Zero
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0x33888888), radius = size.minDimension / 2f, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 6f))
            drawCircle(Color(0x33FFFFFF), radius = size.minDimension * 0.36f, center = center)
            val r = size.minDimension / 2f
            drawCircle(
                Color(0x99C8E6C9),
                radius = size.minDimension * 0.2f,
                center = Offset(center.x + thumb.x * r, center.y + thumb.y * r),
            )
        }
    }
}

@Composable
private fun ActionButton(
    b: TouchButton,
    pressed: Boolean,
    selected: Boolean,
    editMode: Boolean,
    modifier: Modifier,
    onTapDown: (Boolean) -> Unit,
    onSelect: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
) {
    val bgColor = when {
        selected -> Color(0xCC1B5E20)
        pressed -> Color(0xCC2E7D32)
        b.kind == "mouse" && b.actionArg == "right" -> Color(0x662196F3)
        b.kind == "mouse" -> Color(0x66F44336)
        else -> Color(0x66000000)
    }
    Box(
        modifier = modifier
            .alpha(b.alpha.coerceIn(0.45f, 1f))
            .background(bgColor, RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, if (selected) Color(0xFF69F0AE) else Color(0x99FFFFFF), RoundedCornerShape(12.dp))
            .pointerInput(editMode, b.toggle, b.keyCode) {
                if (editMode) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onSelect()
                        var total = 0f
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                val d = ch.positionChange()
                                if (d.getDistance() > 0f) {
                                    total += d.getDistance()
                                    onDragBy(d.x / size.width.toFloat(), d.y / size.height.toFloat())
                                    ch.consume()
                                }
                            }
                        } catch (_: CancellationException) {}
                    }
                } else {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        onTapDown(true)
                        val pid = down.id
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == pid } ?: break
                                if (!ch.pressed) break
                            }
                        } catch (_: CancellationException) {
                        } finally {
                            onTapDown(false)
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (pressed) "✓${b.label}" else b.label,
            color = Color.White,
            fontSize = (minOf(b.wDp, b.hDp) * 0.34f).coerceIn(11f, 20f).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SpecialButton(
    b: TouchButton,
    active: Boolean,
    selected: Boolean,
    editMode: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onSelect: () -> Unit,
    onDragBy: (Float, Float) -> Unit,
) {
    Box(
        modifier = modifier
            .alpha(b.alpha)
            .background(if (active || selected) Color(0xCC2E7D32) else Color(0x55182028), RoundedCornerShape(10.dp))
            .border(1.dp, Color(0x77FFFFFF), RoundedCornerShape(10.dp))
            .pointerInput(editMode) {
                if (editMode) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        onSelect()
                        try {
                            while (true) {
                                val ev = awaitPointerEvent()
                                val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                                if (!ch.pressed) break
                                onDragBy(ch.positionChange().x / size.width.toFloat(), ch.positionChange().y / size.height.toFloat())
                            }
                        } catch (_: CancellationException) {}
                    }
                } else {
                    detectTapGestures(onTap = { onClick() })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(b.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun TextSendDialog(title: String, hint: String, onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Text(hint, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = false, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(enabled = text.isNotBlank(), onClick = { onSend(text) }) { Text("发送") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/**
 * 触控布局预览与编辑器（可在启动器主进程内使用，预览输入只回显到屏幕计数器，不触碰游戏进程）。
 */
@Composable
fun TouchLayoutPreviewDialog(
    initialPresetId: String,
    onDismiss: () -> Unit,
    onSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    val layoutDir = remember { java.io.File(context.filesDir, "touch-layouts").apply { mkdirs() } }
    var preset by remember {
        val customFile = java.io.File(layoutDir, "${initialPresetId}_custom.json")
        val base = if (customFile.isFile) TouchLayoutCodec.loadFromFile(customFile, TouchPresets.byId(initialPresetId)) else TouchPresets.byId(initialPresetId)
        mutableStateOf(base)
    }
    var editMode by remember { mutableStateOf(true) }
    var previewCount by remember { mutableStateOf(0) }
    var importedJson by remember { mutableStateOf("") }
    var showJsonDialog by remember { mutableStateOf(false) }

    val previewSink = remember {
        object : TouchInputSink {
            override fun key(key: Int, down: Boolean) { if (down) previewCount++ }
            override fun mouse(button: Int, down: Boolean) { if (down) previewCount++ }
            override fun cursorPos(x: Float, y: Float) {}
            override fun char(c: Char) { previewCount++ }
            override fun scroll(dx: Double, dy: Double) {}
            override fun reset() {}
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.92f),
            shape = RoundedCornerShape(18.dp),
            color = Color(0xFF141A21),
        ) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("触控方案与布局编辑器", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        TouchLayoutCodec.saveToFile(java.io.File(layoutDir, "${preset.id}_custom.json"), preset)
                        Toast.makeText(context, "已保存「${preset.name}」自定义布局", Toast.LENGTH_SHORT).show()
                        onSaved(preset.id)
                    }) { Text("保存", color = Color(0xFF81C784)) }
                    TextButton(onClick = onDismiss) { Text("关闭", color = Color.White) }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TouchPresets.all()) { tp ->
                        FilterChip(selected = preset.id == tp.id, onClick = {
                            val cf = java.io.File(layoutDir, "${tp.id}_custom.json")
                            preset = if (cf.isFile) TouchLayoutCodec.loadFromFile(cf, tp) else tp
                        }, label = { Text(tp.name) })
                    }
                    item {
                        FilterChip(selected = false, onClick = { showJsonDialog = true }, label = { Text("导入/导出 JSON") })
                    }
                    item {
                        OutlinedButton(onClick = {
                            preset = TouchPresets.byId(preset.id)
                            java.io.File(layoutDir, "${preset.id}_custom.json").delete()
                        }) { Text("恢复默认", color = Color.White, fontSize = 12.sp) }
                    }
                    item {
                        OutlinedButton(onClick = { editMode = !editMode }) { Text(if (editMode) "测试点击" else "继续编辑", color = Color.White, fontSize = 12.sp) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth()
                        .background(Color(0xFF243142), RoundedCornerShape(12.dp)),
                ) {
                    Text(
                        if (editMode) "编辑模式：点选按钮后可改名称、大小、透明度\n若点上方「测试点击」即可亲手试按摇杆和按键（事件计数：$previewCount）"
                        else "测试模式：拖摇杆、点按键试试手感！事件计数：$previewCount",
                        color = Color(0x99FFFFFF), fontSize = 12.sp, modifier = Modifier.align(Alignment.Center), textAlign = TextAlign.Center,
                    )
                    TouchOverlayHost(
                        preset = preset,
                        sensitivity = 1.4f,
                        sink = previewSink,
                        onPresetChange = { preset = it },
                        editMode = editMode,
                        onExitEditMode = { editMode = false },
                    )
                }
            }
        }
    }

    if (showJsonDialog) {
        AlertDialog(
            onDismissRequest = { showJsonDialog = false },
            title = { Text("触控布局 JSON 导入 / 导出") },
            text = {
                Column {
                    OutlinedTextField(value = importedJson, onValueChange = { importedJson = it }, modifier = Modifier.fillMaxWidth().height(150.dp), placeholder = { Text("在此粘贴布局 JSON，或点击下方导出当前布局") })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            importedJson = TouchLayoutCodec.encode(preset)
                        }) { Text("填入当前布局") }
                        OutlinedButton(onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("itsl3-touch-layout", importedJson.ifBlank { TouchLayoutCodec.encode(preset) }))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        }) { Text("复制 JSON") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val p = runCatching { TouchLayoutCodec.decode(importedJson) }.getOrElse {
                        Toast.makeText(context, "JSON 无效：${it.message}", Toast.LENGTH_SHORT).show()
                        null
                    }
                    if (p != null) {
                        preset = p
                        TouchLayoutCodec.saveToFile(java.io.File(layoutDir, "${preset.id}_custom.json"), preset)
                        showJsonDialog = false
                    }
                }) { Text("导入并应用") }
            },
            dismissButton = { TextButton(onClick = { showJsonDialog = false }) { Text("关闭") } },
        )
    }
}
