package com.itsl3.mobile.desktop

import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class ModEntry(
    val file: String,
    val enabled: Boolean,
    val size: Long,
    val modified: Long,
    val name: String,
    val version: String,
    val modId: String,
    val loader: String,
    val description: String,
    val iconFile: String = "",
    val hasUpdate: Boolean = false,
    val updateVersion: String = "",
)

data class ModUpdateInfo(
    val file: String,
    val versionNumber: String,
    val versionType: String,
    val url: String,
    val filename: String,
    val sha1: String,
    val size: Long,
)

/**
 * 对齐桌面 mods/ModMetadata.cpp（TOML/JSON 元数据解析、图标 MD5 缓存、排序规则）与
 * Backend.cpp 的 Mod 启停/删除/批量/本地导入/Modrinth 更新检查与更新（.jar.disabled 约定完全一致）。
 * ZIP 条目读取直接调 C++ ZipArchive（ItsL3Core.zipEntries / zipReadEntry / zipExtractEntry），不另写 ZIP 解析。
 */
class ModService(private val paths: DesktopPaths, private val engine: DownloadEngine) {

    private val iconCacheDir: File get() = File(paths.cacheDir, "modicons").apply { mkdirs() }

    // 每个实例最近一次检查出的更新：instanceId -> (当前文件名 -> ModUpdateInfo)
    private val updatesMap = mutableMapOf<String, MutableMap<String, ModUpdateInfo>>()

    data class ModMeta(
        var name: String = "", var version: String = "", var description: String = "",
        var iconEntry: String = "", var id: String = "", var loader: String = "",
    )

    private fun cleanEntry(e: String) = e.trim().trimStart('/')

    private fun stringFromValue(v: Any?): String = when (v) {
        is String -> v
        is Number, is Boolean -> v.toString()
        is JSONObject -> {
            when {
                v.has("version") -> stringFromValue(v.opt("version"))
                v.optString("zh_cn").isNotEmpty() -> v.optString("zh_cn")
                v.optString("en_us").isNotEmpty() -> v.optString("en_us")
                else -> {
                    val keys = v.keys()
                    var found = ""
                    while (keys.hasNext()) {
                        val s = v.optString(keys.next())
                        if (s.isNotEmpty()) { found = s; break }
                    }
                    found
                }
            }
        }
        else -> ""
    }

