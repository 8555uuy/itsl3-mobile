package com.itsl3.mobile.desktop

import android.content.Context
import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

data class ContentItem(
    val id: String,
    val slug: String,
    val title: String,
    val description: String,
    val downloads: Long,
    val icon: String,
    val author: String,
    val source: String,      // modrinth / curseforge
    val categories: List<String>,
)

data class ContentVersion(
    val id: String,
    val fileId: String = "",
    val name: String,
    val filename: String,
    val versionName: String = name,
    val type: String,
    val gameVersions: List<String>,
    val loaders: List<String>,
    val date: String,
    val downloads: Long,
    val size: Long,
    val url: String,
    val sha1: String,
    val dependencies: JSONArray = JSONArray(),
)

/**
 * 桌面 content/ 下 ModrinthContentProvider / CurseForgeContentProvider / CurseForgeSupport /
 * ModZhIndex 的同源 Kotlin 实现（URL、facets、字段映射、中文词库打分、CF 版本挑选规则完全照桌面）。
 * 纯 JSON 结构算法与 C++ core 无交集的部分按桌面逐行等价实现；网络下载与镜像候选走 C++ DownloadSource。
 */
class ContentService(private val context: Context, private val engine: DownloadEngine) {

    private fun modeParam(mode: String) = when (mode.lowercase()) {
        "official" -> "official"
        "mirror" -> "mirror"
        else -> "auto"
    }

    private fun mirroredUrls(url: String, sourceMode: String): List<String> =
        (ItsL3Core.downloadCandidates(url, modeParam(sourceMode)).toList() + listOf(url, ItsL3Core.downloadMirrorUrl(url)))
            .filter { it.isNotBlank() }.distinct()

    private suspend fun getMirroredJsonText(url: String, sourceMode: String): String {
        // 与桌面 requestJsonUrls 相同：解析失败的 HTML 页自动回退下一个候选
        var lastErr = "所有下载源均请求失败"
        for (u in mirroredUrls(url, sourceMode)) {
            try {
                val s = engine.getString(listOf(u))
                // 验证确实是 JSON 对象或数组
                val t = s.trimStart()
                if (t.startsWith("{") || t.startsWith("[")) return s
                lastErr = "服务返回的数据无法解析"
            } catch (e: Exception) {
                lastErr = e.message ?: lastErr
            }
        }
        throw IllegalStateException(lastErr)
    }

    // ------------------------------------------------------------------
    // ModZhIndex（严格对齐 src/app/content/ModZhIndex.cpp）
    // ------------------------------------------------------------------
    data class ZhMatch(val mrSlug: String, val cfSlug: String, val zhBase: String, val englishWords: List<String>, val rank: Int)
    private class ZhEntry(val rank: Int, val zhFull: String, val mrSlug: String, val cfSlug: String, val englishWords: List<String>) {
        val zhBase: String = zhFull.substringBefore('(').trim().lowercase()
        val aliases: List<String> = zhBase.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    }

    @Volatile private var zhEntries: List<ZhEntry>? = null
    private val stopWords = setOf("the", "of", "mod", "and", "forge", "fabric", "for", "quilt", "neoforge", "mc")

    private fun extractWords(text: String): List<String> {
        val out = mutableListOf<String>()
        for (raw in text.split(Regex("[^A-Za-z0-9]+"))) {
            val w = raw.lowercase()
            if (w.length <= 1 || w in stopWords || w.all { it.isDigit() }) continue
            if (w !in out) out.add(w)
        }
        return out
    }

