package com.itsl3.mobile.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class InstanceItem(
    val id: String,
    val name: String,
    val type: String,
    val mainClass: String,
    val inheritsFrom: String,
    val gameVersion: String,
    val loader: String,
    val loaderVersion: String,
    val loaderLabel: String,
    val favorite: Boolean,
    val external: Boolean,
    val externalRunDir: String,
    val isolated: Boolean,
    val memoryMb: Int,
    val javaPath: String,
    val accountId: String,
    val jvmArgs: String,
    val gameArgs: String,
    val gcMode: String,
    val serverAddress: String,
    val width: Int,
    val height: Int,
    val autoCheckFiles: Boolean,
    val touchPresetId: String,
    val lastPlayedAt: Long,
)

/**
 * 桌面「实例即已安装版本 ID」模型：
 * 版本本体位于 versions/<id>，覆盖设置位于 instances/<id>/instance.ini。
 * 列表过滤、命名、收藏排序、加载器推导与桌面 VersionRepository::refreshInstalled + Backend::instanceInfo 一致。
 */
class InstanceRepository(private val paths: DesktopPaths) {

    fun validateId(id: String): Boolean =
        id.isNotBlank() && id.length <= 64 && !id.contains('/') && !id.contains('\\') &&
            id.all { it.code in 32..126 || it.code > 127 } && !id.contains(':') && id !in listOf(".", "..") &&
            id.none { it in "<>\"|?*" }

    fun versionJsonRaw(id: String): JSONObject? = VersionJson.rawJson(paths.versionsDir, id)

    fun versionJsonResolved(id: String): JSONObject? = VersionJson.resolve(paths.versionsDir, id)

    fun loaderVersionFor(instanceId: String, loader: String): String {
        val json = versionJsonRaw(instanceId) ?: return ""
        val libs = json.optJSONArray("libraries") ?: JSONArray()
        for (i in 0 until libs.length()) {
            val name = libs.optJSONObject(i)?.optString("name") ?: continue
            val parts = name.split(':')
            if (parts.size < 3) continue
            when {
                loader == "fabric" && name.startsWith("net.fabricmc:fabric-loader:") -> return parts[2]
                loader == "quilt" && name.startsWith("org.quiltmc:quilt-loader:") -> return parts[2]
                loader == "forge" && name.startsWith("net.minecraftforge:forge:") -> return parts[2].substringBefore('-')
                (loader == "neoforge" && name.startsWith("net.neoforged:neoforge:")) ||
                    (loader == "neoforge" && name.startsWith("net.neoforged:forge:")) -> {
                    val rawV = parts[2]
                    return if (rawV.startsWith(instanceId.gameVersionPrefix())) rawV.substringAfter('-', rawV) else rawV
                }
            }
        }
        return ""
    }

    private fun String.gameVersionPrefix(): String = this

    /** 桌面 Backend::instanceInfo 的 gameVersion / loader 推导规则 */
    fun gameVersionAndLoader(id: String): Pair<String, String> {
        val ini = IniFile(paths.instanceConfigFile(id))
        var gameVersion = ini.get("pack/gameVersion").trim()
        var loader = ini.get("pack/loader").trim().lowercase()
        if (gameVersion.isNotEmpty() && loader.isNotEmpty()) return gameVersion to loader

        var current = id
        var root = id
        var first: JSONObject? = null
        val seen = mutableSetOf<String>()
        for (depth in 0 until 10) {
            if (current.isEmpty() || current in seen) break
            seen.add(current)
            val json = versionJsonRaw(current) ?: break
            if (first == null) first = json
            root = current
            val parent = json.optString("inheritsFrom").trim()
            if (parent.isEmpty()) break
            current = parent
        }
        if (gameVersion.isEmpty()) gameVersion = root
        if (loader.isEmpty()) {
            val idLower = id.lowercase()
            val mainClass = (first?.optString("mainClass") ?: "").lowercase()
            val libs = first?.optJSONArray("libraries")
            var neoLib = false
            if (libs != null) for (i in 0 until libs.length()) {
                val ln = libs.optJSONObject(i)?.optString("name") ?: ""
                if (ln.contains("neoforged", ignoreCase = true)) { neoLib = true; break }
            }
            loader = when {
                "fabric" in idLower || "fabricmc" in mainClass -> "fabric"
                "quilt" in idLower || "quiltmc" in mainClass -> "quilt"
                "neoforge" in idLower || "neoforge" in mainClass || neoLib -> "neoforge"
                "forge" in idLower || "bootstraplauncher" in mainClass -> "forge"
                else -> "vanilla"
            }
        }
        return gameVersion to loader
    }

