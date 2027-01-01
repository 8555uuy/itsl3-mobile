package com.itsl3.mobile.desktop

import com.itsl3.mobile.corebridge.ItsL3Core
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class RepairReport(
    val versionId: String,
    val total: Int,
    val repaired: Int,
    val skipped: Int,
    val failed: Int,
    val failures: List<String>,
    val startedAt: Long,
) {
    val ok: Boolean get() = failed == 0
}

/**
 * 与桌面 GameRepair.cpp 一致的文件校验与修复：
 * 客户端 jar、rules 允许的库、资源索引与资源对象 → 缺文件或 SHA-1/大小不符则补下载。
 * 唯一移动端适配：桌面 LWJGL（x86_64 原生库）不在手机下载，LWJGL 使用 APK 内置补丁版。
 */
class GameRepairService(private val paths: DesktopPaths, private val engine: DownloadEngine) {

    private fun modeParam(sourceMode: String) = when (sourceMode.lowercase()) {
        "official" -> "official"
        "mirror" -> "mirror"
        else -> "auto"
    }

    suspend fun repair(versionId: String, sourceMode: String = "auto", onProgress: (Int, String) -> Unit = { _, _ -> }): RepairReport {
        val start = System.currentTimeMillis()
        val resolved = VersionJson.resolve(paths.versionsDir, versionId)
            ?: throw IllegalArgumentException("无法读取版本 JSON：$versionId，请重新安装该版本")
        val jarId = VersionJson.clientJarId(resolved, versionId)
        val jarJsonFile = File(File(paths.versionsDir, jarId), "$jarId.json")
        if (!jarJsonFile.isFile) throw IllegalArgumentException("找不到客户端版本 JSON：$jarId，请重新安装该版本")
        val jarJson = JSONObject(jarJsonFile.readText())

        val seen = mutableSetOf<String>()
        val tasks = mutableListOf<DownloadEngine.Item>()

        val client = jarJson.optJSONObject("downloads")?.optJSONObject("client")
        if (client != null && client.optString("url").isNotEmpty()) {
            val dest = File(File(paths.versionsDir, jarId), "$jarId.jar")
            seen.add(dest.absolutePath)
            tasks.add(DownloadEngine.Item(client.getString("url"), dest, client.optString("sha1"), client.optLong("size"), "客户端 $jarId.jar"))
        }

        val libs = resolved.optJSONArray("libraries") ?: JSONArray()
        for (i in 0 until libs.length()) {
            val lib = libs.optJSONObject(i) ?: continue
            if (!VersionJson.libraryAllowed(lib)) continue
            val name = lib.optString("name")
            if (VersionJson.isSkippedDesktopLwjgl(name)) continue
            val art = lib.optJSONObject("downloads")?.optJSONObject("artifact")
            var rel = art?.optString("path") ?: ""
            if (rel.isEmpty()) rel = VersionJson.mavenPath(name)
            if (rel.isEmpty() || rel in seen || !ItsL3Core.zipIsSafeEntryName(rel)) continue
            seen.add(rel)
            val url = art?.optString("url")?.takeIf { it.isNotEmpty() } ?: run {
                var base = lib.optString("url").ifEmpty { "https://libraries.minecraft.net/" }
                if (!base.endsWith('/')) base += '/'
                base + rel
            }
            tasks.add(DownloadEngine.Item(url, File(paths.librariesDir, rel), art?.optString("sha1") ?: "", art?.optLong("size", 0) ?: 0L, "库 $name"))
        }

        // 资源索引
        val ai = resolved.optJSONObject("assetIndex")
        if (ai != null && ai.optString("id").isNotEmpty()) {
            val aiId = ai.getString("id")
            val idxFile = File(paths.assetsDir, "indexes/$aiId.json")
            val needIndex = !DownloadEngine.quickMatches(idxFile, ai.optString("sha1"), ai.optLong("size", 0))
            if (needIndex && ai.optString("url").isNotEmpty()) {
                tasks.add(DownloadEngine.Item(ai.getString("url"), idxFile, ai.optString("sha1"), ai.optLong("size", 0), "资源索引 $aiId"))
            }
        }

        onProgress(2, "正在校验 ${tasks.size} 个核心/库文件…")
        val coreMissing = tasks.filterNot { DownloadEngine.quickMatches(it.dest, it.sha1, it.size) }
        val totalChecked = tasks.size
        var repaired = 0
        val failures = mutableListOf<String>()

        if (coreMissing.isNotEmpty()) {
            val br = engine.downloadBatch(coreMissing, modeParam(sourceMode), 8, { d, t, label, spd ->
                onProgress(5 + d * 45 / maxOf(t, 1), "修复核心 [$d/$t] $label $spd")
            })
            repaired += br.downloaded
            failures.addAll(br.failed)
        }

        // 确保资源索引就绪后展开资源对象（与桌面 appendAssetObjects 一致）
        var indexFile: File? = null
        if (ai != null && ai.optString("id").isNotEmpty()) {
            val aiId = ai.getString("id")
            val idx = File(paths.assetsDir, "indexes/$aiId.json")
            if (!idx.isFile && ai.optString("url").isNotEmpty()) {
                val r = engine.downloadOne(DownloadEngine.Item(ai.getString("url"), idx, ai.optString("sha1"), ai.optLong("size", 0), "资源索引 $aiId"), modeParam(sourceMode))
                if (r.isFailure) failures.add("资源索引下载失败")
            }
            if (idx.isFile) indexFile = idx
        }

        var assetTotal = 0
        if (indexFile != null) {
            val objRoot = runCatching { JSONObject(indexFile!!.readText()).optJSONObject("objects") }.getOrNull()
            if (objRoot != null) {
                val assetItems = mutableListOf<DownloadEngine.Item>()
                val keys = objRoot.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val obj = objRoot.optJSONObject(k) ?: continue
                    val hash = obj.optString("hash")
                    if (hash.length < 2) continue
                    val rel = "${hash.take(2)}/$hash"
                    assetItems.add(DownloadEngine.Item("https://resources.download.minecraft.net/$rel", File(paths.assetsDir, "objects/$rel"), hash, obj.optLong("size"), "资源 ${hash.take(8)}"))
                }
                assetTotal = assetItems.size
                val missingAssets = assetItems.filterNot { DownloadEngine.quickMatches(it.dest, it.sha1, it.size) }
                if (missingAssets.isNotEmpty()) {
                    val br = engine.downloadBatch(missingAssets, modeParam(sourceMode), 16, { d, t, _, spd ->
                        onProgress(50 + d * 48 / maxOf(t, 1), "补齐资源 [$d/$t] $spd")
                    })
                    repaired += br.downloaded
                    failures.addAll(br.failed.take(50))
                }
            }
        }

        onProgress(100, if (failures.isEmpty()) "检查完成，文件完整" else "检查完成，${failures.size} 个文件修复失败")
        return RepairReport(versionId, totalChecked + assetTotal, repaired, (totalChecked + assetTotal) - repaired - failures.size, failures.size, failures, start)
    }
}
