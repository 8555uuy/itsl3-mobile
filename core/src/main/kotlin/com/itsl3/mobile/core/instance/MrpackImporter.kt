package com.itsl3.mobile.core.instance

import com.itsl3.mobile.core.modrinth.ModrinthClient
import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.zip.ZipFile

data class MrpackFileEntry(
    val relativePath: String,
    val sha1: String,
    val urls: List<String>,
    val size: Long,
)

data class MrpackPlan(
    val name: String,
    val versionId: String,
    val gameVersion: String,
    val fabricLoaderVersion: String?,
    val files: List<MrpackFileEntry>,
    val overrideCount: Int,
)

class MrpackImporter(private val transport: HttpTransport) {
    private val json = Json { ignoreUnknownKeys = true }

    fun inspect(mrpack: File): MrpackPlan {
        require(mrpack.isFile && mrpack.length() > 0) { "整合包文件不存在或为空" }
        ZipFile(mrpack).use { zip ->
            val indexEntry = zip.getEntry("modrinth.index.json")
                ?: throw IllegalArgumentException("不是标准 Modrinth 整合包（缺少 modrinth.index.json）")
            val text = zip.getInputStream(indexEntry).bufferedReader().use { it.readText() }
            val root = json.parseToJsonElement(text).jsonObject
            val deps = (root["dependencies"] as? kotlinx.serialization.json.JsonObject)
            val overridesCount = zip.entries().asSequence().count { e ->
                !e.isDirectory && (e.name.startsWith("overrides/") || e.name.startsWith("client-overrides/"))
            }
            val files = (root["files"]?.jsonArray.orEmpty()).mapNotNull { el ->
                val o = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                val rel = o["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                require(isSafeRelativePath(rel)) { "整合包包含非法路径：$rel" }
                val hashes = o["hashes"]?.jsonObject
                val urls = (o["downloads"]?.jsonArray.orEmpty()).map { it.jsonPrimitive.content }
                MrpackFileEntry(
                    relativePath = rel,
                    sha1 = hashes?.get("sha1")?.jsonPrimitive?.content.orEmpty(),
                    urls = urls,
                    size = o["fileSize"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            }
            return MrpackPlan(
                name = root["name"]?.jsonPrimitive?.content ?: "导入的整合包",
                versionId = root["versionId"]?.jsonPrimitive?.content.orEmpty(),
                gameVersion = deps?.get("minecraft")?.jsonPrimitive?.content.orEmpty(),
                fabricLoaderVersion = deps?.get("fabric-loader")?.jsonPrimitive?.content,
                files = files,
                overrideCount = overridesCount,
            )
        }
    }

    /** 提取 overrides（含路径穿越防护）。 */
    fun extractOverrides(mrpack: File, targetDir: File) {
        targetDir.mkdirs()
        val canonicalTarget = targetDir.canonicalFile
        ZipFile(mrpack).use { zip ->
            val prefixes = listOf("overrides/", "client-overrides/")
            zip.entries().asSequence().forEach { entry ->
                if (entry.isDirectory) return@forEach
                val matchedPrefix = prefixes.firstOrNull { entry.name.startsWith(it) } ?: return@forEach
                val rel = entry.name.removePrefix(matchedPrefix)
                if (rel.isBlank() || !isSafeRelativePath(rel)) return@forEach
                val outFile = File(canonicalTarget, rel).canonicalFile
                require(outFile.path.startsWith(canonicalTarget.path + File.separator)) { "拒绝越界路径 $rel" }
                outFile.parentFile?.mkdirs()
                zip.getInputStream(entry).use { input -> outFile.outputStream().use { out -> input.copyTo(out) } }
            }
        }
    }

    suspend fun downloadPackFiles(plan: MrpackPlan, targetDir: File, onProgress: (Int, Int) -> Unit = { _, _ -> }) {
        val sem = kotlinx.coroutines.sync.Semaphore(4)
        val counter = java.util.concurrent.atomic.AtomicInteger(0)
        coroutineScope {
            plan.files.map { item: MrpackFileEntry ->
                async {
                    sem.acquire()
                    try {
                        val dest = File(targetDir, item.relativePath)
                        dest.parentFile?.mkdirs()
                        val existingOk = dest.isFile &&
                            (item.size <= 0L || dest.length() == item.size) &&
                            (item.sha1.isBlank() || ModrinthClient.sha1Hex(dest) == item.sha1)
                        if (!existingOk) {
                            val tmp = File(dest.parentFile, dest.name + ".part")
                            var ok = false
                            for (url in item.urls) {
                                try {
                                    transport.openStream(url).use { input ->
                                        tmp.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
                                    }
                                    if (item.sha1.isNotBlank() && ModrinthClient.sha1Hex(tmp) != item.sha1) continue
                                    if (dest.exists()) dest.delete()
                                    if (tmp.renameTo(dest)) {
                                        ok = true
                                        break
                                    }
                                } catch (_: Exception) {
                                    tmp.delete()
                                }
                            }
                            if (!ok) {
                                tmp.delete()
                                throw IllegalStateException("整合包文件下载失败：${item.relativePath}")
                            }
                        }
                    } finally {
                        sem.release()
                        onProgress(counter.incrementAndGet(), plan.files.size)
                    }
                }
            }.awaitAll()
        }
    }

    private fun isSafeRelativePath(rel: String): Boolean =
        !rel.startsWith("/") && !rel.contains("..") && !rel.contains('\\')
}