    fun loaderLabel(loader: String) = when (loader) {
        "fabric" -> "Fabric"
        "quilt" -> "Quilt"
        "forge" -> "Forge"
        "neoforge" -> "NeoForge"
        else -> "原版"
    }

    fun config(id: String): Map<String, Any?> {
        val ini = IniFile(paths.instanceConfigFile(id))
        return mapOf(
            "name" to ini.get("instance/name"),
            "javaPath" to ini.get("launch/javaPath"),
            "memoryMb" to ini.getInt("launch/memoryMb", 0),
            "width" to ini.getInt("launch/width", 0),
            "height" to ini.getInt("launch/height", 0),
            "accountId" to ini.get("launch/accountId"),
            "isolated" to ini.getBool("instance/isolated", true),
            "jvmArgs" to ini.get("launch/jvmArgs"),
            "gameArgs" to ini.get("launch/gameArgs"),
            "gcMode" to ini.get("launch/gcMode", "auto"),
            "serverAddress" to ini.get("launch/serverAddress"),
            "autoCheckFiles" to ini.getBool("launch/autoCheckFiles", true),
            "favorite" to ini.getBool("instance/favorite", false),
            "touchPresetId" to ini.get("instance/touchPresetId", "default"),
        )
    }

    fun saveConfig(id: String, name: String, javaPath: String, memoryMb: Int, accountId: String) {
        val ini = IniFile(paths.instanceConfigFile(id))
        fun putOrRemove(key: String, value: String, keep: Boolean) = if (keep) ini.put(key, value) else ini.remove(key)
        putOrRemove("instance/name", name.trim(), name.trim().isNotEmpty())
        putOrRemove("launch/javaPath", javaPath.trim(), javaPath.trim().isNotEmpty())
        if (memoryMb > 0) ini.put("launch/memoryMb", memoryMb) else ini.remove("launch/memoryMb")
        putOrRemove("launch/accountId", accountId.trim(), accountId.trim().isNotEmpty())
        ini.save()
    }

    fun saveExtras(id: String, values: Map<String, Any?>) {
        val keyMap = mapOf(
            "isolated" to "instance/isolated",
            "jvmArgs" to "launch/jvmArgs",
            "gameArgs" to "launch/gameArgs",
            "gcMode" to "launch/gcMode",
            "serverAddress" to "launch/serverAddress",
            "autoCheckFiles" to "launch/autoCheckFiles",
            "width" to "launch/width",
            "height" to "launch/height",
            "touchPresetId" to "instance/touchPresetId",
        )
        val ini = IniFile(paths.instanceConfigFile(id))
        for ((k, v) in values) {
            val iniKey = keyMap[k] ?: continue
            if (v == null || (v is String && v.isEmpty()) || (k == "gcMode" && v == "auto")) {
                if (k !in listOf("isolated", "autoCheckFiles")) {
                    ini.remove(iniKey)
                    continue
                }
            }
            ini.put(iniKey, if (v is Boolean) v else v.toString().trim())
        }
        ini.save()
    }

    fun toggleFavorite(id: String) {
        val ini = IniFile(paths.instanceConfigFile(id))
        ini.put("instance/favorite", !ini.getBool("instance/favorite", false))
    }

    fun get(id: String): InstanceItem? = list().firstOrNull { it.id == id }

