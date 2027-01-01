package com.itsl3.mobile.desktop

import android.content.Context
import com.itsl3.mobile.corebridge.ItsL3Core
import com.itsl3.mobile.runtime.JreRuntimeManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 对齐桌面 VersionRepository：
 * - 原版安装：manifest → version JSON → client jar / libraries / assets 索引与对象
 * - Fabric / Quilt：meta.fabricmc.net / meta.quiltmc.org profile/json 原样写入 versions/<profile.id>
 * - NeoForge：C++ NeoForgeCatalog 选版本与 URL → 下载安装器 → C++ ZipArchive 解 install_profile.json/version.json
 *   → 预下载安装器依赖库 → java -jar installer --installClient <dataRoot>
 * - Forge：promotions_slim.json 选 recommended/latest → 官方安装器走同一 ProcessBuilder 流程
 */
class VersionInstallService(
    private val context: Context,
    private val paths: DesktopPaths,
    private val engine: DownloadEngine,
    private val jreManager: JreRuntimeManager,
) {
    data class InstallOutcome(val versionId: String, val message: String)

    private fun modeParam(sourceMode: String): String = when (sourceMode.lowercase()) {
        "official" -> "official"
        "mirror" -> "mirror"
        else -> "auto"
    }

    suspend fun fetchManifest(sourceMode: String = "auto"): JSONArray {
        val urls = ItsL3Core.downloadManifestCandidates(modeParam(sourceMode)).toList()
        val root = engine.getJson(urls)
        return root.getJSONArray("versions")
    }

    private fun libraryArtifactUrl(lib: JSONObject, relPath: String): String {
        val art = lib.optJSONObject("downloads")?.optJSONObject("artifact")
        val direct = art?.optString("url") ?: ""
        if (direct.isNotEmpty()) return direct
        var base = lib.optString("url").ifEmpty { "https://libraries.minecraft.net/" }
        if (!base.endsWith('/')) base += '/'
        return base + relPath
    }

    private fun versionLibrariesItems(libs: JSONArray, skipDesktopLwjgl: Boolean = true): List<DownloadEngine.Item> {
        val items = mutableListOf<DownloadEngine.Item>()
        for (i in 0 until libs.length()) {
            val lib = libs.optJSONObject(i) ?: continue
            if (!VersionJson.libraryAllowed(lib)) continue
            val name = lib.optString("name")
            if (skipDesktopLwjgl && VersionJson.isSkippedDesktopLwjgl(name)) continue
            val art = lib.optJSONObject("downloads")?.optJSONObject("artifact")
            val rel = art?.optString("path")?.takeIf { it.isNotEmpty() } ?: VersionJson.mavenPath(name)
            if (rel.isEmpty() || !ItsL3Core.zipIsSafeEntryName(rel)) continue
            items.add(
                DownloadEngine.Item(
                    officialUrl = libraryArtifactUrl(lib, rel),
                    dest = File(paths.librariesDir, rel),
                    sha1 = art?.optString("sha1") ?: lib.optString("sha1"),
                    size = art?.optLong("size", lib.optLong("size", 0)) ?: 0L,
                    label = name,
                )
            )
        }
        return items
    }

    private suspend fun installVanillaBase(
        versionId: String,
        sourceMode: String,
        onProgress: (Int, String) -> Unit,
        isCancelled: () -> Boolean,
    ): File {
        val manifest = fetchManifest(sourceMode)
        var entry: JSONObject? = null
        for (i in 0 until manifest.length()) {
            val v = manifest.optJSONObject(i)
            if (v?.optString("id") == versionId) { entry = v; break }
        }
        val url = entry?.optString("url")?.takeIf { it.isNotEmpty() } ?: "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
        val jsonText = if (entry != null) {
            val u = entry.optString("url")
            engine.getString(engine.candidates(u, modeParam(sourceMode)))
        } else {
            // 允许直接传已知版本号：从 piston-meta 兜底搜索
            engine.getString(engine.candidates(url, modeParam(sourceMode)))
        }
        val json = JSONObject(jsonText)
        val realId = json.optString("id").ifEmpty { versionId }
        val verDir = File(paths.versionsDir, realId).apply { mkdirs() }
        File(verDir, "$realId.json").writeText(jsonText)
        val clientDl = json.optJSONObject("downloads")?.optJSONObject("client")
        val items = mutableListOf<DownloadEngine.Item>()
        if (clientDl != null) {
            items.add(DownloadEngine.Item(clientDl.getString("url"), File(verDir, "$realId.jar"), clientDl.optString("sha1"), clientDl.optLong("size"), "客户端 $realId.jar"))
        }
        items.addAll(versionLibrariesItems(json.optJSONArray("libraries") ?: JSONArray()))
        onProgress(5, "正在下载 $realId 核心与依赖库…")
        val r = engine.downloadBatch(items, sourceModeParam(sourceMode), 8, { d, t, label, spd -> onProgress(5 + d * 45 / maxOf(t, 1), "[$d/$t] $label $spd") }, isCancelled)
        if (r.failed.isNotEmpty()) throw IllegalStateException("部分核心文件下载失败：${r.failed.take(3).joinToString("；")}")

        // 资源索引与对象
        val ai = json.optJSONObject("assetIndex") ?: json.optJSONObject("assets")
        val aiObj = when {
            json.optJSONObject("assetIndex") != null -> json.optJSONObject("assetIndex")!!
            else -> null
        }
        if (aiObj != null) {
            val aiId = aiObj.optString("id")
            val aiPath = File(paths.assetsDir, "indexes/$aiId.json")
            if (aiPath.isFile && DownloadEngine.quickMatches(aiPath, aiObj.optString("sha1"), aiObj.optLong("size", 0))) {
                downloadAssetsObjects(aiPath, sourceMode, onProgress, isCancelled)
            } else if (aiObj.optString("url").isNotEmpty()) {
                val res = engine.downloadOne(DownloadEngine.Item(aiObj.getString("url"), aiPath, aiObj.optString("sha1"), aiObj.optLong("size", 0), "资源索引 $aiId"), sourceModeParam(sourceMode))
                if (res.isFailure) throw res.exceptionOrNull() ?: IllegalStateException("资源索引下载失败")
                downloadAssetsObjects(aiPath, sourceMode, onProgress, isCancelled)
            }
        }
        return verDir
    }

    private fun sourceModeParam(s: String) = when (s.lowercase()) {
        "official" -> "official"
        "mirror" -> "mirror"
        else -> "auto"
    }

    private suspend fun downloadAssetsObjects(indexFile: File, sourceMode: String, onProgress: (Int, String) -> Unit, isCancelled: () -> Boolean) {
        val root = JSONObject(indexFile.readText())
        val objects = root.optJSONObject("objects") ?: return
        val items = mutableListOf<DownloadEngine.Item>()
        val keys = objects.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = objects.optJSONObject(key) ?: continue
            val hash = obj.optString("hash")
            if (hash.length < 2) continue
            val rel = "${hash.take(2)}/$hash"
            items.add(DownloadEngine.Item("https://resources.download.minecraft.net/$rel", File(paths.assetsDir, "objects/$rel"), hash, obj.optLong("size"), "资源 ${hash.take(8)}"))
        }
        // 过滤本地已匹配的项后并发下载
        val missing = items.filterNot { DownloadEngine.quickMatches(it.dest, it.sha1, it.size) }
        if (missing.isEmpty()) { onProgress(95, "资源文件已齐全"); return }
        engine.downloadBatch(missing, sourceModeParam(sourceMode), 16, { d, t, _, spd ->
            onProgress(50 + d * 45 / maxOf(t, 1), "资源对象 [$d/$t] $spd")
        }, isCancelled)
    }

    suspend fun installVanilla(versionId: String, sourceMode: String = "auto", onProgress: (Int, String) -> Unit = { _, _ -> }): InstallOutcome {
        onProgress(1, "正在解析 $versionId 版本清单…")
        installVanillaBase(versionId, sourceMode, onProgress, { false })
        onProgress(100, "$versionId 安装完成")
        return InstallOutcome(versionId, "$versionId 安装完成")
    }

    suspend fun listLoaderVersions(kind: String, gameVersion: String): List<String> = engine.let { eng ->
        when (kind) {
            "fabric", "quilt" -> {
                val base = if (kind == "fabric") "https://meta.fabricmc.net/v2/versions/loader/" else "https://meta.quiltmc.org/v3/versions/loader/"
                val arr = org.json.JSONArray(eng.getString(listOf(base + gameVersion)))
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.optJSONObject("loader")?.optString("version")?.takeIf { it.isNotEmpty() }?.let { out.add(it) }
                out
            }
            "neoforge" -> {
                val url = ItsL3Core.neoForgeMetadataUrl(gameVersion)
                val xml = eng.getString(listOf(url, ItsL3Core.downloadMirrorUrl(url)))
                val versions = JSONArray(ItsL3Core.neoForgeParseMetadata(xml))
                (0 until versions.length()).mapNotNull { versions.optString(it) }.reversed()
            }
            "forge" -> {
                val root = eng.getJson(listOf("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"))
                val promos = root.getJSONObject("promos")
                val keys = promos.keys()
                val out = linkedSetOf<String>()
                val rec = promos.optString("$gameVersion-recommended")
                val lat = promos.optString("$gameVersion-latest")
                if (rec.isNotEmpty()) out.add("推荐: $rec")
                if (lat.isNotEmpty()) out.add("最新: $lat")
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.startsWith("$gameVersion-")) promos.optString(k).takeIf { it.isNotEmpty() }?.let { out.add(it) }
                }
                out.toList()
            }
            else -> emptyList()
        }
    }

    suspend fun installLoader(
        gameVersion: String,
        loader: String,
        loaderVersionRaw: String = "",
        sourceMode: String = "auto",
        onProgress: (Int, String) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): InstallOutcome {
        val kind = loader.trim().lowercase()
        require(kind in listOf("fabric", "quilt", "forge", "neoforge")) { "不支持的加载器：$loader" }
        // 与桌面一致：原版未安装时先补齐原版
        if (!paths.versionJsonFile(gameVersion).isFile) {
            onProgress(1, "先安装原版基础 $gameVersion…")
            installVanillaBase(gameVersion, sourceMode, { p, s -> onProgress(p * 15 / 100, s) }, isCancelled)
        }

        return when (kind) {
            "fabric", "quilt" -> installFabricOrQuilt(gameVersion, kind, loaderVersionRaw, sourceMode, onProgress, isCancelled)
            "neoforge" -> installNeoForge(gameVersion, loaderVersionRaw, sourceMode, onProgress, isCancelled)
            else -> installForge(gameVersion, loaderVersionRaw, sourceMode, onProgress, isCancelled)
        }
    }

    private suspend fun installFabricOrQuilt(gameVersion: String, kind: String, requested: String, sourceMode: String, onProgress: (Int, String) -> Unit, isCancelled: () -> Boolean): InstallOutcome {
        val base = if (kind == "fabric") "https://meta.fabricmc.net/v2/versions/loader/" else "https://meta.quiltmc.org/v3/versions/loader/"
        onProgress(20, "正在获取 ${kind} 加载器版本列表…")
        val arr = JSONArray(engine.getString(listOf(base + gameVersion)))
        var chosen = requested
        if (chosen.isEmpty()) {
            for (i in 0 until arr.length()) {
                val loader = arr.optJSONObject(i)?.optJSONObject("loader") ?: continue
                val v = loader.optString("version")
                if (v.isEmpty()) continue
                if (chosen.isEmpty()) chosen = v
                if (loader.optBoolean("stable", false)) { chosen = v; break }
            }
        }
        require(chosen.isNotEmpty()) { "未找到适用于 $gameVersion 的 ${kind} 加载器版本" }
        onProgress(30, "正在获取 ${kind} $chosen 的配置文件…")
        val profileText = engine.getString(listOf("${base}$gameVersion/$chosen/profile/json"))
        val profile = JSONObject(profileText)
        val id = profile.optString("id")
        require(id.isNotEmpty() && profile.optString("inheritsFrom") == gameVersion) { "${kind} 配置与目标游戏版本不匹配" }
        val verDir = File(paths.versionsDir, id).apply { mkdirs() }
        File(verDir, "$id.json").writeText(profileText)

        val items = versionLibrariesItems(profile.optJSONArray("libraries") ?: JSONArray(), skipDesktopLwjgl = true)
        onProgress(35, "正在下载 ${kind} 加载器库…")
        val r = engine.downloadBatch(items, sourceModeParam(sourceMode), 8, { d, t, label, spd -> onProgress(35 + d * 60 / maxOf(t, 1), "[$d/$t] $label $spd") }, isCancelled)
        if (r.failed.isNotEmpty()) throw IllegalStateException("${kind} 依赖库下载失败：${r.failed.take(3).joinToString("；")}")

        // 记录桌面兼容元数据（pack/* 键与桌面一致）
        val ini = IniFile(paths.instanceConfigFile(id))
        ini.put("pack/gameVersion", gameVersion)
        ini.put("pack/loader", kind)
        ini.put("pack/loaderVersion", chosen)
        onProgress(100, "$id 安装完成")
        return InstallOutcome(id, "$id 安装完成（${InstanceRepository(paths).loaderLabel(kind)} $chosen）")
    }

    private suspend fun runInstaller(jreHome: File, installer: File, logPrefix: String, onProgress: (Int, String) -> Unit, isCancelled: () -> Boolean): String {
        onProgress(80, "正在运行安装器（无界面模式）…")
        val javaExe = File(jreHome, "bin/java")
        // 探测 JRE 的 lib 子目录
        val libSub = com.itsl3.mobile.core.launch.LaunchPlanBuilder.detectJavaLibSubdir(jreHome.absolutePath, jreHome.resolve("lib/server/libjvm.so").let { !it.isFile && jreHome.resolve("jre/lib/aarch64/server/libjvm.so").isFile })
        val ldPaths = listOf(File(jreHome, libSub).absolutePath, File(jreHome, "$libSub/server").absolutePath, paths.context.applicationInfo.nativeLibraryDir)

        val pb = ProcessBuilder(javaExe.absolutePath, "-jar", installer.absolutePath, "--installClient", paths.dataRoot.absolutePath)
            .directory(installer.parentFile)
            .redirectErrorStream(true)
        val env = pb.environment()
        env["JAVA_HOME"] = jreHome.absolutePath
        env["LD_LIBRARY_PATH"] = ldPaths.joinToString(":")
        env["ANDROID_DATA"] = "/data"
        env["ANDROID_ROOT"] = "/system"
        env["HOME"] = paths.dataRoot.absolutePath
        env["TMPDIR"] = File(paths.cacheDir, "tmp").apply { mkdirs() }.absolutePath
        paths.launcherProfilesFile

        val proc = pb.start()
        val tailLines = ArrayDeque<String>()
        val readerThread = Thread {
            runCatching {
                proc.inputStream.bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        synchronized(tailLines) {
                            tailLines.addLast(line)
                            if (tailLines.size > 30) tailLines.removeFirst()
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        val deadline = System.currentTimeMillis() + 6 * 60 * 1000L
        var lastMsg = ""
        while (true) {
            if (isCancelled()) {
                proc.destroyForcibly()
                throw IllegalStateException("安装已取消")
            }
            try {
                val code = proc.exitValue()
                readerThread.join(3000)
                val detail = synchronized(tailLines) { tailLines.joinToString("\n") }
                if (code != 0) throw IllegalStateException("${logPrefix}安装器执行失败（退出码 $code）\n$detail")
                return detail
            } catch (_: IllegalThreadStateException) {
                val tail = synchronized(tailLines) { tailLines.lastOrNull() ?: "" }
                if (tail.isNotEmpty() && tail != lastMsg) {
                    lastMsg = tail
                    onProgress(85, "安装器：${tail.take(80)}")
                }
                if (System.currentTimeMillis() > deadline) {
                    proc.destroyForcibly()
                    throw IllegalStateException("${logPrefix}安装器超时未完成")
                }
                kotlinx.coroutines.delay(1500)
            }
        }
    }

    private suspend fun installNeoForge(gameVersion: String, requested: String, sourceMode: String, onProgress: (Int, String) -> Unit, isCancelled: () -> Boolean): InstallOutcome {
        onProgress(20, "正在获取 NeoForge 版本元数据…")
        val metaUrl = ItsL3Core.neoForgeMetadataUrl(gameVersion)
        val xml = engine.getString(ItsL3Core.downloadCandidates(metaUrl, modeParam(sourceMode)).toList().ifEmpty { listOf(metaUrl) })
        val versions = JSONArray(ItsL3Core.neoForgeParseMetadata(xml))
        val verList = (0 until versions.length()).mapNotNull { versions.optString(it) }
        val selected = ItsL3Core.neoForgeSelectVersion(gameVersion, ItsL3Core.neoForgeParseMetadata(xml), requested)
        require(selected.isNotEmpty()) { "未找到适用于 $gameVersion 的 NeoForge 版本${if (requested.isNotEmpty()) " $requested" else ""}" }
        val fileVersion = ItsL3Core.neoForgeInstallerFileVersion(gameVersion, selected)
        val installerUrl = ItsL3Core.neoForgeInstallerUrl(gameVersion, selected)
        val installer = File(paths.cacheDir, "neoforge-$fileVersion-installer.jar")
        val metaDir = File(installer.absolutePath + "-meta").apply { deleteRecursively(); mkdirs() }

        onProgress(25, "正在下载 NeoForge $selected 安装器…")
        val res = engine.downloadOne(DownloadEngine.Item(installerUrl, installer, "", 0, "NeoForge 安装器"), sourceModeParam(sourceMode))
        if (res.isFailure) throw IllegalStateException("NeoForge 安装器下载失败：${res.exceptionOrNull()?.message}")

        // 与桌面一致：用 C++ ZipArchive 解出 install_profile.json 与 version.json
        check(ItsL3Core.zipExtractEntry(installer.absolutePath, "install_profile.json", metaDir.absolutePath)) { "NeoForge 安装器缺少 install_profile.json" }
        check(ItsL3Core.zipExtractEntry(installer.absolutePath, "version.json", metaDir.absolutePath)) { "NeoForge 安装器缺少 version.json" }
        val profileDoc = JSONObject(File(metaDir, "install_profile.json").readText())
        val versionObj = JSONObject(File(metaDir, "version.json").readText())
        val installId = versionObj.optString("id")
        require(installId.isNotEmpty()) { "NeoForge 安装器版本配置异常" }

        val libs = mutableListOf<DownloadEngine.Item>()
        val seen = mutableSetOf<String>()
        val collect = { arr: JSONArray? ->
            if (arr != null) for (i in 0 until arr.length()) {
                val l = arr.optJSONObject(i) ?: continue
                if (!VersionJson.libraryAllowed(l)) continue
                val art = l.optJSONObject("downloads")?.optJSONObject("artifact") ?: continue
                val rel = art.optString("path")
                val url = art.optString("url")
                if (rel.isEmpty() || url.isEmpty() || rel in seen) continue
                if (!ItsL3Core.zipIsSafeEntryName(rel)) continue
                seen.add(rel)
                libs.add(DownloadEngine.Item(url, File(paths.librariesDir, rel), art.optString("sha1"), art.optLong("size", 0), "安装器库 $rel"))
            }
        }
        collect(profileDoc.optJSONArray("libraries"))
        collect(versionObj.optJSONArray("libraries"))
        onProgress(35, "正在预下载 NeoForge 安装器依赖库…")
        val br = engine.downloadBatch(libs, sourceModeParam(sourceMode), 8, { d, t, _, spd -> onProgress(35 + d * 35 / maxOf(libs.size, 1), "安装器库 [$d/$t] $spd") }, isCancelled)
        if (br.failed.isNotEmpty()) onProgress(72, "部分安装器库预下载失败（安装器将自行重试）：${br.failed.size} 项")

        val javaMajor = ItsL3Core.neoForgeRequiredJavaMajor(gameVersion).let { if (it > 0) it else ItsL3Core.javaFeatureForGameVersion(gameVersion) }
        onProgress(75, "准备 Java $javaMajor 运行时…")
        val jreHome = jreManager.ensureJre(javaMajor, { p, s -> onProgress(75 + (p * 5).toInt(), s) })

        runInstaller(jreHome, installer, "NeoForge", onProgress) { isCancelled() }
        val targetJson = paths.versionJsonFile(installId)
        if (!targetJson.isFile) throw IllegalStateException("安装器完成后未找到版本 JSON：$installId")
        val ini = IniFile(paths.instanceConfigFile(installId))
        ini.put("pack/gameVersion", gameVersion)
        ini.put("pack/loader", "neoforge")
        ini.put("pack/loaderVersion", selected)
        metaDir.deleteRecursively()
        onProgress(100, "NeoForge $installId 安装完成")
        return InstallOutcome(installId, "NeoForge $selected 安装完成")
    }

    private suspend fun installForge(gameVersion: String, requested: String, sourceMode: String, onProgress: (Int, String) -> Unit, isCancelled: () -> Boolean): InstallOutcome {
        onProgress(20, "正在获取 Forge 版本列表…")
        val root = engine.getJson(listOf("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"))
        val promos = root.getJSONObject("promos")
        var cleanRequested = requested.removePrefix("推荐: ").removePrefix("最新: ").trim()
        var promo = cleanRequested
        if (promo.isEmpty()) promo = promos.optString("$gameVersion-recommended")
        if (promo.isEmpty()) promo = promos.optString("$gameVersion-latest")
        require(promo.isNotEmpty()) { "未找到适用于 $gameVersion 的 Forge 版本" }

        val fileVersion = "$gameVersion-$promo"
        val expectedId = "$gameVersion-forge-$promo"
        val installer = File(paths.cacheDir, "forge-$fileVersion-installer.jar")
        val official = "https://maven.minecraftforge.net/net/minecraftforge/forge/$fileVersion/forge-$fileVersion-installer.jar"
        onProgress(25, "正在下载 Forge $promo 安装器…")
        val res = engine.downloadOne(DownloadEngine.Item(official, installer, "", 0, "Forge 安装器"), sourceModeParam(sourceMode))
        if (res.isFailure) throw IllegalStateException("Forge 安装器下载失败：${res.exceptionOrNull()?.message}")

        val javaMajor = ItsL3Core.javaFeatureForGameVersion(gameVersion).let { if (it >= 17) it else ItsL3Core.javaFeatureForGameVersion(gameVersion) }
        onProgress(75, "准备 Java $javaMajor 运行时…")
        val jreHome = jreManager.ensureJre(javaMajor, { p, s -> onProgress(75 + (p * 5).toInt(), s) })

        runInstaller(jreHome, installer, "Forge", onProgress) { isCancelled() }
        if (!paths.versionJsonFile(expectedId).isFile) throw IllegalStateException("Forge 安装器未生成版本 JSON：$expectedId")
        val ini = IniFile(paths.instanceConfigFile(expectedId))
        ini.put("pack/gameVersion", gameVersion)
        ini.put("pack/loader", "forge")
        ini.put("pack/loaderVersion", promo)
        installer.delete()
        File(installer.absolutePath + ".log").delete()
        onProgress(100, "Forge $expectedId 安装完成")
        return InstallOutcome(expectedId, "Forge $promo 安装完成")
    }
}
