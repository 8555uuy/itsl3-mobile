package com.itsl3.mobile.core.download

import com.itsl3.mobile.core.mojang.Artifact
import com.itsl3.mobile.core.mojang.VersionManifest
import com.itsl3.mobile.core.mojang.VersionManifestEntry
import com.itsl3.mobile.core.mojang.VersionSpec
import com.itsl3.mobile.core.mojang.VersionSpecParser
import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import com.itsl3.mobile.core.rules.RuleEvaluator
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class DownloadException(message: String) : Exception(message)

data class DownloadProgress(
    val stage: String,
    val completedTasks: Int,
    val totalTasks: Int,
    val downloadedBytes: Long = 0L,
)

class MinecraftDownloader(
    val rootDir: File,
    private val transport: HttpTransport,
    var sourceMode: DownloadSourceMode = DownloadSourceMode.BMCLAPI,
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun fetchManifest(): VersionManifest {
        val candidates = listOf(
            DownloadMirrors.manifestUrl(sourceMode),
            DownloadMirrors.manifestUrl(
                if (sourceMode == DownloadSourceMode.BMCLAPI) DownloadSourceMode.OFFICIAL else DownloadSourceMode.BMCLAPI,
            ),
        ).distinct()
        var lastErr: Exception? = null
        for (u in candidates) {
            try {
                val resp = transport.execute(HttpRequest(url = u))
                if (resp.isSuccess) return VersionSpecParser.parseManifest(resp.text())
                lastErr = DownloadException("版本清单请求失败（HTTP ${resp.code}）")
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw DownloadException("无法获取 MC 版本清单：${lastErr?.message ?: "网络不可用"}")
    }

    suspend fun loadAndResolveSpec(entry: VersionManifestEntry): VersionSpec {
        val rootObj = fetchVersionJson(entry.id, entry.url, entry.sha1)
        return resolveSpecRecursive(entry.id, rootObj, emptyList())
    }

    /** 直接使用（如 Fabric profile）JSON 构建安装描述，不重复下载 profile JSON。 */
    suspend fun resolveSpecFromJson(versionId: String, profileJson: JsonObject): VersionSpec {
        val obj = JsonObject(profileJson + mapOf("id" to JsonPrimitive(versionId)))
        // 落盘缓存，离线启动时可直接读取本地版本 JSON 还原合并后的描述
        val cacheFile = File(rootDir, "versions/$versionId/$versionId.json")
        runCatching { cacheFile.parentFile?.mkdirs(); cacheFile.writeText(obj.toString()) }
        return resolveSpecRecursive(versionId, obj, emptyList())
    }

    suspend fun loadCachedSpec(versionId: String): VersionSpec? {
        val file = File(rootDir, "versions/$versionId/$versionId.json")
        if (!file.isFile) return null
        val obj = runCatching { json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return null
        return resolveSpecRecursive(versionId, obj, emptyList())
    }

    private suspend fun resolveSpecRecursive(id: String, obj: JsonObject, chain: List<String>): VersionSpec {
        if (id in chain) throw DownloadException("版本继承出现循环：${(chain + id).joinToString(" -> ")}")
        val parsed = VersionSpecParser.parse(obj)
        val parentId = parsed.inheritsFrom ?: return parsed
        val parentFile = File(rootDir, "versions/$parentId/$parentId.json")
        val parentObj = if (parentFile.isFile) {
            runCatching { json.parseToJsonElement(parentFile.readText()).jsonObject }.getOrNull()
        } else null
        val resolvedParentObj = parentObj ?: fetchParentJson(parentId)
        val parentSpec = resolveSpecRecursive(parentId, resolvedParentObj, chain + id)
        val childSpec = parsed.copy(minecraftVersion = parentSpec.minecraftVersion)
        return VersionSpecParser.mergeInherited(parentSpec, childSpec).copy(
            mainClass = if (parsed.mainClass.isBlank()) parentSpec.mainClass else parsed.mainClass,
        )
    }

    private suspend fun fetchParentJson(parentId: String): JsonObject {
        val local = File(rootDir, "versions/$parentId/$parentId.json")
        if (local.isFile) {
            val obj = runCatching { json.parseToJsonElement(local.readText()).jsonObject }.getOrNull()
            if (obj != null) return obj
        }
        // 清单兜底通过版本 URL 列表或标准目录结构；调用方通常已缓存父版本 JSON
        val manifest = fetchManifest()
        val entry = manifest.versions.firstOrNull { it.id == parentId }
            ?: throw DownloadException("找不到父版本 $parentId 的元数据")
        return fetchVersionJson(parentId, entry.url, entry.sha1)
    }

    private suspend fun fetchVersionJson(id: String, url: String, sha1: String): JsonObject {
        val file = File(rootDir, "versions/$id/$id.json")
        if (file.isFile && (sha1.isBlank() || sha1Hex(file) == sha1)) {
            runCatching { return json.parseToJsonElement(file.readText()).jsonObject }
        }
        val text = fetchTextWithFallback(url)
        json.parseToJsonElement(text)
        file.parentFile?.mkdirs()
        file.writeText(text)
        return json.parseToJsonElement(text).jsonObject
    }

    suspend fun installVersion(
        versionId: String,
        profileJson: JsonObject,
        manifestEntryForParent: VersionManifestEntry? = null,
        onProgress: (DownloadProgress) -> Unit = {},
    ): VersionSpec {
        // 若 profile 依赖父版本，先确保父 JSON 已写入本地缓存，供继承合并使用
        val inherits = profileJson["inheritsFrom"]?.jsonPrimitive?.content
        if (inherits != null && manifestEntryForParent != null && manifestEntryForParent.id == inherits) {
            fetchVersionJson(inherits, manifestEntryForParent.url, manifestEntryForParent.sha1)
        }
        val spec = resolveSpecFromJson(versionId, profileJson)
        installResolvedSpec(spec, onProgress)
        return spec
    }

    suspend fun installResolvedSpec(spec: VersionSpec, onProgress: (DownloadProgress) -> Unit = {}): VersionSpec {
        val ctx = RuleEvaluator.Context(osName = "linux", arch = "arm64")
        val tasks = mutableListOf<DownloadTask>()

        spec.client?.let { client ->
            if (client.url.isNotBlank()) {
                tasks += DownloadTask(client, File(rootDir, client.path), "客户端核心")
            }
        }

        val seenLibPaths = HashSet<String>()
        for (lib in spec.libraries) {
            if (!lib.isAllowed(ctx) || isSkippedMobileLibrary(lib.name)) continue
            val art = lib.resolveArtifact() ?: continue
            if (art.url.isBlank() && art.path.isBlank()) continue
            val url = art.url.ifBlank { lib.mavenUrl.trimEnd('/') + "/" + art.path }
            val relPath = if (art.path.isNotBlank()) art.path else com.itsl3.mobile.core.mojang.VersionSpecParser.mavenPath(lib.name)
            if (!seenLibPaths.add(relPath)) continue
            tasks += DownloadTask(Artifact(relPath, url, art.sha1, art.size), File(rootDir, "libraries/$relPath"), "运行库")
        }

        var assetIndex = spec.assetIndexId
        if (spec.assetIndexUrl.isNotBlank()) {
            onProgress(DownloadProgress("下载资源索引", 0, tasks.size + 1))
            val idxUrl = spec.assetIndexUrl
            val idxFile = File(rootDir, "assets/indexes/$assetIndex.json")
            val text = fetchTextWithFallback(idxUrl)
            idxFile.parentFile?.mkdirs()
            idxFile.writeText(text)
            if (spec.assetIndexSha1.isNotBlank() && sha1Hex(idxFile) != spec.assetIndexSha1) {
                idxFile.delete()
                throw DownloadException("资源索引 ${spec.assetIndexId} SHA-1 校验失败")
            }
            val idxObj = json.parseToJsonElement(text).jsonObject
            val objects = idxObj["objects"]?.jsonObject ?: JsonObject(emptyMap())
            val entries: List<Pair<String, Long>> = objects.values.mapNotNull { v ->
                val vo = v as? JsonObject ?: return@mapNotNull null
                val hash = vo["hash"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val size = vo["size"]?.jsonPrimitive?.longOrNull ?: 0L
                hash to size
            }
            run {
                entries.forEach { (hash, size) ->
                    val rel = "assets/objects/${hash.substring(0, 2)}/$hash"
                    tasks += DownloadTask(
                        Artifact(rel, "https://resources.download.minecraft.net/${hash.substring(0, 2)}/$hash", hash, size),
                        File(rootDir, rel),
                        "游戏资源",
                        checkSha1 = false,
                        expectedSize = size,
                    )
                }
            }
            assetIndex = spec.assetIndexId
        }

        val total = tasks.size
        val done = AtomicInteger(0)
        val bytes = AtomicLong(0L)
        val sem = Semaphore(8)
        onProgress(DownloadProgress("准备下载", 0, total))

        coroutineScope {
            tasks.map { task ->
                async {
                    sem.withPermit {
                        downloadOne(task) { added ->
                            val now = bytes.addAndGet(added)
                            val d = done.incrementAndGet()
                            onProgress(DownloadProgress("下载 ${task.stage}", d, total, now))
                        }
                    }
                }
            }.awaitAll()
        }
        onProgress(DownloadProgress("安装完成", total, total, bytes.get()))
        return spec
    }

    companion object {
        /** 与 ZL2 filterLibrary 一致：桌面 LWJGL / 平台 jinput / twitch 库在 Android 上被补丁 LWJGL 组件替代。 */
        fun isSkippedMobileLibrary(name: String): Boolean =
            "org.lwjgl" in name || "jinput-platform" in name || "twitch-platform" in name
    }

    private data class DownloadTask(
        val artifact: Artifact,
        val target: File,
        val stage: String,
        val checkSha1: Boolean = true,
        val expectedSize: Long = artifact.size,
    )

    private suspend fun downloadOne(task: DownloadTask, onDone: (Long) -> Unit) {
        val t = task.target
        if (t.isFile) {
            val sizeOk = task.expectedSize <= 0L || t.length() == task.expectedSize
            val hashOk = !task.checkSha1 || task.artifact.sha1.isBlank() || sha1Hex(t).equals(task.artifact.sha1, true)
            if (sizeOk && hashOk) {
                onDone(0L)
                return
            }
            t.delete()
        }
        t.parentFile?.mkdirs()
        val part = File(t.parentFile, t.name + ".part")
        val candidates = DownloadMirrors.candidates(task.artifact.url, sourceMode)
        var lastErr: Exception? = null
        for (url in candidates) {
            try {
                part.delete()
                val ins = transport.openStream(url)
                var written = 0L
                ins.use { input ->
                    part.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            written += n
                        }
                    }
                }
                if (task.expectedSize > 0L && written != task.expectedSize) {
                    throw DownloadException("文件大小不符（期望 ${task.expectedSize}，实际 $written）")
                }
                if (task.checkSha1 && task.artifact.sha1.isNotBlank() && !sha1Hex(part).equals(task.artifact.sha1, true)) {
                    throw DownloadException("SHA-1 校验失败")
                }
                if (t.exists()) t.delete()
                if (!part.renameTo(t)) throw DownloadException("写入目标失败：$t")
                onDone(written)
                return
            } catch (e: Exception) {
                part.delete()
                lastErr = e
            }
        }
        throw DownloadException("${t.name} 下载失败：${lastErr?.message ?: "未知原因"}")
    }

    private suspend fun fetchTextWithFallback(url: String): String {
        val candidates = DownloadMirrors.candidates(url, sourceMode)
        var lastErr: Exception? = null
        for (u in candidates) {
            try {
                val r = transport.execute(HttpRequest(url = u))
                if (r.isSuccess) return r.text()
                lastErr = DownloadException("HTTP ${r.code}")
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw DownloadException("拉取 $url 失败：${lastErr?.message ?: "网络异常"}")
    }

    private fun sha1Hex(file: File): String = com.itsl3.mobile.core.modrinth.ModrinthClient.sha1Hex(file)
}

private operator fun JsonObject.plus(override: Map<String, JsonPrimitive>): JsonObject {
    val m = LinkedHashMap<String, kotlinx.serialization.json.JsonElement>(this)
    m.putAll(override)
    return JsonObject(m)
}