    private fun loadZhEntries(): List<ZhEntry> {
        zhEntries?.let { return it }
        val list = mutableListOf<ZhEntry>()
        runCatching {
            val txt = context.assets.open("mod_zh_index.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val arr = JSONArray(txt)
            for (i in 0 until arr.length()) {
                val a = arr.optJSONArray(i) ?: continue
                if (a.length() < 4) continue
                val zhFull = a.optString(1)
                val l = zhFull.indexOf('(')
                val r = zhFull.lastIndexOf(')')
                val paren = if (l >= 0 && r > l) zhFull.substring(l + 1, r) else ""
                val mrSlug = a.optString(2)
                val cfSlug = a.optString(3)
                val words = extractWords(paren).ifEmpty {
                    extractWords(mrSlug.ifEmpty { cfSlug }.replace('-', ' ').replace('_', ' '))
                }
                list.add(ZhEntry(a.optInt(0), zhFull, mrSlug, cfSlug, words))
            }
        }
        zhEntries = list
        return list
    }

    private fun hasCjk(s: String) = s.any { it.code in 0x4e00..0x9fff }

    fun searchChinese(query: String, limit: Int = 8): List<ZhMatch> {
        val q = query.trim().lowercase()
        if (q.isEmpty() || !hasCjk(q)) return emptyList()
        data class Scored(val score: Int, val e: ZhEntry, val idx: Int)
        val hits = mutableListOf<Scored>()
        fun scoreName(n: String) = when {
            n.isEmpty() -> 0
            n == q -> 100
            n.startsWith(q) -> 60
            n.contains(q) -> 30
            else -> 0
        }
        for ((idx, e) in loadZhEntries().withIndex()) {
            var best = scoreName(e.zhBase)
            for (a in e.aliases) best = maxOf(best, scoreName(a))
            if (best > 0) hits.add(Scored(best, e, idx))
        }
        hits.sortWith(Comparator { a, b ->
            if (a.score != b.score) b.score - a.score
            else if (a.e.zhBase.length != b.e.zhBase.length) a.e.zhBase.length - b.e.zhBase.length
            else if (a.e.rank != b.e.rank) a.e.rank - b.e.rank
            else {
                val sa = a.e.mrSlug.ifEmpty { a.e.cfSlug }
                val sb = b.e.mrSlug.ifEmpty { b.e.cfSlug }
                if (sa.length != sb.length) sa.length - sb.length else sa.compareTo(sb)
            }
        })
        return hits.take(limit).map { m -> ZhMatch(m.e.mrSlug, m.e.cfSlug, m.e.zhBase, m.e.englishWords, m.e.rank) }
    }

    // ------------------------------------------------------------------
    // CurseForge 工具（严格对齐 CurseForgeSupport.cpp）
    // ------------------------------------------------------------------
    fun cfClassId(kind: String) = when (kind) { "shader" -> 6552; "modpack" -> 4471; else -> 6 }
    fun cfSegment(kind: String) = when (kind) { "shader" -> "shaderpacks"; "modpack" -> "modpacks"; else -> "mc-mods" }
    fun cfLoaderTag(loader: String) = when (loader) {
        "fabric", "quilt" -> "Fabric"; "forge" -> "Forge"; "neoforge" -> "NeoForge"; else -> ""
    }

    fun cfExtractProjectRef(raw: String): String {
        val input = raw.trim()
        if (input.isEmpty()) return ""
        Regex("curseforge\\.com/minecraft/(?:mc-mods|shaderpacks|modpacks|mc-addons|mc-textures)/([0-9A-Za-z_-]+)").find(input)?.let {
            return it.groupValues[1]
        }
        if (input.take(3).lowercase() == "cf:") {
            val rest = input.substring(3).trim()
            return if (Regex("^[0-9A-Za-z_.-]{2,64}$").matches(rest)) rest else ""
        }
        if (Regex("^[0-9]{2,12}$").matches(input)) return input
        return ""
    }

    fun cfNormalizeFile(file: JSONObject): ContentVersion {
        val fileId = file.optLong("id", 0).toString()
        val filename = file.optString("fileName").ifEmpty { file.optString("name") }
        val display = file.optString("displayName").ifEmpty { file.optString("display").ifEmpty { filename } }
        val date = file.optString("fileDate").ifEmpty { file.optString("uploaded_at") }
        val type = if (file.has("releaseType")) when (file.optInt("releaseType")) { 1 -> "release"; 2 -> "beta"; else -> "alpha" }
            else file.optString("type")
        val gameVersions = mutableListOf<String>()
        val loaders = mutableListOf<String>()
        val tags = file.optJSONArray("gameVersions") ?: file.optJSONArray("versions") ?: JSONArray()
        val loaderNames = listOf("fabric", "forge", "neoforge", "quilt", "liteloader")
        for (i in 0 until tags.length()) {
            val name = tags.optString(i).trim()
            if (name.isEmpty()) continue
            val lower = name.lowercase()
            if (lower in loaderNames) {
                val canonical = lower.replaceFirstChar { it.uppercaseChar() }
                if (canonical !in loaders) loaders.add(canonical)
            } else if (name.first().isDigit() && name !in gameVersions) gameVersions.add(name)
        }
        val extraLoaders = file.optJSONArray("loaders") ?: JSONArray()
        for (i in 0 until extraLoaders.length()) {
            val n = extraLoaders.optString(i).trim()
            if (n.isNotEmpty() && loaders.none { it.equals(n, ignoreCase = true) }) loaders.add(n)
        }
        var sha1 = ""
        val hashes = file.optJSONArray("hashes") ?: JSONArray()
        for (i in 0 until hashes.length()) {
            val h = hashes.optJSONObject(i) ?: continue
            val algo = if (h.has("algo")) h.opt("algo") else h.opt("algorithm")
            val isSha1 = (algo as? Number)?.toInt() == 1 || algo.toString().equals("SHA1", ignoreCase = true)
            if (isSha1) {
                sha1 = h.optString("value")
                if (sha1.isNotEmpty()) break
            }
        }
        return ContentVersion(
            id = fileId, fileId = fileId, name = display, filename = filename, versionName = display,
            type = type, gameVersions = gameVersions, loaders = loaders, date = date,
            downloads = if (file.has("downloads")) file.optDouble("downloads", 0.0).toLong() else file.optLong("downloadCount"),
            size = if (file.has("fileLength")) file.optLong("fileLength") else file.optLong("filesize"),
            url = file.optString("downloadUrl"), sha1 = sha1,
            dependencies = file.optJSONArray("dependencies") ?: JSONArray(),
        )
    }

    private fun parseIsoDate(s: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
            isLenient = true
        }.parse(s.take(19))?.time ?: 0L
    }.getOrDefault(0L)

