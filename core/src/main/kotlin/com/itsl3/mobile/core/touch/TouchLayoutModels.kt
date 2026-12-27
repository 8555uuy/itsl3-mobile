package com.itsl3.mobile.core.touch

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

object GlfwKeys {
    const val UNKNOWN = -1
    const val SPACE = 32
    const val APOSTROPHE = 39
    const val COMMA = 44
    const val MINUS = 45
    const val PERIOD = 46
    const val SLASH = 47
    const val ZERO = 48
    const val ONE = 49
    const val TWO = 50
    const val THREE = 51
    const val FOUR = 52
    const val FIVE = 53
    const val SIX = 54
    const val SEVEN = 55
    const val EIGHT = 56
    const val NINE = 57
    const val A = 65
    const val B = 66
    const val C = 67
    const val D = 68
    const val E = 69
    const val F = 70
    const val G = 71
    const val H = 72
    const val I = 73
    const val J = 74
    const val K = 75
    const val L = 76
    const val M = 77
    const val N = 78
    const val O = 79
    const val P = 80
    const val Q = 81
    const val R = 82
    const val S = 83
    const val T = 84
    const val U = 85
    const val V = 86
    const val W = 87
    const val X = 88
    const val Y = 89
    const val Z = 90
    const val ESCAPE = 256
    const val ENTER = 257
    const val TAB = 258
    const val BACKSPACE = 259
    const val F1 = 290
    const val F2 = 291
    const val F3 = 292
    const val F4 = 293
    const val F5 = 294
    const val F11 = 300
    const val UP = 265
    const val DOWN = 264
    const val LEFT = 263
    const val RIGHT = 262
    const val LEFT_SHIFT = 340
    const val LEFT_CONTROL = 341
    const val LEFT_ALT = 342
    const val RIGHT_SHIFT = 344

    val PRESETS_FOR_PICKER: List<Pair<String, Int>> = listOf(
        "W 前进" to W, "A 左移" to A, "S 后退" to S, "D 右移" to D,
        "空格 跳跃" to SPACE, "Shift 潜行" to LEFT_SHIFT, "Ctrl 疾跑" to LEFT_CONTROL,
        "E 背包" to E, "Q 丢弃" to Q, "T 聊天" to T, "F 交互" to F, "1~9 快捷栏" to ONE,
        "Tab 玩家列表" to TAB, "ESC 菜单" to ESCAPE, "F3 调试" to F3, "B 视角切换" to B,
    )
}

@Serializable
data class TouchButton(
    val id: String,
    val label: String,
    val keyCode: Int = 0,
    val kind: String = "key", // key | mouse | special | joy
    val actionArg: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val wDp: Int = 56,
    val hDp: Int = 56,
    val alpha: Float = 0.65f,
    val toggle: Boolean = false,
)

@Serializable
data class TouchPreset(
    val id: String,
    val name: String,
    val description: String = "",
    val buttons: List<TouchButton>,
)

object TouchLayoutCodec {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }

    fun normalize(preset: TouchPreset): TouchPreset {
        val seen = mutableSetOf<String>()
        val clean = preset.buttons.take(80).mapIndexed { idx, b ->
            val safeId = b.id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(32)
                .ifEmpty { "btn_$idx" }.let { base -> if (!seen.add(base)) "${base}_$idx".also { seen.add(it) } else base }
            val kind = when (b.kind) { "key", "mouse", "special", "joy" -> b.kind; else -> "key" }
            b.copy(
                id = safeId,
                label = b.label.take(8).ifBlank { "键" },
                kind = kind,
                actionArg = b.actionArg.take(32),
                x = b.x.coerceIn(0.03f, 0.97f),
                y = b.y.coerceIn(0.03f, 0.97f),
                wDp = b.wDp.coerceIn(36, 180),
                hDp = b.hDp.coerceIn(32, 180),
                alpha = b.alpha.coerceIn(0.2f, 1.0f),
            )
        }
        return preset.copy(name = preset.name.take(32).ifBlank { "自定义" }, buttons = clean)
    }

    fun encode(preset: TouchPreset): String =
        json.encodeToString(TouchPreset.serializer(), normalize(preset))

    fun decode(text: String): TouchPreset {
        require(text.length <= 128 * 1024) { "布局文件过大" }
        val p = runCatching { json.decodeFromString(TouchPreset.serializer(), text) }
            .getOrElse { throw IllegalArgumentException("不是有效的触控布局 JSON") }
        require(p.buttons.isNotEmpty()) { "触控布局不能为空" }
        return normalize(p)
    }

    fun saveToFile(file: File, preset: TouchPreset) {
        file.parentFile?.mkdirs()
        file.writeText(encode(preset))
    }

    fun loadFromFile(file: File, fallback: TouchPreset): TouchPreset {
        if (!file.isFile) return fallback
        return runCatching { decode(file.readText()) }.getOrDefault(fallback)
    }
}