    private fun iconFromValue(v: Any?): String = when (v) {
        is String -> v.trim()
        is JSONObject -> {
            var bestSize = -1
            var best = ""
            val keys = v.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val sv = v.opt(k)
                if (sv is String) {
                    val side = k.substringBefore('x').toIntOrNull() ?: 0
                    if (side >= bestSize) { bestSize = side; best = sv }
                }
            }
            best
        }
        else -> ""
    }

    /** 与 ModMetadata.cpp parseTomlBlock 逐行等价的极简 TOML 键值解析 */
    internal fun parseTomlBlock(text: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        var i = 0
        val n = text.length
        while (i < n) {
            while (i < n && (text[i].isWhitespace() || text[i] == ',')) i++
            if (i >= n) break
            if (text[i] == '#') { while (i < n && text[i] != '\n') i++; continue }
            if (text[i] == '[') break
            val keySb = StringBuilder()
            if (text[i] == '"' || text[i] == '\'') {
                val q = text[i++]
                while (i < n && text[i] != q) keySb.append(text[i++])
                if (i < n) i++
            } else {
                while (i < n && !text[i].isWhitespace() && text[i] != '=') keySb.append(text[i++])
            }
            while (i < n && text[i].isWhitespace()) i++
            if (i >= n || text[i] != '=') { i++; continue }
            i++
            while (i < n && text[i].isWhitespace()) i++
            if (i >= n) break
            val value = StringBuilder()
            when {
                text.startsWith("\"\"\"", i) -> {
                    i += 3
                    if (i < n && text[i] == '\n') i++
                    while (i < n && !text.startsWith("\"\"\"", i)) {
                        if (text[i] == '\\' && i + 1 < n) {
                            when (text[i + 1]) { 'n' -> value.append('\n'); 't' -> value.append('\t'); else -> value.append(text[i + 1]) }
                            i += 2
                        } else value.append(text[i++])
                    }
                    if (text.startsWith("\"\"\"", i)) i += 3
                }
                text[i] == '"' -> {
                    i++
                    while (i < n) {
                        val c = text[i]
                        if (c == '"') { i++; break }
                        if (c == '\\' && i + 1 < n) {
                            when (text[i + 1]) {
                                'n' -> value.append('\n'); 't' -> value.append('\t')
                                'r' -> value.append('\r'); else -> value.append(text[i + 1])
                            }
                            i += 2
                        } else value.append(text[i++])
                    }
                }
                text[i] == '\'' -> {
                    i++
                    while (i < n && text[i] != '\'') value.append(text[i++])
                    if (i < n) i++
                }
                else -> {
                    while (i < n && text[i] != '\n' && text[i] != '#') value.append(text[i++])
                }
            }
            val k = keySb.toString().trim()
            if (k.isNotEmpty()) map[k] = value.toString().trim()
            while (i < n && text[i] != '\n') i++
            if (i < n) i++
        }
        return map
    }

    private fun readZipText(jarPath: String, entry: String, entries: List<String>?): String {
        val clean = cleanEntry(entry)
        if (clean.isEmpty()) return ""
        if (entries != null && clean !in entries) return ""
        val bytes = ItsL3Core.zipReadEntry(jarPath, clean, 16 * 1024 * 1024) ?: return ""
        return String(bytes, Charsets.UTF_8)
    }

    fun parseJar(jarPath: String): ModMeta {
        val meta = ModMeta()
        val entries = runCatching { ItsL3Core.zipEntries(jarPath).toList() }.getOrDefault(emptyList())
        if (entries.isEmpty()) return meta
        fun fillJson(obj: JSONObject, nameK: String, verK: String, descK: String, iconK: String, idK: String) {
            meta.name = stringFromValue(obj.opt(nameK))
            meta.version = stringFromValue(obj.opt(verK))
            meta.description = stringFromValue(obj.opt(descK))
            meta.iconEntry = cleanEntry(iconFromValue(obj.opt(iconK)))
            meta.id = stringFromValue(obj.opt(idK))
        }
        if ("quilt.mod.json" in entries) {
            val obj = runCatching { JSONObject(readZipText(jarPath, "quilt.mod.json", entries)) }.getOrNull() ?: return meta
            val ql = obj.optJSONObject("quilt_loader") ?: JSONObject()
            val qm = ql.optJSONObject("metadata") ?: JSONObject()
            meta.loader = "quilt"; meta.id = ql.optString("id")
            meta.name = stringFromValue(ql.opt("name")).ifEmpty { stringFromValue(qm.opt("name")) }
            meta.version = stringFromValue(ql.opt("version"))
            meta.description = stringFromValue(ql.opt("description")).ifEmpty { stringFromValue(qm.opt("description")) }
            meta.iconEntry = cleanEntry(iconFromValue(ql.opt("icon")).ifEmpty { iconFromValue(qm.opt("icon")) })
            return meta
        }
        if ("fabric.mod.json" in entries) {
            val obj = runCatching { JSONObject(readZipText(jarPath, "fabric.mod.json", entries)) }.getOrNull() ?: return meta
            meta.loader = "fabric"
            fillJson(obj, "name", "version", "description", "icon", "id")
            return meta
        }
        val neo = "META-INF/neoforge.mods.toml" in entries
        val forge = !neo && "META-INF/mods.toml" in entries
        if (neo || forge) {
            meta.loader = if (neo) "neoforge" else "forge"
            val raw = readZipText(jarPath, if (neo) "META-INF/neoforge.mods.toml" else "META-INF/mods.toml", entries)
            val m = Regex("(?m)^\\s*\\[\\[mods\\]\\]\\s*$").find(raw)
            val block = if (m != null) {
                val start = m.range.last + 1
                val next = Regex("(?m)^\\s*\\[").find(raw, start)
                raw.substring(start, next?.range?.first ?: raw.length)
            } else raw
            val values = parseTomlBlock(block)
            meta.name = values["displayName"].orEmpty().ifEmpty { values["modId"].orEmpty() }
            meta.id = values["modId"].orEmpty()
            meta.version = values["version"].orEmpty()
            meta.description = values["description"].orEmpty()
            meta.iconEntry = cleanEntry(values["logoFile"].orEmpty())
            if ("${'$'}" in meta.version) {
                val mf = readZipText(jarPath, "META-INF/MANIFEST.MF", entries)
                val impl = Regex("(?m)^Implementation-Version:\\s*(.+?)\\s*$").find(mf)?.groupValues?.get(1)?.trim().orEmpty()
                if (impl.isNotEmpty()) meta.version = impl
            }
            if ("${'$'}" in meta.version) meta.version = ""
            return meta
        }
        if ("mcmod.info" in entries) {
            meta.loader = "legacy"
            val text = readZipText(jarPath, "mcmod.info", entries)
            val arr = runCatching {
                val trimmed = text.trim()
                if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("modList") ?: JSONArray()
            }.getOrDefault(JSONArray())
            if (arr.length() > 0) arr.optJSONObject(0)?.let { fillJson(it, "name", "version", "description", "logoFile", "modid") }
        }
        return meta
    }

    private fun md5Hex(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    suspend fun listMods(instanceId: String): List<ModEntry> = withContext(Dispatchers.IO) {
        val runDir = paths.instanceRunDir(instanceId)
        val modsDir = File(runDir, "mods")
        if (!modsDir.isDirectory) return@withContext emptyList()
        val updates = synchronized(updatesMap) { updatesMap[instanceId]?.toMap().orEmpty() }
        val out = mutableListOf<ModEntry>()
        val files = modsDir.listFiles { f -> f.isFile && (f.name.endsWith(".jar") || f.name.endsWith(".jar.disabled")) } ?: emptyArray()
        for (f in files) {
            val meta = parseJar(f.absolutePath)
            var iconPath = ""
            if (meta.iconEntry.isNotEmpty()) {
                val key = md5Hex(f.absolutePath + "|" + meta.iconEntry)
                val cached = File(iconCacheDir, "$key.png")
                if (!cached.isFile) {
                    val tmp = File(paths.cacheDir, "modicon-tmp/$key").apply { deleteRecursively(); mkdirs() }
                    if (ItsL3Core.zipExtractEntry(f.absolutePath, meta.iconEntry, tmp.absolutePath)) {
                        val extracted = File(tmp, meta.iconEntry)
                        if (extracted.isFile) runCatching { extracted.copyTo(cached, overwrite = true) }
                    }
                    tmp.deleteRecursively()
                }
                if (cached.isFile) iconPath = cached.absolutePath
            }
            val u = updates[f.name]
            out.add(
                ModEntry(
                    file = f.name, enabled = f.name.endsWith(".jar"), size = f.length(), modified = f.lastModified(),
                    name = meta.name.ifEmpty { f.name.removeSuffix(".disabled").removeSuffix(".jar") },
                    version = meta.version, modId = meta.id, loader = meta.loader, description = meta.description,
                    iconFile = iconPath, hasUpdate = u != null, updateVersion = u?.versionNumber.orEmpty(),
                )
            )
        }
        out.sortWith(compareByDescending<ModEntry> { it.hasUpdate }.thenByDescending { it.enabled }.thenBy { it.name.lowercase() })
        out
    }

    private fun validModFileName(fileName: String): String {
        val name = fileName.trim()
        if (name.isEmpty() || name.startsWith(".") || '/' in name || '\\' in name || ".." in name) return ""
        if (!name.endsWith(".jar") && !name.endsWith(".jar.disabled")) return ""
        return name
    }

    private fun resolveToggle(dir: File, input: String, enabled: Boolean): Pair<File?, File> {
        var base = validModFileName(input)
        if (base.isEmpty()) return null to File(dir, input)
        if (base.endsWith(".disabled")) base = base.dropLast(9)
        val desired = if (enabled) base else "$base.disabled"
        val dst = File(dir, desired)
        if (dst.exists()) return null to dst
        for (cand in listOf(input, base, "$base.disabled")) {
            val f = File(dir, cand)
            if (f.exists()) return f to dst
        }
        return null to dst
    }

    fun setModEnabled(instanceId: String, fileName: String, enabled: Boolean): Boolean {
        val dir = File(paths.instanceRunDir(instanceId), "mods")
        val (src, dst) = resolveToggle(dir, fileName, enabled)
        if (src == null) return dst.exists()
        return src.renameTo(dst)
    }

    fun setModsEnabledBatch(instanceId: String, files: List<String>, enabled: Boolean): Int {
        val dir = File(paths.instanceRunDir(instanceId), "mods")
        var ok = 0
        for (raw in files) {
            val (src, dst) = resolveToggle(dir, raw, enabled)
            if (src == null) { if (dst.exists()) ok++; continue }
            if (src.renameTo(dst)) ok++
        }
        return ok
    }

    fun deleteMod(instanceId: String, fileName: String): Boolean {
        val name = validModFileName(fileName)
        if (name.isEmpty()) return false
        val ok = File(File(paths.instanceRunDir(instanceId), "mods"), name).delete()
        if (ok) synchronized(updatesMap) { updatesMap[instanceId]?.remove(name) }
        return ok
    }

    fun deleteModsBatch(instanceId: String, files: List<String>): Int = files.count { deleteMod(instanceId, it) }

    fun installLocalModFiles(instanceId: String, sourcePaths: List<String>): Int {
        val modsDir = File(paths.instanceRunDir(instanceId), "mods").apply { mkdirs() }
        var installed = 0
        for (raw in sourcePaths) {
            val path = raw.removePrefix("file://")
            val src = File(path)
            if (!src.isFile || !src.name.lowercase().endsWith(".jar")) continue
            val dst = File(modsDir, src.name)
            if (src.absolutePath == dst.absolutePath) continue
            if (dst.exists()) dst.delete()
            if (runCatching { src.copyTo(dst, overwrite = true); true }.getOrDefault(false)) installed++
        }
        return installed
    }

    /** 桌面 Backend::checkModUpdates：POST Modrinth /v2/version_files/update，sha1 比对 */
    suspend fun checkModUpdates(instanceId: String, gameVersion: String, loader: String, sourceMode: String = "auto"): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val modsDir = File(paths.instanceRunDir(instanceId), "mods")
        val files = modsDir.listFiles { f -> f.isFile && f.name.endsWith(".jar") }?.sortedBy { it.name } ?: emptyList()
        if (files.isEmpty()) return@withContext (0 to 0)
        val hashToFile = linkedMapOf<String, String>()
        val hashes = JSONArray()
        for (f in files) {
            val sha1 = DownloadEngine.sha1Of(f).lowercase()
            if (sha1.isNotEmpty()) { hashToFile[sha1] = f.name; hashes.put(sha1) }
        }
        val body = JSONObject().put("query_index", "sha1").put("hashes", hashes)
        if (gameVersion.isNotBlank()) body.put("game_versions", JSONArray().put(gameVersion))
        if (loader.isNotEmpty() && loader != "vanilla") body.put("loaders", JSONArray(listOf("fabric", "forge", "neoforge", "quilt")))

        // POST 不走 CDN 缓存镜像，官方优先、MCIM 兜底
        val txt = engine.getString(listOf("https://api.modrinth.com/v2/version_files/update", "https://mod.mcimirror.top/modrinth/v2/version_files/update"), body.toString())
        val root = JSONObject(txt)
        val byFile = mutableMapOf<String, ModUpdateInfo>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val k = keys.next().lowercase()
            val localFile = hashToFile[k] ?: continue
            val ver = root.optJSONObject(k) ?: continue
            var alreadyLatest = false
            var chosen: JSONObject? = null
            val farr = ver.optJSONArray("files") ?: JSONArray()
            for (j in 0 until farr.length()) {
                val f = farr.optJSONObject(j) ?: continue
                val fsha = f.optJSONObject("hashes")?.optString("sha1").orEmpty().lowercase()
                if (fsha == k) alreadyLatest = true
                if (chosen == null || f.optBoolean("primary")) chosen = f
            }
            if (alreadyLatest || chosen == null) continue
            val url = chosen.optString("url")
            if (url.isNotEmpty()) {
                byFile[localFile] = ModUpdateInfo(
                    file = localFile, versionNumber = ver.optString("version_number"), versionType = ver.optString("version_type"),
                    url = url, filename = chosen.optString("filename"),
                    sha1 = chosen.optJSONObject("hashes")?.optString("sha1").orEmpty().lowercase(),
                    size = chosen.optLong("size"),
                )
            }
        }
        synchronized(updatesMap) { updatesMap[instanceId] = byFile.toMutableMap() }
        byFile.size to files.size
    }

    /** 桌面 updateInstanceMods：下载新文件成功后删除旧文件（文件名不同才删） */
    suspend fun updateMods(instanceId: String, files: List<String> = emptyList(), sourceMode: String = "auto"): Pair<Int, Int> {
        val modsDir = File(paths.instanceRunDir(instanceId), "mods")
        val todo = synchronized(updatesMap) {
            val all = updatesMap[instanceId] ?: return@synchronized emptyList()
            all.values.filter { files.isEmpty() || it.file in files }.toList()
        }
        if (todo.isEmpty()) return 0 to 0
        var ok = 0
        var fail = 0
        for (upd in todo) {
            val cleanNew = ContentService.sanitizeFileName(upd.filename)
            val newName = if (cleanNew.lowercase().endsWith(".jar")) cleanNew else upd.file
            val target = File(modsDir, newName)
            val urls = ItsL3Core.downloadCandidates(upd.url, modeParam(sourceMode)).toList() + listOf(upd.url)
            val r = engine.downloadOne(DownloadEngine.Item(urls.first(), target, upd.sha1, upd.size, newName, urls.drop(1)), sourceMode)
            if (r.isSuccess) {
                if (upd.file != newName) File(modsDir, upd.file).delete()
                synchronized(updatesMap) { updatesMap[instanceId]?.remove(upd.file) }
                ok++
            } else fail++
        }
        return ok to fail
    }

    private fun modeParam(s: String) = when (s.lowercase()) { "official" -> "official"; "mirror" -> "mirror"; else -> "auto" }
}