    fun cfPickFile(files: List<ContentVersion>, game: String, loader: String, requireLoader: Boolean): ContentVersion? {
        var best: ContentVersion? = null
        for (f in files) {
            if (game !in f.gameVersions) continue
            if (requireLoader) {
                val tag = cfLoaderTag(if (loader == "neoforge" && game == "1.20.1") "forge" else loader)
                val ok = tag.isEmpty() || f.loaders.any {
                    it.equals(tag, ignoreCase = true) || (loader == "quilt" && it.equals("Fabric", ignoreCase = true))
                }
                if (!ok) continue
            }
            val b = best
            if (b == null || (f.type == "release" && b.type != "release") ||
                (f.type == "release") == (b.type == "release") && parseIsoDate(f.date) > parseIsoDate(b.date)
            ) best = f
        }
        return best
    }

    // ------------------------------------------------------------------
    // CurseForge 网络通道（MCIM 免 Key + cfwidget 重试，对齐桌面 requestCurseforgeApi / cfWidgetRequest）
    // ------------------------------------------------------------------
    private suspend fun getCfApiJson(pathOrUrl: String, sourceMode: String): JSONObject {
        val official = if (pathOrUrl.startsWith("http")) pathOrUrl else "https://api.curseforge.com" + pathOrUrl
        val mcim = official.replace("https://api.curseforge.com/", "https://mod.mcimirror.top/curseforge/")
        val urls = (listOf(mcim, official) + ItsL3Core.downloadCandidates(official, modeParam(sourceMode)).toList()).distinct()
        return JSONObject(getMirroredJsonTextRaw(urls))
    }

    private suspend fun getMirroredJsonTextRaw(urls: List<String>): String {
        var lastErr = "网络不可用"
        for (u in urls) {
            try {
                val s = engine.getString(listOf(u))
                val t = s.trimStart()
                if (t.startsWith("{") || t.startsWith("[")) return s
            } catch (e: Exception) { lastErr = e.message ?: lastErr }
        }
        throw IllegalStateException(lastErr)
    }