object TouchPresets {
    val DEFAULT_ID = "default"

    fun all(): List<TouchPreset> = listOf(default(), pvp(), minimal(), tablet())

    fun byId(id: String): TouchPreset = all().firstOrNull { it.id == id } ?: default()

    fun default(): TouchPreset = TouchPreset(
        id = "default",
        name = "标准生存",
        description = "虚拟摇杆 + 攻击/放置 + 快捷栏 + 背包聊天",
        buttons = listOf(
            TouchButton("joy", "摇杆", kind = "joy", x = 0.12f, y = 0.70f, wDp = 138, hDp = 138, alpha = 0.5f),
            TouchButton("jump", "跳跃", GlfwKeys.SPACE, x = 0.88f, y = 0.79f, wDp = 66, hDp = 66),
            TouchButton("attack", "攻击", kind = "mouse", actionArg = "left", x = 0.85f, y = 0.57f, wDp = 66, hDp = 66),
            TouchButton("place", "放置", kind = "mouse", actionArg = "right", x = 0.93f, y = 0.63f, wDp = 62, hDp = 62),
            TouchButton("sneak", "潜行", GlfwKeys.LEFT_SHIFT, x = 0.78f, y = 0.83f, wDp = 54, hDp = 50, toggle = true),
            TouchButton("sprint", "疾跑", GlfwKeys.LEFT_CONTROL, x = 0.24f, y = 0.68f, wDp = 52, hDp = 46, toggle = true),
            TouchButton("inv", "背包", GlfwKeys.E, x = 0.72f, y = 0.10f, wDp = 48, hDp = 42, alpha = 0.6f),
            TouchButton("drop", "丢弃", GlfwKeys.Q, x = 0.05f, y = 0.26f, wDp = 46, hDp = 42, alpha = 0.6f),
            TouchButton("chat", "聊天", kind = "special", actionArg = "chat", x = 0.12f, y = 0.10f, wDp = 48, hDp = 42, alpha = 0.6f),
            TouchButton("mousemode", "鼠标", kind = "special", actionArg = "mouseMode", x = 0.88f, y = 0.09f, wDp = 52, hDp = 40, alpha = 0.55f),
            TouchButton("keyboard", "键盘", kind = "special", actionArg = "keyboard", x = 0.78f, y = 0.09f, wDp = 48, hDp = 40, alpha = 0.55f),
            TouchButton("menu", "菜单", kind = "special", actionArg = "panel", x = 0.50f, y = 0.07f, wDp = 52, hDp = 42, alpha = 0.65f),
            TouchButton("slot1", "1", GlfwKeys.ONE, x = 0.35f, y = 0.94f, wDp = 38, hDp = 32, alpha = 0.45f),
            TouchButton("slot2", "2", GlfwKeys.TWO, x = 0.39f, y = 0.94f, wDp = 38, hDp = 32, alpha = 0.45f),
            TouchButton("slot3", "3", GlfwKeys.THREE, x = 0.43f, y = 0.94f, wDp = 38, hDp = 32, alpha = 0.45f),
            TouchButton("slot4", "4", GlfwKeys.FOUR, x = 0.47f, y = 0.94f, wDp = 38, hDp = 32, alpha = 0.45f),
            TouchButton("slot5", "5", GlfwKeys.FIVE, x = 0.51f, y = 0.94f, wDp = 38, hDp = 32, alpha = 0.45f),
        ),
    )

