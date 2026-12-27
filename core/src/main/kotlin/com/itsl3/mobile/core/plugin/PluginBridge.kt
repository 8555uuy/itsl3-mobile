package com.itsl3.mobile.core.plugin

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

@Serializable
data class PluginManifestInfo(
    val id: String,
    val name: String,
    val version: String,
    val minAppVersion: String = "1.0.0",
    val main: String = "main.js",
    val permissions: List<String> = emptyList(),
    val description: String = "",
)

data class PermissionReview(
    val granted: List<String>,
    val rejected: Map<String, String>,
)

/**
 * 手机版插件接口预留层（M2 阶段接入 QuickJS + Compose 声明式渲染）。
 * 协议与电脑版 plugins.json / .itslpack 保持一致，权限在 Android 平台收敛：
 * - 沙箱内文件、UI、实例读取、Mod 启停、网络请求：支持；
 * - 任意子进程 shell、全盘任意文件读写：禁用。
 */
object PluginBridge {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    val allowedPermissions: Set<String> = setOf(
        "instances.read", "game.launch", "account.read", "shell.openUrl", "game.control",
        "instances.open", "mods.read", "mods.manage", "accounts.manage", "ui.declare",
        "network.http", "secrets.use", "files.instanceWrite", "ai.request", "crash.analyze",
    )

    private val rejectedReasons = mapOf(
        "process.manage" to "手机系统禁止插件直接拉起外部进程，游戏进程由系统原生桥托管",
        "files.fullAccess" to "Android 沙箱限制：不允许突破应用私有目录读写全盘文件",
        "launch.hook" to "启动钩子将在 M2 桥接层开放（当前启动链路由原生桥构建）",
        "pages.override" to "手机版导航结构不同，不支持整页替换内置界面",
        "network.listen" to "本地网站监听暂未在手机版开放（避免后台端口常驻）",
    )

    fun parseManifestJson(text: String): PluginManifestInfo {
        val obj = json.parseToJsonElement(text).jsonObject
        val id = obj["id"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
        require(isValidPluginId(id)) { "插件 id 不合法：$id" }
        val name = (obj["name"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: id
        val version = (obj["version"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "0.0.0"
        return PluginManifestInfo(
            id = id,
            name = name,
            version = version,
            minAppVersion = (obj["minAppVersion"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "1.3.0",
            main = (obj["main"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "main.js",
            permissions = (obj["permissions"] as? kotlinx.serialization.json.JsonArray).orEmpty()
                .mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content },
            description = (obj["description"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty(),
        )
    }

    fun readFromItslpack(packFile: File): PluginManifestInfo {
        require(packFile.isFile) { "插件包不存在" }
        ZipInputStream(FileInputStream(packFile).buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val name = entry.name
                val isRootManifest = name == "plugin.json"
                val isSingleSubManifest = name.endsWith("/plugin.json") && name.count { it == '/' } == 1
                if (!entry.isDirectory && (isRootManifest || isSingleSubManifest)) {
                    val text = zin.readBytes().decodeToString()
                    return parseManifestJson(text)
                }
                zin.closeEntry()
            }
        }
        throw IllegalArgumentException("压缩包内未找到 plugin.json")
    }

    fun reviewPermissions(declared: List<String>): PermissionReview {
        val granted = mutableListOf<String>()
        val rejected = LinkedHashMap<String, String>()
        for (p in declared.distinct()) {
            when {
                p in allowedPermissions -> granted += p
                p in rejectedReasons -> rejected[p] = rejectedReasons[p]!!
                else -> rejected[p] = "未知权限 ID，手机端不授予"
            }
        }
        return PermissionReview(granted, rejected)
    }

    fun isCompatible(info: PluginManifestInfo, appVersion: String = "0.1.0"): Boolean {
        val req = info.minAppVersion.split('.').mapNotNull { it.toIntOrNull() }
        val cur = appVersion.split('.').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(req.size, cur.size)) {
            val a = cur.getOrElse(i) { 0 }
            val b = req.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return true
    }

    private fun isValidPluginId(id: String): Boolean =
        id.matches(Regex("^[a-z][a-z0-9-]{0,63}$"))

    // 占位钩子接口：M2 阶段由 JS 引擎实现 ctx.ui 声明式树回调
    interface MobilePluginContext {
        val pluginId: String
        val manifest: PluginManifestInfo
        val grantedPermissions: List<String>
    }
}