    private suspend fun cfWidget(kind: String, ref: String): JSONObject {
        val url = "https://api.cfwidget.com/minecraft/${cfSegment(kind)}/$ref"
        var lastErr = "cfwidget 请求失败"
        // 桌面规则：queued/processing 每 5 秒重试，最多 4 次
        for (attempt in 0..4) {
            try {
                val txt = engine.getString(listOf(url))
                val obj = JSONObject(txt)
                val st = obj.optString("status").lowercase()
                if ((obj.has("error") && obj.opt("error") != false) || st == "queued" || st == "processing" || !obj.has("files")) {
                    lastErr = if (st == "queued" || st == "processing") "cfwidget 缓存仍在构建" else obj.optString("error").ifEmpty { "返回格式异常" }
                } else {
                    return obj
                }
            } catch (e: Exception) {
                lastErr = e.message ?: lastErr
            }
            if (attempt < 4) kotlinx.coroutines.delay(5000)
        }
        throw IllegalStateException(lastErr)
    }

    // ------------------------------------------------------------------
    // 搜索（对齐 ModrinthContentProvider.search / CurseForgeContentProvider.search）
    // ------------------------------------------------------------------
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun mapMrHit(h: JSONObject) = ContentItem(
        id = h.optString("project_id").ifEmpty { h.optString("id") },
        slug = h.optString("slug"),
        title = h.optString("title"),
        description = h.optString("description"),
        downloads = h.optLong("downloads"),
        icon = h.optString("icon_url"),
        author = h.optString("author"),
        source = "modrinth",
        categories = (0 until (h.optJSONArray("categories")?.length() ?: 0)).map { h.optJSONArray("categories")!!.optString(it) },
    )