    fun pvp(): TouchPreset = TouchPreset(
        id = "pvp",
        name = "PVP / 跑酷",
        description = "大攻击与放置键、一键疾跑与潜行，精简顶部按键",
        buttons = listOf(
            TouchButton("joy", "摇杆", kind = "joy", x = 0.12f, y = 0.68f, wDp = 150, hDp = 150, alpha = 0.55f),
            TouchButton("sprint", "疾跑", GlfwKeys.LEFT_CONTROL, x = 0.24f, y = 0.58f, wDp = 58, hDp = 50, toggle = true),
            TouchButton("jump", "跳跃", GlfwKeys.SPACE, x = 0.87f, y = 0.82f, wDp = 70, hDp = 70),
            TouchButton("attack", "攻击", kind = "mouse", actionArg = "left", x = 0.82f, y = 0.56f, wDp = 76, hDp = 76, alpha = 0.75f),
            TouchButton("place", "放置", kind = "mouse", actionArg = "right", x = 0.93f, y = 0.64f, wDp = 70, hDp = 70, alpha = 0.75f),
            TouchButton("sneak", "潜行", GlfwKeys.LEFT_SHIFT, x = 0.72f, y = 0.82f, wDp = 58, hDp = 54, toggle = true),
            TouchButton("inv", "背包", GlfwKeys.E, x = 0.90f, y = 0.09f, wDp = 48, hDp = 40),
            TouchButton("chat", "聊天", kind = "special", actionArg = "chat", x = 0.10f, y = 0.09f, wDp = 48, hDp = 40),
            TouchButton("menu", "菜单", kind = "special", actionArg = "panel", x = 0.50f, y = 0.07f, wDp = 52, hDp = 40),
        ),
    )

    fun minimal(): TouchPreset = TouchPreset(
        id = "minimal",
        name = "极简低遮挡",
        description = "只保留核心操作键，适合屏幕较小或追求视野的玩家",
        buttons = listOf(
            TouchButton("joy", "摇杆", kind = "joy", x = 0.11f, y = 0.72f, wDp = 126, hDp = 126, alpha = 0.42f),
            TouchButton("jump", "跳", GlfwKeys.SPACE, x = 0.90f, y = 0.80f, wDp = 60, hDp = 60, alpha = 0.5f),
            TouchButton("attack", "攻", kind = "mouse", actionArg = "left", x = 0.85f, y = 0.62f, wDp = 62, hDp = 62, alpha = 0.5f),
            TouchButton("place", "放", kind = "mouse", actionArg = "right", x = 0.93f, y = 0.63f, wDp = 56, hDp = 56, alpha = 0.5f),
            TouchButton("sneak", "潜", GlfwKeys.LEFT_SHIFT, x = 0.77f, y = 0.82f, wDp = 48, hDp = 46, toggle = true, alpha = 0.5f),
            TouchButton("menu", "菜单", kind = "special", actionArg = "panel", x = 0.50f, y = 0.07f, wDp = 50, hDp = 38, alpha = 0.5f),
        ),
    )

    fun tablet(): TouchPreset = TouchPreset(
        id = "tablet",
        name = "平板大屏",
        description = "按键向两侧外扩，适配 10~13 英寸平板握持",
        buttons = default().buttons.map { b ->
            val nx = when {
                b.x < 0.2f -> b.x * 0.7f
                b.x > 0.7f -> 1f - (1f - b.x) * 0.7f
                else -> b.x
            }.coerceIn(0.04f, 0.96f)
            b.copy(x = nx, wDp = (b.wDp * 1.12f).toInt(), hDp = (b.hDp * 1.12f).toInt())
        },
    )
}