    fun list(): List<InstanceItem> {
        val root = paths.versionsDir
        val dirs = root.listFiles { f -> f.isDirectory } ?: return emptyList()
        val out = mutableListOf<InstanceItem>()
        for (d in dirs) {
            val id = d.name
            val raw = VersionJson.rawJson(paths.versionsDir, id) ?: continue
            val json = VersionJson.resolve(paths.versionsDir, id) ?: continue
            val jarId = VersionJson.clientJarId(json, id)
            val jarExists = { cid: String -> cid.isNotEmpty() && paths.versionJarFile(cid).isFile }
            var launchable = jarExists(jarId)
            if (!launchable) {
                var cur = raw.optString("jar").ifEmpty { raw.optString("inheritsFrom", id) }
                val seen = mutableSetOf<String>()
                while (cur.isNotEmpty() && cur !in seen) {
                    seen.add(cur)
                    if (jarExists(cur)) { launchable = true; break }
                    val parent = versionJsonRaw(cur)
                    cur = parent?.optString("jar")?.ifEmpty { parent.optString("inheritsFrom") } ?: ""
                }
            }
            if (!launchable) continue

            val ini = IniFile(paths.instanceConfigFile(id))
            val customName = ini.get("instance/name").trim()
            val favorite = ini.getBool("instance/favorite", false)
            val extRun = ini.get("external/runDir").trim()
            val (gameVersion, loader) = gameVersionAndLoader(id)
            val loaderVer = if (loader == "vanilla") "" else loaderVersionFor(id, loader)
            val globalRam = IniFile(paths.settingsFile).getInt("launch/memoryMb", 4096)
            out.add(
                InstanceItem(
                    id = id,
                    name = customName.ifEmpty { id },
                    type = raw.optString("type", "release"),
                    mainClass = json.optString("mainClass"),
                    inheritsFrom = raw.optString("inheritsFrom"),
                    gameVersion = gameVersion,
                    loader = loader,
                    loaderVersion = loaderVer,
                    loaderLabel = loaderLabel(loader),
                    favorite = favorite,
                    external = extRun.isNotEmpty(),
                    externalRunDir = extRun,
                    isolated = ini.getBool("instance/isolated", true),
                    memoryMb = ini.getInt("launch/memoryMb", 0).let { if (it > 0) it else globalRam },
                    javaPath = ini.get("launch/javaPath"),
                    accountId = ini.get("launch/accountId"),
                    jvmArgs = ini.get("launch/jvmArgs"),
                    gameArgs = gameVersionArgs(ini.get("launch/gameArgs")),
                    gcMode = ini.get("launch/gcMode", "auto").ifEmpty { "auto" },
                    serverAddress = ini.get("launch/serverAddress"),
                    width = ini.getInt("launch/width", 0),
                    height = ini.getInt("launch/height", 0),
                    autoCheckFiles = ini.getBool("launch/autoCheckFiles", true),
                    touchPresetId = ini.get("instance/touchPresetId", "default"),
                    lastPlayedAt = ini.get("instance/lastPlayed").toLongOrNull() ?: 0L,
                )
            )
        }
        // 桌面只按收藏置顶；手机再加最后启动时间辅助（收藏优先保持不变）
        return out.sortedWith(compareByDescending<InstanceItem> { it.favorite }.thenByDescending { it.lastPlayedAt })
    }

    private fun gameVersionArgs(v: String) = v

    fun touchLastPlayed(id: String) {
        IniFile(paths.instanceConfigFile(id)).put("instance/lastPlayed", System.currentTimeMillis())
    }

    // ---------------- 桌面 InstanceFiles 移植 ----------------

    fun renameInstance(oldId: String, newIdRaw: String): Result<String> = runCatching {
        val newName = newIdRaw.trim()
        require(validateId(newName)) { "实例名称无效（需 1-64 位且不含路径分隔符/特殊符号）" }
        require(newName != oldId) { "新名称与原名相同" }
        val oldVer = File(paths.versionsDir, oldId)
        val newVer = File(paths.versionsDir, newName)
        val newInst = File(paths.instancesDir, newName)
        require(oldVer.isDirectory && File(oldVer, "$oldId.json").isFile) { "找不到版本目录：$oldId" }
        require(!newVer.exists() && !newInst.exists()) { "目标实例名称已存在：$newName" }

        val refs = mutableListOf<Triple<File, String, JSONObject>>()
        for (dir in paths.versionsDir.listFiles()?.filter { it.isDirectory && it.name != oldId } ?: emptyList()) {
            val jf = File(dir, "${dir.name}.json")
            val txt = runCatching { jf.readText() }.getOrNull() ?: continue
            val obj = runCatching { JSONObject(txt) }.getOrNull() ?: continue
            val updated = JSONObject(obj.toString())
            var changed = false
            if (updated.optString("inheritsFrom") == oldId) { updated.put("inheritsFrom", newName); changed = true }
            if (updated.optString("jar") == oldId) { updated.put("jar", newName); changed = true }
            if (changed) refs.add(Triple(jf, txt, updated))
        }
        check(oldVer.renameTo(newVer)) { "无法重命名版本目录：$oldVer" }
        val oldJson = File(newVer, "$oldId.json")
        val newJson = File(newVer, "$newName.json")
        check(oldJson.renameTo(newJson)) { "无法重命名版本 JSON" }
        val oldJar = File(newVer, "$oldId.jar")
        val newJar = File(newVer, "$newName.jar")
        if (oldJar.isFile) oldJar.renameTo(newJar)
        val obj = JSONObject(newJson.readText()).put("id", newName)
        newJson.writeText(obj.toString(2))
        for ((f, _, u) in refs) f.writeText(u.toString(2))
        val oldInst = File(paths.instancesDir, oldId)
        if (oldInst.exists()) oldInst.renameTo(newInst)
        newName
    }

