package com.itsl3.mobile.desktop

import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupItem(val name: String, val path: String, val size: Long, val created: String)
data class SaveItem(val dirName: String, val name: String, val versionName: String, val lastPlayed: Long, val path: String)
data class ScreenshotItem(val file: String, val path: String, val size: Long, val modified: Long)

data class ExternalVersionInfo(
    val dir: String, val root: String, val id: String, val gameVersion: String,
    val loader: String, val saves: String, val mods: String, val hasJar: Boolean,
)

/**
 * 桌面 Backend.cpp 的实例备份/恢复、.mrpack 与经典 MCBBS zip 导出、5 种格式整合包导入、
 * 外部 .minecraft 扫描导入（引用或拷贝）以及存档（LevelDat）/截图/options.txt 工具。
 * ZIP 压缩/解压全部直接调用 C++ ItsL3Core.zip*，与桌面 ZipArchive 完全一致。
 */
class InstanceExtraService(
    private val paths: DesktopPaths,
    private val repo: InstanceRepository,
    private val installer: VersionInstallService,
    private val engine: DownloadEngine,
) {
    private fun modeParam(s: String) = when (s.lowercase()) { "official" -> "official"; "mirror" -> "mirror"; else -> "auto" }
    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
    private fun isoNow() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
    private fun safeName(s: String) = ContentService.sanitizeFileName(s).take(80)

    fun exportDirPublic(): File =
        (paths.context.getExternalFilesDir("exports") ?: File(paths.dataRoot, "exports")).apply { mkdirs() }

    // ------------------------------------------------------------------
    // 备份与恢复（桌面 stageBackupContent / createInstanceBackup / restoreInstanceBackup）
    // ------------------------------------------------------------------
    private fun backupsRoot(id: String) = File(paths.dataRoot, "backups/$id")

    private fun copyDirFiltered(from: File, to: File, filter: ((File) -> Boolean)? = null) {
        if (!from.isDirectory) return
        from.walkTopDown().forEach { f ->
            if (!f.isFile || (filter != null && !filter(f))) return@forEach
            val rel = f.relativeTo(from).path.replace('\\', '/')
            val dst = File(to, rel)
            dst.parentFile?.mkdirs()
            f.copyTo(dst, overwrite = true)
        }
    }

    private fun stageBackupContent(instanceRoot: File, stageRoot: File): JSONObject {
        val counts = JSONObject()
        for (dirName in listOf("saves", "config", "mods")) {
            val from = File(instanceRoot, dirName)
            if (!from.isDirectory) continue
            val to = File(stageRoot, dirName)
            copyDirFiltered(from, to)
            var n = 0
            from.walkTopDown().forEach { if (it.isFile) n++ }
            counts.put(dirName, n)
        }
        for (fn in listOf("options.txt", "servers.dat", "servers.dat_old")) {
            val f = File(instanceRoot, fn)
            if (f.isFile) f.copyTo(File(stageRoot, fn), overwrite = true)
        }
        return counts
    }

    fun listBackups(id: String): List<BackupItem> {
        val dir = backupsRoot(id)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".zip") } ?: return emptyList()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        return files.sortedByDescending { it.lastModified() }.map {
            BackupItem(it.name, it.absolutePath, it.length(), fmt.format(Date(it.lastModified())))
        }
    }

    suspend fun createBackup(id: String, label: String = ""): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(repo.versionJsonRaw(id) != null) { "实例不存在：$id" }
            val root = backupsRoot(id).apply { mkdirs() }
            val zip = File(root, "${safeName(label.ifBlank { id })}-${stamp()}.zip")
            val stage = File(paths.cacheDir, "backup-stage-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
            try {
                val counts = stageBackupContent(paths.instanceRunDir(id), stage)
                val meta = JSONObject()
                    .put("instance", id)
                    .put("gameVersion", repo.get(id)?.gameVersion ?: "")
                    .put("loader", repo.get(id)?.loader ?: "vanilla")
                    .put("created", isoNow())
                    .put("counts", counts)
                    .put("format", 1)
                File(stage, "backup.json").writeText(meta.toString(2))
                if (!ItsL3Core.zipCompressDirectory(zip.absolutePath, stage.absolutePath)) {
                    throw IllegalStateException("压缩备份失败")
                }
            } finally {
                stage.deleteRecursively()
            }
            zip
        }
    }

    suspend fun restoreBackup(id: String, zipPath: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val zip = File(zipPath)
            require(zip.isFile) { "备份文件不存在" }
            val extract = File(paths.cacheDir, "restore-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
            val safety = File(paths.cacheDir, "restore-safety-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
            try {
                val n = ItsL3Core.zipExtractAll(zip.absolutePath, extract.absolutePath)
                if (n < 0) throw IllegalStateException("备份文件无法读取")
                val metaFile = File(extract, "backup.json")
                if (!metaFile.isFile) throw IllegalStateException("这不是 itsl3 的实例备份（缺少 backup.json）")
                // 恢复前先做安全备份（桌面同名规则）
                createBackup(id, "pre-restore").getOrThrow()
                val instanceRoot = paths.instanceRunDir(id)
                for (dirName in listOf("saves", "config", "mods")) {
                    val src = File(extract, dirName)
                    if (!src.exists()) continue
                    val dst = File(instanceRoot, dirName)
                    if (dst.isDirectory) dst.deleteRecursively()
                    copyDirFiltered(src, dst)
                }
                for (fn in listOf("options.txt", "servers.dat", "servers.dat_old")) {
                    val src = File(extract, fn)
                    if (src.isFile) {
                        val dst = File(instanceRoot, fn)
                        if (dst.exists()) dst.delete()
                        src.copyTo(dst)
                    }
                }
            } finally {
                extract.deleteRecursively()
                safety.deleteRecursively()
            }
        }
    }

    fun deleteBackup(fileName: String): Boolean {
        if (fileName.contains('/') || fileName.contains('\\') || ".." in fileName) return false
        val base = File(fileName).name
        // 只在已知实例备份目录中找同名文件
        val roots = paths.dataRoot.resolve("backups").listFiles() ?: emptyArray()
        for (r in roots) {
            val f = File(r, base)
            if (f.isFile && f.absolutePath.startsWith(backupsRoot(r.name).absolutePath)) {
                if (f.delete()) return true
            }
        }
        return false
    }

    // ------------------------------------------------------------------
    // 导出整合包（桌面 exportModpack：.mrpack 或经典 MCBBS zip）
    // ------------------------------------------------------------------
    data class ExportOptions(
        val format: String = "mrpack", // mrpack / zip
        val options: Boolean = false,
        val mods: Boolean = true,
        val modsDisabled: Boolean = false,
        val config: Boolean = true,
        val saves: Boolean = false,
        val resourcepacks: Boolean = true,
        val shaderpacks: Boolean = true,
        val servers: Boolean = true,
    )

    suspend fun exportModpack(
        id: String,
        packName: String,
        packVersion: String = "1.0.0",
        options: ExportOptions = ExportOptions(),
        onProgress: (Int, String) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        require(packName.isNotBlank()) { "请填写整合包名称" }
        val inst = repo.get(id) ?: throw IllegalStateException("实例不存在")
        val instanceRoot = paths.instanceRunDir(id)
        val outDir = exportDirPublic()
        onProgress(5, "正在收集整合包文件…")

        if (options.format == "zip") {
            val dirs = mutableListOf<Triple<File, String, List<String>>>()
            val files = mutableListOf<Pair<File, String>>()
            if (options.mods) dirs.add(Triple(File(instanceRoot, "mods"), "overrides/mods", listOf(".jar")))
            if (options.modsDisabled) dirs.add(Triple(File(instanceRoot, "mods"), "overrides/mods", listOf(".jar.disabled")))
            if (options.config) dirs.add(Triple(File(instanceRoot, "config"), "overrides/config", emptyList()))
            if (options.saves) dirs.add(Triple(File(instanceRoot, "saves"), "overrides/saves", emptyList()))
            if (options.resourcepacks) dirs.add(Triple(File(instanceRoot, "resourcepacks"), "overrides/resourcepacks", emptyList()))
            if (options.shaderpacks) dirs.add(Triple(File(instanceRoot, "shaderpacks"), "overrides/shaderpacks", emptyList()))
            if (options.options) File(instanceRoot, "options.txt").takeIf { it.isFile }?.let { files.add(it to "overrides/options.txt") }
            if (options.servers) for (fn in listOf("servers.dat", "servers.dat_old")) File(instanceRoot, fn).takeIf { it.isFile }?.let { files.add(it to "overrides/$fn") }

            val addons = JSONArray().put(JSONObject().put("id", "minecraft").put("version", inst.gameVersion))
            if (inst.loader != "vanilla") addons.put(JSONObject().put("id", inst.loader).put("version", repo.loaderVersionFor(id, inst.loader)))
            val packmeta = JSONObject().put("formatVersion", 1).put("launch", JSONObject().put("launchInfo", ""))
                .put("addons", addons).put("files", JSONArray())

            val zipName = safeName(packName) + (if (packVersion.isNotBlank()) "-" + safeName(packVersion) else "") + ".zip"
            val outPath = File(outDir, zipName)
            val stage = File(paths.cacheDir, "pack-stage-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
            try {
                File(stage, "mcbbs.packmeta").writeText(packmeta.toString(2))
                for ((src, rel) in files) {
                    val dst = File(stage, rel); dst.parentFile?.mkdirs(); src.copyTo(dst, overwrite = true)
                }
                for ((from, to, suffixes) in dirs) {
                    if (!from.isDirectory) continue
                    copyDirFiltered(from, File(stage, to)) { f -> suffixes.isEmpty() || suffixes.any { s -> f.name.endsWith(s) && (s != ".jar" || !f.name.endsWith(".jar.disabled")) } }
                }
                onProgress(70, "正在压缩整合包…")
                if (!ItsL3Core.zipCompressDirectory(outPath.absolutePath, stage.absolutePath)) throw IllegalStateException("压缩失败")
            } finally { stage.deleteRecursively() }
            onProgress(100, "导出完成：${outPath.absolutePath}")
            return@withContext outPath
        }

        // .mrpack：桌面规则（sha512 反查 Modrinth 下载 URL；反查不到与 disabled 放 overrides）
        val enabledMods = mutableListOf<File>()
        val overrideMods = mutableListOf<Pair<File, String>>()
        File(instanceRoot, "mods").listFiles { f -> f.isFile }?.sortedBy { it.name }?.forEach { f ->
            if (f.name.endsWith(".jar")) enabledMods.add(f)
            else if (f.name.endsWith(".jar.disabled") && options.modsDisabled) overrideMods.add(f to "overrides/mods/${f.name}")
        }
        onProgress(20, "正在匹配 Modrinth 在线下载链接…")
        val bySha512 = mutableMapOf<String, JSONObject>()
        if (enabledMods.isNotEmpty()) {
            val hashes = JSONArray()
            for (m in enabledMods) hashes.put(shaHex(m, "SHA-512"))
            runCatching {
                val txt = engine.getString(
                    listOf("https://api.modrinth.com/v2/version_files", "https://mod.mcimirror.top/modrinth/v2/version_files"),
                    JSONObject().put("hashes", hashes).put("algorithm", "sha512").toString(),
                )
                val root = JSONObject(txt)
                val keys = root.keys()
                while (keys.hasNext()) { val k = keys.next(); bySha512[k.lowercase()] = root.getJSONObject(k) }
            }
        }
        val indexFiles = JSONArray()
        for (m in enabledMods) {
            val sha512 = shaHex(m, "SHA-512").lowercase()
            val sha1 = DownloadEngine.sha1Of(m).lowercase()
            val ver = bySha512[sha512]
            val farr = ver?.optJSONArray("files") ?: JSONArray()
            var chosen: JSONObject? = null
            for (j in 0 until farr.length()) {
                val f = farr.optJSONObject(j) ?: continue
                if (chosen == null || f.optBoolean("primary")) chosen = f
            }
            val url = chosen?.optString("url").orEmpty()
            if (url.isNotEmpty()) {
                indexFiles.put(
                    JSONObject().put("path", "mods/${m.name}")
                        .put("hashes", JSONObject().put("sha1", sha1).put("sha512", sha512))
                        .put("downloads", JSONArray().put(url))
                        .put("fileSize", m.length())
                        .put("env", JSONObject().put("client", "required").put("server", "required"))
                )
            } else overrideMods.add(m to "overrides/mods/${m.name}")
        }

        val deps = JSONObject().put("minecraft", inst.gameVersion)
        if (inst.loader != "vanilla") {
            val key = if (inst.loader == "fabric") "fabric-loader" else if (inst.loader == "quilt") "quilt-loader" else inst.loader
            deps.put(key, repo.loaderVersionFor(id, inst.loader))
        }
        val index = JSONObject().put("formatVersion", 1).put("game", "minecraft")
            .put("versionId", packVersion.ifBlank { "1.0.0" }).put("name", packName)
            .put("dependencies", deps).put("files", indexFiles)

        val zipName = safeName(packName) + (if (packVersion.isNotBlank()) "-" + safeName(packVersion) else "") + ".mrpack"
        val outPath = File(outDir, zipName)
        val stage = File(paths.cacheDir, "mrpack-stage-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
        try {
            if (options.config) copyDirFiltered(File(instanceRoot, "config"), File(stage, "overrides/config"))
            if (options.saves) copyDirFiltered(File(instanceRoot, "saves"), File(stage, "overrides/saves"))
            if (options.resourcepacks) copyDirFiltered(File(instanceRoot, "resourcepacks"), File(stage, "overrides/resourcepacks"))
            if (options.shaderpacks) copyDirFiltered(File(instanceRoot, "shaderpacks"), File(stage, "overrides/shaderpacks"))
            if (options.options && File(instanceRoot, "options.txt").isFile) File(instanceRoot, "options.txt").copyTo(File(stage, "overrides/options.txt"), true).let { File(stage, "overrides/options.txt").parentFile?.mkdirs() }
            for (fn in if (options.servers) listOf("servers.dat", "servers.dat_old") else emptyList()) {
                val sf = File(instanceRoot, fn)
                if (sf.isFile) { val dst = File(stage, "overrides/$fn"); dst.parentFile?.mkdirs(); sf.copyTo(dst, true) }
            }
            for ((src, rel) in overrideMods) {
                val dst = File(stage, rel); dst.parentFile?.mkdirs(); src.copyTo(dst, true)
            }
            File(stage, "modrinth.index.json").writeText(index.toString(2))
            onProgress(80, "正在打包 .mrpack…")
            if (!ItsL3Core.zipCompressDirectory(outPath.absolutePath, stage.absolutePath)) throw IllegalStateException("压缩失败")
        } finally { stage.deleteRecursively() }
        onProgress(100, "导出完成：${outPath.absolutePath}")
        outPath
    }

    private fun shaHex(file: File, algo: String): String {
        val md = MessageDigest.getInstance(algo)
        file.inputStream().use { ins ->
            val buf = ByteArray(65536)
            while (true) { val n = ins.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------
    // 本地整合包导入（对齐桌面 loadLocalModpackFromZip 的 5 种格式）
    // ------------------------------------------------------------------
    private class PackMeta(
        var displayName: String, var gameVersion: String = "", var loaderKind: String = "vanilla", var loaderVersion: String = "",
        var files: List<JSONObject> = emptyList(), var isCurseForge: Boolean = false,
    )

    suspend fun importModpackZip(zipPath: String, onProgress: (Int, String) -> Unit = { _, _ -> }): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val zip = File(zipPath)
            require(zip.isFile) { "整合包文件不存在" }
            val tmp = File(paths.cacheDir, "pack-import-${System.nanoTime()}").apply { deleteRecursively(); mkdirs() }
            try {
                onProgress(3, "正在解压整合包…")
                if (ItsL3Core.zipExtractAll(zip.absolutePath, tmp.absolutePath) < 0) throw IllegalStateException("无法解压整合包")
                val markers = listOf("modrinth.index.json", "manifest.json", "modpack.json", "mcbbs.packmeta", "mmc-pack.json")
                val root = locateRoot(tmp, markers) ?: throw IllegalStateException("压缩包内未找到支持的整合包描述文件")
                val meta = parsePackMeta(root)
                require(meta.gameVersion.isNotBlank()) { "整合包未声明 Minecraft 版本" }

                onProgress(8, "正在安装原版 ${meta.gameVersion}…")
                installer.installVanilla(meta.gameVersion, "auto") { p, s -> onProgress(8 + p * 15 / 100, s) }

                var baseVersionId = meta.gameVersion
                if (meta.loaderKind in listOf("fabric", "quilt", "forge", "neoforge")) {
                    onProgress(24, "正在安装 ${meta.loaderKind} 加载器…")
                    val out = installer.installLoader(meta.gameVersion, meta.loaderKind, meta.loaderVersion, "auto", onProgress = { p, s ->
                        onProgress(24 + p * 25 / 100, s)
                    })
                    // installer 产物 id 可能写在 instance.ini 或目录，取最新带该加载器的版本
                    val match = repo.list().lastOrNull { it.loader == meta.loaderKind && it.gameVersion == meta.gameVersion && (meta.loaderVersion.isBlank() || it.loaderVersion == meta.loaderVersion.removePrefix("推荐: ").removePrefix("最新: ")) }
                    baseVersionId = match?.id ?: out.versionId
                }

                // 整合包实例以独立版本目录复制，id 取整合包安全名，遵循桌面「实例即版本 ID」
                var packId = safeName(meta.displayName).replace(Regex("\\s+"), "-")
                if (packId.isEmpty()) packId = "pack-" + baseVersionId
                var candidate = packId
                var idx = 2
                while (paths.versionDir(candidate).exists() || paths.instanceDir(candidate).exists()) {
                    candidate = "$packId-$idx"; idx++
                }
                onProgress(50, "正在生成实例 $candidate…")
                val createdId = repo.copyInstanceTo(baseVersionId, candidate).getOrThrow()
                val ini = IniFile(paths.instanceConfigFile(createdId))
                ini.put("instance/name", meta.displayName)
                ini.put("instance/isolated", true)
                ini.put("pack/gameVersion", meta.gameVersion)
                ini.put("pack/loader", meta.loaderKind)
                if (meta.loaderVersion.isNotEmpty()) ini.put("pack/loaderVersion", meta.loaderVersion)

                val runDir = paths.instanceRunDir(createdId).apply { mkdirs() }
                // 下载整合包声明的远程文件
                val dlItems = mutableListOf<Triple<String, File, Long>>()
                for (f in meta.files) {
                    val rel = f.optString("path").trim()
                    if (rel.isEmpty()) continue
                    val safeRel = rel.replace('\\', '/').removePrefix("/")
                    if (".." in safeRel.split('/')) continue
                    val dst = File(runDir, safeRel)
                    if (dst.isFile) continue
                    val urls = mutableListOf<String>()
                    val dls = f.optJSONArray("downloads")
                    if (dls != null) for (j in 0 until dls.length()) urls.add(dls.optString(j))
                    f.optString("url").takeIf { it.isNotEmpty() }?.let { urls.add(it) }
                    if (urls.isEmpty() && f.has("projectID") && f.has("fileID")) {
                        val pid = f.optLong("projectID"); val fid = f.optInt("fileID")
                        val metaJson = runCatching {
                            JSONObject(engine.getString(listOf("https://mod.mcimirror.top/curseforge/v1/mods/$pid/files/$fid")))
                                .optJSONObject("data")
                        }.getOrNull()
                        metaJson?.optString("downloadUrl")?.takeIf { it.isNotEmpty() }?.let { urls.add(it) }
                        if (urls.isEmpty()) {
                            val fname = metaJson?.optString("fileName") ?: dst.name
                            urls.addAll(ItsL3Core.cfFileCandidates(fid, fname).toList())
                        }
                    }
                    if (urls.isNotEmpty()) dlItems.add(Triple(urls.first(), dst, f.optLong("fileSize", 0)))
                    if (urls.size > 1) extraUrlsMap[dst.absolutePath] = urls.drop(1)
                }
                if (dlItems.isNotEmpty()) {
                    onProgress(55, "正在下载整合包文件（0/${dlItems.size}）…")
                    var done = 0
                    for ((u, dst, size) in dlItems) {
                        val extra = extraUrlsMap.remove(dst.absolutePath) ?: emptyList()
                        engine.downloadOne(DownloadEngine.Item(u, dst, "", size, dst.name, extra)).getOrElse { throw IllegalStateException("整合包文件下载失败：${dst.name}") }
                        done++
                        onProgress(55 + done * 30 / dlItems.size, "正在下载整合包文件（$done/${dlItems.size}）…")
                    }
                }

                // 覆盖目录复制（与桌面一致：client-overrides 最后覆盖）
                val overrides = listOf(File(root, "overrides"), File(root, "overrides/overrides"))
                for (ov in overrides) if (ov.isDirectory) copyDirFiltered(ov, runDir)
                val rootMc = File(root, ".minecraft")
                if (rootMc.isDirectory) copyDirFiltered(rootMc, runDir)
                if (meta.loaderKind == "vanilla" && File(root, "mods").isDirectory) copyDirFiltered(File(root, "mods"), File(runDir, "mods"))
                if (File(root, "client-overrides").isDirectory) copyDirFiltered(File(root, "client-overrides"), runDir)
                onProgress(100, "整合包「${meta.displayName}」安装完成")
                createdId
            } finally {
                tmp.deleteRecursively()
            }
        }
    }

    private val extraUrlsMap = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    private fun locateRoot(base: File, markers: List<String>): File? {
        if (markers.any { File(base, it).isFile }) return base
        val queue = ArrayDeque<File>().apply { add(base) }
        var steps = 0
        while (queue.isNotEmpty() && steps++ < 200) {
            val d = queue.removeFirst()
            for (sub in d.listFiles()?.filter { it.isDirectory } ?: emptyList()) {
                if (markers.any { File(sub, it).isFile }) return sub
                queue.add(sub)
            }
        }
        return null
    }

    private fun parsePackMeta(root: File): PackMeta {
        fun readJson(n: String) = File(root, n).takeIf { it.isFile }?.let { runCatching { JSONObject(it.readText()) }.getOrNull() }
        readJson("modrinth.index.json")?.let { idx ->
            val deps = idx.optJSONObject("dependencies") ?: JSONObject()
            var lk = "vanilla"; var lv = ""
            for ((k, v) in listOf("fabric-loader" to "fabric", "quilt-loader" to "quilt", "neoforge" to "neoforge", "forge" to "forge")) {
                if (deps.has(k)) { lk = v; lv = deps.optString(k); break }
            }
            val fa = idx.optJSONArray("files") ?: JSONArray()
            val files = (0 until fa.length()).mapNotNull { fa.optJSONObject(it) }
            return PackMeta(idx.optString("name", root.name), deps.optString("minecraft").trim(), lk, lv, files)
        }
        readJson("manifest.json")?.let { m ->
            val minecraft = m.optJSONObject("minecraft") ?: JSONObject()
            val gv = minecraft.optString("version").trim()
            var lk = "vanilla"; var lv = ""
            val loaders = minecraft.optJSONArray("modLoaders") ?: JSONArray()
            for (i in 0 until loaders.length()) {
                val l = loaders.optJSONObject(i) ?: continue
                if (!l.optBoolean("primary", true)) continue
                val id = l.optString("id")
                when {
                    id.startsWith("fabric-") -> { lk = "fabric"; lv = id.removePrefix("fabric-") }
                    id.startsWith("forge-") -> { lk = "forge"; lv = id.removePrefix("forge-") }
                    id.startsWith("neoforge-") -> { lk = "neoforge"; lv = id.removePrefix("neoforge-") }
                    id.startsWith("quilt-") -> { lk = "quilt"; lv = id.removePrefix("quilt-") }
                }
            }
            val fa = m.optJSONArray("files") ?: JSONArray()
            val files = (0 until fa.length()).mapNotNull { fa.optJSONObject(it) }.map { f ->
                JSONObject(f.toString()).apply {
                    val fname = f.optString("fileName").ifEmpty { "mod_${f.optLong("fileID")}.jar" }
                    put("path", "mods/$fname")
                    put("fileSize", 0)
                }
            }
            return PackMeta(m.optString("name", root.name), gv, lk, lv, files, isCurseForge = true)
        }
        readJson("modpack.json")?.let { j ->
            val gv = j.optString("gameVersion").ifEmpty { j.optString("minecraft") }.trim()
            val l = j.optJSONObject("loader") ?: JSONObject()
            var lk = l.optString("type").lowercase()
            var lv = l.optString("version")
            if (lk.isEmpty()) for (c in listOf("fabric", "quilt", "forge", "neoforge")) if (l.has(c)) { lk = c; lv = l.optString(c) }
            if (lk == "vanilla") lk = ""
            val fa = j.optJSONArray("files") ?: JSONArray()
            val files = (0 until fa.length()).mapNotNull { fa.optJSONObject(it) }
            return PackMeta(j.optString("name", root.name), gv, lk.ifEmpty { "vanilla" }, lv, files)
        }
        readJson("mcbbs.packmeta")?.let { m ->
            var gv = ""; var lk = "vanilla"; var lv = ""
            val ad = m.optJSONArray("addons") ?: JSONArray()
            for (i in 0 until ad.length()) {
                val a = ad.optJSONObject(i) ?: continue
                val id = a.optString("id").lowercase(); val v = a.optString("version")
                if (id == "minecraft") gv = v
                else if (id in listOf("forge", "fabric", "neoforge", "quilt")) { lk = id; lv = v }
            }
            val fa = m.optJSONArray("files") ?: JSONArray()
            val files = (0 until fa.length()).mapNotNull { fa.optJSONObject(it) }.map { f ->
                JSONObject(f.toString()).apply {
                    if (optString("path").isEmpty() && optString("filename").isNotEmpty()) put("path", "mods/${optString("filename")}")
                }
            }
            return PackMeta(root.parentFile?.name ?: root.name, gv, lk, lv, files)
        }
        readJson("mmc-pack.json")?.let { p ->
            var gv = ""; var lk = "vanilla"; var lv = ""
            val comps = p.optJSONArray("components") ?: JSONArray()
            for (i in 0 until comps.length()) {
                val c = comps.optJSONObject(i) ?: continue
                val uid = c.optString("uid"); val id = c.optString("id").lowercase(); val v = c.optString("version")
                if (uid == "net.minecraft" || id == "minecraft") gv = v
                else if (uid == "net.fabricmc.fabric-loader" || id == "fabric") { lk = "fabric"; lv = v }
                else if (uid == "org.quiltmc.quilt-loader" || id == "quilt") { lk = "quilt"; lv = v }
                else if (uid == "net.minecraftforge" || id == "forge") { lk = "forge"; lv = v }
                else if (uid == "net.neoforged" || id == "neoforge") { lk = "neoforge"; lv = v }
            }
            return PackMeta(root.name, gv, lk, lv)
        }
        throw IllegalStateException("不支持的整合包格式")
    }

    // ------------------------------------------------------------------
    // 外部 .minecraft 扫描与导入（桌面 resolveGameRoot / scanExternalGames / importExternalGame）
    // ------------------------------------------------------------------
    fun resolveGameRoot(selectedRaw: String): String {
        val sel = selectedRaw.trim().removePrefix("file://").replace('\\', '/').trimEnd('/')
        if (sel.isEmpty()) return ""
        val candidates = listOf(sel, "$sel/.minecraft", "$sel/minecraft")
        for (c in candidates) if (File(c, "versions").isDirectory) return c
        val selDir = File(sel)
        if (!selDir.isDirectory) return ""
        for (entry in selDir.listFiles { f -> f.isDirectory } ?: emptyArray()) {
            for (c in listOf(entry.absolutePath, "${entry.absolutePath}/.minecraft")) {
                if (File(c, "versions").isDirectory) return c
            }
        }
        return ""
    }

    fun scanExternalGames(gameRootRaw: String): List<ExternalVersionInfo> {
        val root = resolveGameRoot(gameRootRaw)
        if (root.isEmpty()) return emptyList()
        val vDir = File(root, "versions")
        val out = mutableListOf<ExternalVersionInfo>()
        for (entry in vDir.listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()) {
            val dirName = entry.name
            val jf = File(entry, "$dirName.json")
            if (!jf.isFile) continue
            val json = runCatching { JSONObject(jf.readText()) }.getOrNull() ?: continue
            val id = json.optString("id").ifEmpty { dirName }
            val mainClass = json.optString("mainClass")
            val libs = json.optJSONArray("libraries") ?: JSONArray()
            var loader = "vanilla"
            for (i in 0 until libs.length()) {
                val n = libs.optJSONObject(i)?.optString("name").orEmpty()
                if ("fabric-loader" in n) { loader = "fabric"; break }
                if ("forge" in n || "neoforge" in n) { loader = if ("neoforge" in n) "neoforge" else "forge"; break }
                if ("quilt-loader" in n) { loader = "quilt"; break }
            }
            if (loader == "vanilla" && ("fabric" in mainClass.lowercase() || "knot" in mainClass.lowercase())) loader = "fabric"
            if (loader == "vanilla" && "forge" in mainClass.lowercase()) loader = "forge"
            if (loader == "vanilla" && "quilt" in mainClass.lowercase()) loader = "quilt"
            val isolatedSaves = File(entry, "saves").isDirectory
            val sharedSaves = File(root, "saves").isDirectory
            val isolatedMods = File(entry, "mods").isDirectory
            val sharedMods = File(root, "mods").isDirectory
            out.add(
                ExternalVersionInfo(
                    dir = entry.absolutePath, root = root, id = id,
                    gameVersion = json.optString("inheritsFrom").ifEmpty { id },
                    loader = loader,
                    saves = if (isolatedSaves) "本版本目录" else if (sharedSaves) "游戏根目录 saves/" else "",
                    mods = if (isolatedMods) "本版本目录" else if (sharedMods) "游戏根目录 mods/" else "",
                    hasJar = File(entry, "$dirName.jar").isFile,
                )
            )
        }
        return out
    }

    fun importExternalGame(versionDirPath: String, gameRootRaw: String, link: Boolean): Result<String> = runCatching {
        val versionDir = File(versionDirPath)
        require(versionDir.isDirectory) { "版本目录不存在：$versionDirPath" }
        val dirName = versionDir.name
        val jsonFile = File(versionDir, "$dirName.json")
        require(jsonFile.isFile) { "目录里没有版本 JSON：$dirName" }
        val json = JSONObject(jsonFile.readText())
        val id = json.optString("id").ifEmpty { dirName }
        val contentRoot = resolveGameRoot(gameRootRaw)
        require(!paths.versionDir(id).exists()) { "itsl3 中已存在同名版本：$id，请先重命名旧实例" }

        if (link) {
            // 引用模式：建立 versions/<id> 符号链接指向原目录 + instance.ini 写 external/runDir、external/versionSource（桌面键名）
            java.nio.file.Files.createSymbolicLink(paths.versionDir(id).toPath(), versionDir.toPath())
        } else {
            copyDirFiltered(versionDir, paths.versionDir(id))
        }
        // 父版本链一并复制（桌面最多追溯 10 层）
        val versionsRootOfExt = versionDir.parentFile ?: File(versionDirPath)
        var parent = json.optString("inheritsFrom")
        var guard = 0
        while (parent.isNotEmpty() && guard++ < 10) {
            val localP = paths.versionDir(parent)
            val extP = File(versionsRootOfExt, parent)
            if (File(localP, "$parent.json").isFile) break
            if (!File(extP, "$parent.json").isFile) break
            copyDirFiltered(extP, localP)
            parent = runCatching { JSONObject(File(localP, "$parent.json").readText()).optString("inheritsFrom") }.getOrDefault("")
        }

        val ini = IniFile(paths.instanceConfigFile(id))
        if (link) {
            var runDir = contentRoot.ifEmpty { versionDir.absolutePath }
            for (probe in listOf("saves", "mods", "config", "options.txt")) {
                if (File(versionDir, probe).exists()) { runDir = versionDir.absolutePath; break }
            }
            ini.put("external/runDir", runDir)
            ini.put("external/versionSource", versionDir.absolutePath)
            ini.save()
            repo.saveExtras(id, mapOf("instance/name" to id))
            return@runCatching id
        }

        // 拷贝模式：版本隔离内容优先，其次共享目录
        val instDir = paths.instanceDir(id).apply { mkdirs() }
        for (d in listOf("saves", "config", "mods", "resourcepacks", "shaderpacks")) {
            val iso = File(versionDir, d)
            val shared = if (contentRoot.isNotEmpty()) File(contentRoot, d) else File("")
            when {
                iso.exists() -> copyDirFiltered(iso, File(instDir, d))
                shared.exists() -> copyDirFiltered(shared, File(instDir, d))
            }
        }
        for (fn in listOf("options.txt", "servers.dat", "servers.dat_old")) {
            val iso = File(versionDir, fn)
            val shared = if (contentRoot.isNotEmpty()) File(contentRoot, fn) else File("")
            val src = if (iso.isFile) iso else shared
            val dst = File(instDir, fn)
            if (src.isFile && !dst.exists()) src.copyTo(dst)
        }
        ini.put("instance/isolated", true)
        ini.save()
        id
    }

    // ------------------------------------------------------------------
    // 存档（LevelDat）、截图、options.txt（C++ LevelDat + 桌面键值规则）
    // ------------------------------------------------------------------
    fun listSaves(id: String): List<SaveItem> {
        val saves = File(paths.instanceRunDir(id), "saves")
        if (!saves.isDirectory) return emptyList()
        val out = mutableListOf<SaveItem>()
        for (d in saves.listFiles { f -> f.isDirectory && File(f, "level.dat").isFile } ?: emptyArray()) {
            val info = JSONObject(ItsL3Core.levelDatParse(File(d, "level.dat").absolutePath))
            out.add(
                SaveItem(
                    dirName = d.name,
                    name = if (info.optBoolean("valid")) info.optString("levelName").ifEmpty { d.name } else d.name,
                    versionName = info.optString("versionName", ""),
                    lastPlayed = info.optLong("lastTimePlayed", d.lastModified()),
                    path = d.absolutePath,
                )
            )
        }
        return out.sortedByDescending { it.lastPlayed }
    }

    fun deleteSave(id: String, dirName: String): Boolean {
        if (dirName.contains('/') || dirName.contains('\\') || ".." in dirName) return false
        val target = File(File(paths.instanceRunDir(id), "saves"), dirName)
        if (!target.isDirectory || target.canonicalFile.parentFile?.name != "saves") return false
        return target.deleteRecursively()
    }

    fun listScreenshots(id: String): List<ScreenshotItem> {
        val dir = File(paths.instanceRunDir(id), "screenshots")
        val fs = dir.listFiles { f -> f.isFile && f.extension.lowercase() in listOf("png", "jpg", "jpeg") } ?: return emptyList()
        return fs.sortedByDescending { it.lastModified() }.map { ScreenshotItem(it.name, it.absolutePath, it.length(), it.lastModified()) }
    }

    fun readOptions(id: String): Map<String, String> {
        val f = File(paths.instanceRunDir(id), "options.txt")
        if (!f.isFile) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (line in f.readLines()) {
            val i = line.indexOf(':')
            if (i <= 0) continue
            out[line.substring(0, i)] = line.substring(i + 1)
        }
        return out
    }

    fun writeOptions(id: String, values: Map<String, String>) {
        val runDir = paths.instanceRunDir(id).apply { mkdirs() }
        val f = File(runDir, "options.txt")
        val merged = readOptions(id).toMutableMap()
        merged.putAll(values)
        val txt = merged.entries.joinToString("\n") { (k, v) -> "$k:$v" } + "\n"
        val tmp = File(runDir, "options.txt.tmp")
        tmp.writeText(txt)
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
    }

    // ------------------------------------------------------------------
    // ITSL3- 分享码（直接调 C++ InstanceShareCodec，与桌面/跨端逐字节一致）
    // ------------------------------------------------------------------
    fun encodeShareCode(id: String): String {
        val inst = repo.get(id) ?: throw IllegalArgumentException("实例不存在")
        val modDir = File(paths.instanceRunDir(id), "mods")
        val jars = modDir.listFiles { f -> f.isFile && f.name.endsWith(".jar") }?.map { it.name }.orEmpty()
        val n = jars.size
        return ItsL3Core.shareEncode(
            inst.name, inst.gameVersion, inst.loader, inst.loaderVersion, inst.memoryMb,
            inst.jvmArgs, inst.touchPresetId, jars.toTypedArray(), Array(n) { "" }, Array(n) { "" },
        )
    }

    fun decodeShareCode(code: String): JSONObject = JSONObject(ItsL3Core.shareDecode(code.trim()))

    /** 按分享码重建实例：桌面同款规则（版本/加载器重装，Mod 文件名清单供资源页核对） */
    suspend fun createInstanceFromShare(
        code: String,
        onProgress: (Int, String) -> Unit = { _, _ -> },
        onDone: (String, List<String>) -> Unit = { _, _ -> },
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val d = decodeShareCode(code)
            check(d.optBoolean("ok")) { d.optString("error", "分享码格式错误") }
            val name = d.optString("name")
            val mc = d.optString("mc")
            val loader = d.optString("loader")
            val loaderVersion = d.optString("loaderVersion")
            val mods = mutableListOf<String>()
            val arr = d.optJSONArray("mods") ?: JSONArray()
            for (i in 0 until arr.length()) mods.add(arr.optJSONObject(i)?.optString("file").orEmpty())
            onProgress(2, "解析分享码：$name（MC $mc）")
            val out = if (loader in listOf("fabric", "quilt", "forge", "neoforge") && loaderVersion.isNotBlank()) {
                installer.installLoader(mc, loader, loaderVersion, "auto", onProgress = { p, s -> onProgress(5 + p * 85 / 100, s) })
            } else {
                installer.installVanilla(mc, "auto") { p, s -> onProgress(5 + p * 85 / 100, s) }
            }
            val versionId = out.versionId
            val ini = IniFile(paths.instanceConfigFile(versionId))
            if (ini.get("instance/name").isEmpty()) {
                ini.put("instance/name", name.ifBlank { versionId })
                ini.put("launch/memoryMb", d.optInt("ramMb", 3072).coerceIn(1024, 8192))
                ini.put("launch/jvmArgs", d.optString("jvmArgs"))
                ini.put("touch/presetId", d.optString("touch"))
                ini.save()
            }
            onDone(versionId, mods)
            onProgress(100, "实例「${name.ifBlank { versionId }}」已就绪")
            versionId
        }
    }
}
