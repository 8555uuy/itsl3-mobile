package com.itsl3.mobile.core.modrinth

import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.security.MessageDigest

data class ModrinthProject(
    val projectId: String,
    val slug: String,
    val title: String,
    val description: String,
    val iconUrl: String?,
    val downloads: Long,
    val author: String,
    val projectType: String,
)

data class ModrinthFile(
    val filename: String,
    val url: String,
    val sha1: String,
    val size: Long,
    val primary: Boolean,
)

data class ModrinthVersion(
    val id: String,
    val projectId: String,
    val versionNumber: String,
    val loaders: List<String>,
    val gameVersions: List<String>,
    val files: List<ModrinthFile>,
    val dependencies: List<Triple<String?, String?, String>>, // projectId, versionId, dependencyType
)

class ModrinthClient(
    private val transport: HttpTransport,
    private val baseUrl: String = "https://api.modrinth.com/v2",
    private val userAgent: String = "itsl3-mobile/0.1.0 (https://github.com/8555uuy/itsl3)",
) {
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun getJson(url: String): String {
        val resp = transport.execute(HttpRequest(url = url, headers = mapOf("User-Agent" to userAgent)))
        require(resp.isSuccess) { "Modrinth 请求失败（HTTP ${resp.code}）" }
        return resp.text()
    }

    suspend fun search(query: String, projectType: String = "mod", limit: Int = 20): List<ModrinthProject> {
        val facets = """[["project_type:$projectType"]]"""
        val url = "$baseUrl/search?limit=$limit&query=${enc(query)}&facets=${enc(facets)}"
        val root = json.parseToJsonElement(getJson(url)).jsonObject
        return (root["hits"]?.jsonArray.orEmpty()).mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            ModrinthProject(
                projectId = o["project_id"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                slug = o["slug"]?.jsonPrimitive?.content.orEmpty(),
                title = o["title"]?.jsonPrimitive?.content.orEmpty(),
                description = o["description"]?.jsonPrimitive?.content.orEmpty(),
                iconUrl = o["icon_url"]?.jsonPrimitive?.contentOrNull,
                downloads = o["downloads"]?.jsonPrimitive?.longOrNull ?: 0L,
                author = o["author"]?.jsonPrimitive?.content.orEmpty(),
                projectType = o["project_type"]?.jsonPrimitive?.content ?: projectType,
            )
        }
    }

    suspend fun versions(projectId: String, gameVersion: String? = null, loader: String? = null): List<ModrinthVersion> {
        val params = mutableListOf<String>()
        gameVersion?.let { params += "game_versions=${enc("[\"$it\"]")}" }
        loader?.let { params += "loaders=${enc("[\"$it\"]")}" }
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val arr = json.parseToJsonElement(getJson("$baseUrl/project/$projectId/version$suffix")).jsonArray
        return arr.mapNotNull { el -> (el as? JsonObject)?.let { parseVersion(it) } }
    }

    private fun parseVersion(o: JsonObject): ModrinthVersion? {
        val id = o["id"]?.jsonPrimitive?.content ?: return null
        val files = (o["files"]?.jsonArray.orEmpty()).mapNotNull { f ->
            val fo = f as? JsonObject ?: return@mapNotNull null
            val hashes = fo["hashes"]?.jsonObject
            ModrinthFile(
                filename = fo["filename"]?.jsonPrimitive?.content ?: return@mapNotNull null,
                url = fo["url"]?.jsonPrimitive?.content.orEmpty(),
                sha1 = hashes?.get("sha1")?.jsonPrimitive?.content.orEmpty(),
                size = fo["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                primary = fo["primary"]?.jsonPrimitive?.booleanOrNull ?: false,
            )
        }
        val deps = (o["dependencies"]?.jsonArray.orEmpty()).mapNotNull { d ->
            val dobj = d as? JsonObject ?: return@mapNotNull null
            Triple(
                dobj["project_id"]?.jsonPrimitive?.content,
                dobj["version_id"]?.jsonPrimitive?.content,
                dobj["dependency_type"]?.jsonPrimitive?.content ?: "required",
            )
        }
        return ModrinthVersion(
            id = id,
            projectId = o["project_id"]?.jsonPrimitive?.content.orEmpty(),
            versionNumber = o["version_number"]?.jsonPrimitive?.content.orEmpty(),
            loaders = o["loaders"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
            gameVersions = o["game_versions"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
            files = files,
            dependencies = deps,
        )
    }

    data class ResolvedDownload(val version: ModrinthVersion, val file: ModrinthFile)

    /** 递归解析主文件与 required 前置依赖（带循环防护，并发上限 4）。 */
    suspend fun resolveWithDependencies(
        projectId: String,
        gameVersion: String,
        loader: String?,
        targetVersionId: String? = null,
    ): List<ResolvedDownload> {
        val sem = Semaphore(4)
        val out = LinkedHashMap<String, ResolvedDownload>()
        val visited = mutableSetOf<String>()
        val queue = ArrayDeque<Pair<String, String?>>()
        val rootVersion = if (targetVersionId != null) versions(projectId).firstOrNull { it.id == targetVersionId }?.id else null
        queue.addLast(projectId to (rootVersion ?: targetVersionId))

        while (queue.isNotEmpty()) {
            val batch = mutableListOf<Pair<String, String?>>()
            while (queue.isNotEmpty() && batch.size < 6) {
                val item = queue.removeFirst()
                val key = "${item.first}@${item.second ?: "auto"}"
                if (visited.add(key)) batch.add(item)
            }
            val fetched: List<Pair<ModrinthVersion, List<Triple<String?, String?, String>>>> = coroutineScope {
                batch.map { (pid, vid) ->
                    async {
                        sem.withPermit {
                            val v = versions(pid, gameVersion, if (pid == projectId) loader else null)
                            val chosen = if (vid != null) v.firstOrNull { it.id == vid } else v.firstOrNull()
                            chosen
                        }
                    }
                }.awaitAll().filterNotNull().map { it to it.dependencies }
            }
            for ((chosen, deps) in fetched) {
                val f = chosen.files.firstOrNull { it.primary } ?: chosen.files.firstOrNull() ?: continue
                out["${chosen.projectId}:${f.filename}"] = ResolvedDownload(chosen, f)
                for ((depProject, depVersion, depType) in deps) {
                    if (depType == "required" && depProject != null) queue.addLast(depProject to depVersion)
                }
            }
        }
        return out.values.toList()
    }

    suspend fun downloadVerified(file: ModrinthFile, dest: File, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        if (dest.isFile && dest.length() == file.size && (file.sha1.isBlank() || sha1Hex(dest) == file.sha1)) return
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, dest.name + ".part")
        val input = transport.openStream(file.url, mapOf("User-Agent" to userAgent))
        input.use { ins -> part.outputStream().use { out -> ins.copyTo(out, 64 * 1024) } }
        val actual = sha1Hex(part)
        if (file.sha1.isNotBlank() && !actual.equals(file.sha1, ignoreCase = true)) {
            part.delete()
            throw IllegalStateException("${file.filename} 的 SHA-1 校验失败")
        }
        if (dest.exists()) dest.delete()
        check(part.renameTo(dest)) { "无法保存 ${file.filename}" }
        onProgress(file.size, file.size)
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    companion object {
        fun sha1Hex(file: File): String {
            val md = MessageDigest.getInstance("SHA-1")
            file.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