    fun copyInstance(oldId: String): Result<String> = runCatching {
        require(validateId(oldId)) { "实例名称无效" }
        val oldVer = File(paths.versionsDir, oldId)
        require(oldVer.isDirectory && File(oldVer, "$oldId.json").isFile) { "找不到可复制的版本目录" }
        var candidate = ""
        for (i in 1..999) {
            val c = if (i == 1) "$oldId-copy" else "$oldId-copy$i"
            if (validateId(c) && !File(paths.versionsDir, c).exists() && !File(paths.instancesDir, c).exists()) {
                candidate = c; break
            }
        }
        require(candidate.isNotEmpty()) { "无法生成可用的副本名称" }
        val newVer = File(paths.versionsDir, candidate)
        oldVer.copyRecursively(newVer, overwrite = false)
        val oldJson = File(newVer, "$oldId.json")
        val newJson = File(newVer, "$candidate.json")
        oldJson.renameTo(newJson)
        val oldJar = File(newVer, "$oldId.jar")
        if (oldJar.isFile) oldJar.renameTo(File(newVer, "$candidate.jar"))
        newJson.writeText(JSONObject(newJson.readText()).put("id", candidate).toString(2))
        val oldInst = File(paths.instancesDir, oldId)
        val newInst = File(paths.instancesDir, candidate)
        if (oldInst.isDirectory) {
            oldInst.copyRecursively(newInst, overwrite = false)
            val iniF = File(newInst, "instance.ini")
            if (iniF.isFile) {
                val ini = IniFile(iniF)
                ini.remove("instance/name")
                ini.remove("instance/favorite")
            }
        }
        candidate
    }

    /** 复制到指定名称（整合包导入等场景使用，对齐桌面「实例即版本 ID」语义） */
    fun copyInstanceTo(oldId: String, newIdRaw: String): Result<String> = runCatching {
        val newId = newIdRaw.trim()
        require(validateId(oldId) && validateId(newId)) { "实例名称无效" }
        val oldVer = File(paths.versionsDir, oldId)
        require(oldVer.isDirectory && File(oldVer, "$oldId.json").isFile) { "找不到可复制的版本目录" }
        require(!File(paths.versionsDir, newId).exists() && !File(paths.instancesDir, newId).exists()) { "目标名称已存在：$newId" }
        val newVer = File(paths.versionsDir, newId)
        oldVer.copyRecursively(newVer, overwrite = false)
        File(newVer, "$oldId.json").renameTo(File(newVer, "$newId.json"))
        val oldJar = File(newVer, "$oldId.jar")
        if (oldJar.isFile) oldJar.renameTo(File(newVer, "$newId.jar"))
        val newJson = File(newVer, "$newId.json")
        newJson.writeText(JSONObject(newJson.readText()).put("id", newId).toString(2))
        newId
    }

    fun deleteInstance(id: String): Result<Unit> = runCatching {
        require(validateId(id)) { "实例名称无效" }
        val verDir = File(paths.versionsDir, id)
        val instDir = File(paths.instancesDir, id)
        require(verDir.exists() || instDir.exists()) { "实例不存在：$id" }
        if (verDir.exists()) check(verDir.deleteRecursively()) { "无法删除版本目录（文件可能被占用）" }
        if (instDir.exists()) check(instDir.deleteRecursively()) { "无法删除实例目录（文件可能被占用）" }
    }

    /** 桌面「外部引用实例」：记录 external/runDir 指向已有 .minecraft 运行目录 */
    fun addExternalReference(idRaw: String, runDirPath: String, gameVersion: String): Result<String> = runCatching {
        val base = idRaw.trim().ifEmpty { "external-" + gameVersion }
        var id = base
        var n = 2
        while (versionJsonRaw(id) != null || File(paths.instancesDir, id).exists()) { id = "$base-${n++}" }
        val verDir = File(paths.versionsDir, id)
        verDir.mkdirs()
        val json = JSONObject()
            .put("id", id)
            .put("type", "release")
            .put("inheritsFrom", gameVersion)
        // 如果外部版本 JSON 存在，引用外部 versions 目录（保留桌面兼容）
        val externalJson = File(runDirPath, "versions/$gameVersion/$gameVersion.json")
        if (externalJson.isFile) {
            runCatching {
                val ej = JSONObject(externalJson.readText())
                ej.put("id", id)
                File(verDir, "$id.json").writeText(ej.toString(2))
            }
        } else {
            File(verDir, "$id.json").writeText(json.toString(2))
        }
        val ini = IniFile(paths.instanceConfigFile(id))
        ini.put("external/runDir", runDirPath)
        ini.put("instance/isolated", false)
        ini.put("pack/gameVersion", gameVersion)
        id
    }

    /** 扫描外部目录下 versions/<id> 供导入（对齐桌面 scanExternalGames 语义） */
    fun scanExternalVersions(externalRoot: String): List<String> {
        val vDir = File(externalRoot, "versions")
        if (!vDir.isDirectory) return emptyList()
        return vDir.listFiles()?.filter { File(it, "${it.name}.json").isFile }?.map { it.name } ?: emptyList()
    }
}
