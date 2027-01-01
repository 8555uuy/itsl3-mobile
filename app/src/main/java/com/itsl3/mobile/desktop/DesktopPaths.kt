package com.itsl3.mobile.desktop

import android.content.Context
import java.io.File

/**
 * 与电脑版 AppPaths 完全一致的数据目录布局：
 * <dataRoot>/versions, libraries, assets, instances/<id>/instance.ini, runtimes, logs, updates,
 * settings.ini, accounts.json, launcher_profiles.json, tools/terracotta
 */
class DesktopPaths(val context: Context) {
    val dataRoot: File = File(context.filesDir, "data").apply { mkdirs() }
    val versionsDir get() = File(dataRoot, "versions").apply { mkdirs() }
    val librariesDir get() = File(dataRoot, "libraries").apply { mkdirs() }
    val assetsDir get() = File(dataRoot, "assets").apply { mkdirs() }
    val instancesDir get() = File(dataRoot, "instances").apply { mkdirs() }
    val runtimesDir get() = File(dataRoot, "runtimes").apply { mkdirs() }
    val logsDir get() = File(dataRoot, "logs").apply { mkdirs() }
    val updatesDir get() = File(dataRoot, "updates").apply { mkdirs() }
    val cacheDir get() = File(dataRoot, "cache").apply { mkdirs() }
    val avatarCacheDir get() = File(cacheDir, "avatars").apply { mkdirs() }
    val toolsDir get() = File(dataRoot, "tools").apply { mkdirs() }
    val settingsFile get() = File(dataRoot, "settings.ini")
    val accountsFile get() = File(dataRoot, "accounts.json")
    val launcherProfilesFile get() = File(dataRoot, "launcher_profiles.json").apply {
        if (!isFile) runCatching { writeText("{\"profiles\":{}}") }
    }

    fun instanceDir(id: String) = File(instancesDir, id)
    fun instanceConfigFile(id: String) = File(instanceDir(id), "instance.ini")
    fun versionDir(id: String) = File(versionsDir, id)
    fun versionJsonFile(id: String) = File(versionDir(id), "$id.json")
    fun versionJarFile(id: String) = File(versionDir(id), "$id.jar")

    /** 桌面 Backend::instanceRunDir 完全一致的规则 */
    fun instanceRunDir(id: String): File {
        val ini = IniFile(instanceConfigFile(id))
        val ext = ini.get("external/runDir").trim()
        if (ext.isNotEmpty()) {
            val extDir = File(ext)
            if (extDir.exists()) return extDir
        }
        return if (ini.getBool("instance/isolated", true)) instanceDir(id) else versionDir(id)
    }

    @Volatile private var migrated = false

    /** 一次性迁移 v0.1.x 手机版早期目录（filesDir/mc）数据到桌面目录结构 */
    @Synchronized
    fun migrateLegacyIfNeeded() {
        if (migrated) return
        migrated = true
        val flag = File(dataRoot, ".migrated-v020")
        if (flag.isFile) return
        val legacyRoot = File(context.filesDir, "mc")
        try {
            // 1. 共享 libraries / assets 若目标为空则迁移
            for (sub in listOf("libraries", "assets", "versions")) {
                val oldD = File(legacyRoot, sub)
                val newD = File(dataRoot, sub)
                if (oldD.isDirectory && oldD.listFiles()?.isNotEmpty() == true) {
                    newD.mkdirs()
                    for (child in oldD.listFiles() ?: emptyArray()) {
                        val target = File(newD, child.name)
                        if (!target.exists()) runCatching { child.copyRecursively(target, overwrite = false) }
                    }
                }
            }
            // 2. 旧实例（instance.json 包装）转换成桌面的 instance.ini，挂到对应 versionId 下
            val legacyInstDir = File(legacyRoot, "instances")
            if (legacyInstDir.isDirectory) {
                for (d in legacyInstDir.listFiles()?.filter { it.isDirectory } ?: emptyList()) {
                    val jsonF = File(d, "instance.json")
                    if (!jsonF.isFile) continue
                    val obj = runCatching { org.json.JSONObject(jsonF.readText()) }.getOrNull() ?: continue
                    val vid = obj.optString("versionId").trim()
                    if (vid.isEmpty()) continue
                    val ini = IniFile(instanceConfigFile(vid))
                    if (ini.get("instance/name").isEmpty()) {
                        val name = obj.optString("name").ifBlank { vid }
                        ini.put("instance/name", name)
                        if (obj.has("ramMb")) ini.put("launch/memoryMb", obj.optInt("ramMb"))
                        if (obj.optString("jvmArgs").isNotEmpty()) ini.put("launch/jvmArgs", obj.optString("jvmArgs"))
                        ini.put("instance/isolated", obj.optBoolean("isolation", true))
                    }
                }
            }
            // 迁移账号
            val oldAcc = File(legacyRoot, "accounts.json")
            if (oldAcc.isFile && !accountsFile.isFile) runCatching { oldAcc.copyTo(accountsFile, overwrite = false) }
            flag.writeText("ok")
        } catch (_: Exception) {
            // 迁移失败不阻塞启动
        }
    }

    fun ensureBaseFiles() {
        launcherProfilesFile
        versionsDir; librariesDir; assetsDir; instancesDir; runtimesDir; logsDir
    }
}