    suspend fun search(kind: String, query: String, source: String, sourceMode: String = "auto"): List<ContentItem> = coroutineScope {
        if (source == "curseforge") return@coroutineScope searchCf(kind, query, sourceMode)
        val q = query.trim()
        val facets = "[\"project_type:" + kind + "\"]"
        val searchUrl = { kw: String ->
            "https://api.modrinth.com/v2/search?limit=24&facets=${enc("[$facets]")}" +
                (if (kw.isNotEmpty()) "&query=${enc(kw)}" else "")
        }
        if (!hasCjk(q)) {
            val obj = JSONObject(getMirroredJsonText(searchUrl(q), sourceMode))
            val hits = obj.optJSONArray("hits") ?: JSONArray()
            return@coroutineScope (0 until hits.length()).mapNotNull { hits.optJSONObject(it)?.let(::mapMrHit) }
        }

        val matches = searchChinese(q, 8)
        val slugs = mutableListOf<String>()
        var keyword = ""
        for (m in matches) {
            if (m.mrSlug.isNotEmpty() && m.mrSlug !in slugs) slugs.add(m.mrSlug)
            if (keyword.isEmpty() && m.englishWords.isNotEmpty()) keyword = m.englishWords.first()
            if (keyword.isEmpty() && m.mrSlug.isNotEmpty()) keyword = m.mrSlug.substringBefore('-')
        }
        if (slugs.isEmpty() && keyword.isEmpty()) {
            val obj = JSONObject(getMirroredJsonText(searchUrl(q), sourceMode))
            val hits = obj.optJSONArray("hits") ?: JSONArray()
            return@coroutineScope (0 until hits.length()).mapNotNull { hits.optJSONObject(it)?.let(::mapMrHit) }
        }

        val directDeferred: Deferred<List<ContentItem>>? = if (slugs.isNotEmpty()) async {
            runCatching {
                val idsArr = JSONArray(); slugs.forEach { idsArr.put(it) }
                val arr = JSONArray(getMirroredJsonText("https://api.modrinth.com/v2/projects?ids=${enc(idsArr.toString())}", sourceMode))
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::mapMrHit) }
            }.getOrDefault(emptyList())
        } else null
        val searchDeferred: Deferred<List<ContentItem>>? = if (keyword.isNotEmpty()) async {
            runCatching {
                val obj = JSONObject(getMirroredJsonText(searchUrl(keyword), sourceMode))
                val hits = obj.optJSONArray("hits") ?: JSONArray()
                (0 until hits.length()).mapNotNull { hits.optJSONObject(it)?.let(::mapMrHit) }
            }.getOrDefault(emptyList())
        } else null

        val direct = (directDeferred?.await() ?: emptyList()).sortedBy { it.slug.let { s -> slugs.indexOf(s).let { i -> if (i < 0) 9999 else i } } }
        val seen = direct.map { it.id }.toMutableSet()
        val merged = direct.toMutableList()
        for (it in (searchDeferred?.await() ?: emptyList())) {
            if (it.id.isEmpty() || it.id in seen) continue
            seen.add(it.id); merged.add(it)
            if (merged.size >= 24) break
        }
        merged.take(24)
    }

    private suspend fun searchCf(kind: String, query: String, sourceMode: String): List<ContentItem> {
        val ref = cfExtractProjectRef(query.trim())
        if (ref.isEmpty()) {
            var keyword = query.trim()
            if (hasCjk(keyword)) {
                val m = searchChinese(keyword, 1).firstOrNull()
                if (m != null && m.englishWords.isNotEmpty()) keyword = m.englishWords.first()
            }
            var url = "https://api.curseforge.com/v1/mods/search?gameId=432&classId=${cfClassId(kind)}&pageSize=24&sortField=2&sortOrder=desc"
            if (keyword.isNotEmpty()) url += "&searchFilter=${enc(keyword)}"
            val root = getCfApiJson(url, sourceMode)
            val data = root.optJSONArray("data") ?: JSONArray()
            return (0 until data.length()).mapNotNull { i ->
                val it = data.optJSONObject(i) ?: return@mapNotNull null
                val cats = mutableListOf<String>()
                val ca = it.optJSONArray("categories") ?: JSONArray()
                for (j in 0 until ca.length()) ca.optJSONObject(j)?.optString("name")?.let { n -> cats.add(n) }
                ContentItem(
                    id = it.optLong("id").toString(), slug = it.optString("slug"), title = it.optString("name"),
                    description = it.optString("summary"), downloads = it.optLong("downloadCount"),
                    icon = it.optJSONObject("logo")?.optString("thumbnailUrl").orEmpty(),
                    author = it.optJSONArray("authors")?.optJSONObject(0)?.optString("name").orEmpty(),
                    source = "curseforge", categories = cats,
                )
            }
        }
        val project = cfWidget(kind, ref)
        val slug = project.optJSONObject("urls")?.optString("cf").orEmpty().substringAfterLast('/')
        val d = project.opt("downloads")
        val dl = (d as? JSONObject)?.optLong("total") ?: (d as? Number)?.toLong() ?: 0L
        return listOf(
            ContentItem(
                id = if (project.optLong("id") > 0) project.optLong("id").toString() else ref,
                slug = slug, title = project.optString("title"), description = project.optString("summary"),
                downloads = dl, icon = project.optString("thumbnail"),
                author = project.optJSONArray("members")?.optJSONObject(0)?.optString("title").orEmpty(),
                source = "curseforge", categories = emptyList(),
            )
        )
    }

    // ------------------------------------------------------------------
    // 项目详情与版本列表
    // ------------------------------------------------------------------
    suspend fun fetchVersions(kind: String, item: ContentItem, sourceMode: String = "auto"): List<ContentVersion> {
        return if (item.source == "curseforge") {
            val project = cfWidget(kind, item.id.ifBlank { item.slug })
            val files = project.optJSONArray("files") ?: JSONArray()
            (0 until files.length()).mapNotNull { files.optJSONObject(it)?.let(::cfNormalizeFile) }.filter { it.filename.isNotEmpty() }
        } else {
            val id = enc(item.id.ifEmpty { item.slug })
            val arr = JSONArray(getMirroredJsonText("https://api.modrinth.com/v2/project/$id/version", sourceMode))
            (0 until arr.length()).mapNotNull { i ->
                val v = arr.optJSONObject(i) ?: return@mapNotNull null
                val files = v.optJSONArray("files") ?: JSONArray()
                var chosen: JSONObject? = null
                for (j in 0 until files.length()) {
                    val f = files.optJSONObject(j) ?: continue
                    if (chosen == null || f.optBoolean("primary")) chosen = f
                    if (f.optBoolean("primary")) break
                }
                val f = chosen ?: return@mapNotNull null
                val gv = v.optJSONArray("game_versions") ?: JSONArray()
                val ld = v.optJSONArray("loaders") ?: JSONArray()
                ContentVersion(
                    id = v.optString("id"), name = v.optString("version_number"), versionName = v.optString("name"),
                    type = v.optString("version_type"),
                    gameVersions = (0 until gv.length()).map { gv.optString(it) },
                    loaders = (0 until ld.length()).map { ld.optString(it) },
                    date = v.optString("date_published"), downloads = v.optLong("downloads"),
                    size = f.optLong("size"), filename = f.optString("filename"), url = f.optString("url"),
                    sha1 = f.optJSONObject("hashes")?.optString("sha1").orEmpty(),
                )
            }
        }
    }

    /** 桌面选版本策略：游戏版本匹配（加载器匹配见 curseforge::pickFile），版本过滤接口由桌面通过 query 参数完成 */
    suspend fun fetchFilteredVersions(kind: String, item: ContentItem, gameVersion: String, loader: String, sourceMode: String): List<ContentVersion> {
        if (item.source == "curseforge") {
            val all = fetchVersions(kind, item, sourceMode)
            return all.filter { (gameVersion.isBlank() || gameVersion in it.gameVersions) }
                .sortedWith(compareByDescending<ContentVersion> { it.type == "release" }.thenByDescending { parseIsoDate(it.date) })
        }
        var url = "https://api.modrinth.com/v2/project/${enc(item.id.ifEmpty { item.slug })}/version"
        val qs = mutableListOf<String>()
        if (gameVersion.isNotBlank()) qs.add("game_versions=" + enc("[\"$gameVersion\"]"))
        val loaderQ = when (loader.lowercase()) { "quilt" -> listOf("quilt"); "fabric" -> listOf("fabric"); "forge", "neoforge" -> listOf(loader); else -> emptyList() }
        if (loaderQ.isNotEmpty()) qs.add("loaders=" + enc(JSONArray(loaderQ).toString()))
        if (qs.isNotEmpty()) url += "?" + qs.joinToString("&")
        val arr = JSONArray(getMirroredJsonText(url, sourceMode))
        return parseMrVersionArray(arr)
    }

    private fun parseMrVersionArray(arr: JSONArray): List<ContentVersion> =
        (0 until arr.length()).mapNotNull { i ->
            val v = arr.optJSONObject(i) ?: return@mapNotNull null
            val files = v.optJSONArray("files") ?: JSONArray()
            var chosen: JSONObject? = null
            for (j in 0 until files.length()) {
                val f = files.optJSONObject(j) ?: continue
                if (chosen == null || f.optBoolean("primary")) chosen = f
                if (f.optBoolean("primary")) break
            }
            val f = chosen ?: return@mapNotNull null
            val gv = v.optJSONArray("game_versions") ?: JSONArray()
            val ld = v.optJSONArray("loaders") ?: JSONArray()
            ContentVersion(
                id = v.optString("id"), name = v.optString("version_number"), versionName = v.optString("name"),
                type = v.optString("version_type"),
                gameVersions = (0 until gv.length()).map { gv.optString(it) },
                loaders = (0 until ld.length()).map { ld.optString(it) },
                date = v.optString("date_published"), downloads = v.optLong("downloads"),
                size = f.optLong("size"), filename = f.optString("filename"), url = f.optString("url"),
                sha1 = f.optJSONObject("hashes")?.optString("sha1").orEmpty(),
            )
        }

    /** 桌面 installMod / curseforge 下载候选：CF 文件 downloadUrl 为空时走 C++ cfFileCandidates */
    fun versionDownloadCandidates(v: ContentVersion, sourceMode: String): List<String> {
        val urls = mutableListOf<String>()
        if (v.sourceHintCurseforge()) {
            val fid = v.fileId.toIntOrNull() ?: v.id.toIntOrNull() ?: 0
            if (fid > 0) urls.addAll(ItsL3Core.cfFileCandidates(fid, v.filename).toList())
        }
        if (v.url.isNotBlank()) urls.addAll(ItsL3Core.downloadCandidates(v.url, modeParam(sourceMode)).toList())
        return (urls + listOfNotNull(v.url.ifBlank { null })).distinct()
    }

    private fun ContentVersion.sourceHintCurseforge(): Boolean = fileId.isNotEmpty()

    /** 安装单个 Mod 版本（含 CurseForge relationType==3 必装前置依赖递归安装，对齐桌面深度限制） */
    suspend fun installModVersion(
        v: ContentVersion,
        isCurseForge: Boolean,
        targetModDir: File,
        gameVersion: String,
        loader: String,
        sourceMode: String = "auto",
        onProgress: (Int, String) -> Unit = { _, _ -> },
        depth: Int = 0,
        seenProjects: MutableSet<Long> = mutableSetOf(),
        installDependencies: Boolean = true,
    ): File {
        require(depth < 8) { "依赖嵌套过深，已中止" }
        targetModDir.mkdirs()
        val urls = if (isCurseForge) {
            val fid = v.fileId.toIntOrNull() ?: v.id.toIntOrNull() ?: 0
            val cdn = if (fid > 0) ItsL3Core.cfFileCandidates(fid, v.filename).toList() else emptyList()
            (listOfNotNull(v.url.takeIf { it.isNotBlank() }) + cdn).distinct()
        } else {
            ItsL3Core.downloadCandidates(v.url, modeParam(sourceMode)).toList() + listOf(v.url)
        }
        var target = File(targetModDir, sanitizeFileName(v.filename))
        var result = engine.downloadOne(DownloadEngine.Item(urls.first(), target, v.sha1, v.size, v.filename, urls.drop(1)), sourceMode)
        if (result.isFailure && isCurseForge) {
            // MCIM 文件接口兜底
            val fid = v.fileId.toIntOrNull() ?: v.id.toIntOrNull() ?: 0
            if (fid > 0) {
                runCatching {
                    val meta = getCfApiJson("/v1/mods/files/$fid", sourceMode)
                    val data = meta.optJSONObject("data")
                    val realUrl = data?.optString("downloadUrl").orEmpty()
                    if (realUrl.isNotBlank()) {
                        result = engine.downloadOne(DownloadEngine.Item(realUrl, target, v.sha1, v.size, v.filename), sourceMode)
                    }
                }
            }
        }
        val file = result.getOrElse { throw it }

        if (isCurseForge && installDependencies && depth < 4) {
            val deps = v.dependencies
            for (i in 0 until deps.length()) {
                val d = deps.optJSONObject(i) ?: continue
                if (d.optInt("relationType") != 3) continue // 3 = RequiredDependency（与桌面一致）
                val pid = d.optLong("projectID")
                if (pid <= 0 || !seenProjects.add(pid)) continue
                runCatching {
                    val filesRoot = getCfApiJson("/v1/mods/$pid/files?gameId=432&pageSize=50", sourceMode)
                    val arr = filesRoot.optJSONArray("data") ?: JSONArray()
                    val list = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::cfNormalizeFile) }
                    val pick = cfPickFile(list, gameVersion, loader, requireLoader = loader != "vanilla")
                    if (pick != null) installModVersion(pick, true, targetModDir, gameVersion, loader, sourceMode, onProgress, depth + 1, seenProjects)
                }
            }
        }
        return file
    }

    companion object {
        fun sanitizeFileName(raw: String): String {
            val clean = raw.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
            return clean.ifEmpty { "file" }
        }
    }
}
