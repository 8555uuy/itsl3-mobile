package com.itsl3.mobile.desktop

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.itsl3.mobile.BuildConfig
import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest

/**
 * 应用内更新与公告：对齐桌面 UpdateFeed.cpp 的清单解析/择优/公告过滤排序规则，
 * 更新包走 Ed25519 验签（与桌面同一把发布者公钥）+ sha256 校验后手动安装 APK。
 */
class UpdateService(private val paths: DesktopPaths, private val engine: DownloadEngine) {

    data class UpdateManifest(
        val version: String,
        val tag: String,
        val notes: String,
        val publishedAt: String,
        val downloadUrl: String,
        val pageUrl: String,
        val sha256: String,
        val signature: String,
        val size: Long,
        val mandatory: Boolean,
        val manualOnly: Boolean,
        val hasChecksum: Boolean,
    )

    data class Announcement(
        val id: String,
        val title: String,
        val content: String,
        val date: String,
        val level: String,
        val link: String,
        val linkText: String,
        val pinned: Boolean,
    )

    /** 与桌面 feedUrls 同构的三个源（仓库换成手机版仓库），可用 ITSL3_FEED_BASE 覆盖 */
    fun feedUrls(file: String): List<String> {
        val rawBases = System.getenv("ITSL3_FEED_BASE")?.trim().orEmpty()
        if (rawBases.isNotEmpty()) {
            val out = rawBases.split(',').mapNotNull { b ->
                val base = b.trim().trimEnd('/')
                if (base.isEmpty()) null else "$base/$file"
            }
            if (out.isNotEmpty()) return out
        }
        return listOf(
            "https://github.com/8555uuy/itsl3-mobile/releases/latest/download/$file",
            "https://raw.githubusercontent.com/8555uuy/itsl3-mobile/main/$file",
            "https://cdn.jsdelivr.net/gh/8555uuy/itsl3-mobile@main/$file",
        )
    }

    private fun validWebUrl(text: String, allowInsecure: Boolean): Boolean {
        if (text.isEmpty()) return false
        val lower = text.lowercase()
        return lower.startsWith("https://") || (allowInsecure && lower.startsWith("http://"))
    }

    /** 桌面 UpdateFeed::parseUpdateManifest 同规则 */
    fun parseManifest(text: String, allowInsecure: Boolean = false): UpdateManifest? {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return null
        val version = root.optString("version").trim()
        if (!ItsL3Core.appVersionIsValid(version)) return null
        val sha256 = root.optString("sha256").trim().lowercase()
        val hasChecksum = Regex("^[0-9a-f]{64}$").matches(sha256)
        var downloadUrl = root.optString("downloadUrl").trim()
        if (!validWebUrl(downloadUrl, allowInsecure)) downloadUrl = ""
        var pageUrl = root.optString("pageUrl").trim()
        if (!validWebUrl(pageUrl, allowInsecure)) pageUrl = ""
        return UpdateManifest(
            version = version,
            tag = root.optString("tag").trim(),
            notes = root.optString("notes"),
            publishedAt = root.optString("publishedAt").trim(),
            downloadUrl = downloadUrl,
            pageUrl = pageUrl,
            sha256 = if (hasChecksum) sha256 else "",
            signature = root.optString("signature").trim(),
            size = root.optLong("size"),
            mandatory = root.optBoolean("mandatory", false),
            manualOnly = downloadUrl.isEmpty() || !hasChecksum,
            hasChecksum = hasChecksum,
        )
    }

    /** 桌面 UpdateFeed::pickBestManifest：全部候选源中取版本最高的一份 */
    fun pickBest(list: List<UpdateManifest>): UpdateManifest? {
        var best: UpdateManifest? = null
        for (m in list) {
            if (!ItsL3Core.appVersionIsValid(m.version)) continue
            val b = best
            if (b == null) best = m
            else if (ItsL3Core.appVersionCompare(m.version, b.version) > 0) best = m
        }
        return best
    }

    fun currentVersion(): String = BuildConfig.VERSION_NAME

    /** 检查更新：成功返回最新清单；compare > 0 表示有新版本 */
    suspend fun checkUpdate(): Result<UpdateManifest?> = withContext(Dispatchers.IO) {
        runCatching {
            val manifests = mutableListOf<UpdateManifest>()
            var lastErr = "无法连接更新源"
            for (url in feedUrls("update.json")) {
                try {
                    val text = URL(url).readText(Charsets.UTF_8)
                    parseManifest(text)?.let { manifests.add(it) }
                } catch (e: Exception) {
                    lastErr = e.message ?: lastErr
                }
            }
            pickBest(manifests) ?: throw IllegalStateException(lastErr)
        }
    }

    /** 桌面 UpdateFeed::parseAnnouncements 同规则（enabled/minVersion/maxVersion/pinned 排序） */
    fun parseAnnouncements(text: String, currentVersion: String): List<Announcement> {
        val doc = runCatching { JSONObject(text) }.getOrNull()
        val array: JSONArray = when {
            doc == null -> {
                val arr = runCatching { JSONArray(text) }.getOrNull()
                if (arr == null) return emptyList(); arr
            }
            doc.has("announcements") -> doc.optJSONArray("announcements") ?: return emptyList()
            else -> return emptyList()
        }
        val haveCurrent = ItsL3Core.appVersionIsValid(currentVersion)
        data class Entry(val a: Announcement, val pinned: Boolean, val date: String, val order: Int)
        val entries = mutableListOf<Entry>()
        val seen = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (item.length() == 0) continue
            if (item.has("enabled") && !item.optBoolean("enabled", true)) continue
            val id = item.optString("id").trim()
            val title = item.optString("title").trim()
            if (id.isEmpty() || title.isEmpty() || id in seen) continue
            if (haveCurrent) {
                val minV = item.optString("minVersion").trim()
                val maxV = item.optString("maxVersion").trim()
                if (ItsL3Core.appVersionIsValid(minV) && ItsL3Core.appVersionCompare(currentVersion, minV) < 0) continue
                if (ItsL3Core.appVersionIsValid(maxV) && ItsL3Core.appVersionCompare(currentVersion, maxV) > 0) continue
            }
            var link = item.optString("link").trim()
            if (!validWebUrl(link, false)) link = ""
            var linkText = item.optString("linkText").trim()
            if (linkText.isEmpty()) linkText = "查看详情"
            val levelRaw = item.optString("level").trim().lowercase()
            val level = when (levelRaw) {
                "important", "warning", "success", "info" -> levelRaw
                "danger", "error" -> "warning"
                else -> "info"
            }
            seen.add(id)
            entries.add(Entry(
                Announcement(id, title, item.optString("content"), item.optString("date").trim(), level, link, linkText, item.optBoolean("pinned", false)),
                item.optBoolean("pinned", false), item.optString("date").trim(), entries.size,
            ))
        }
        // pinned 优先，其次日期倒序，保持原顺序稳定
        return entries.sortedWith(compareByDescending<Entry> { it.pinned }.thenByDescending { it.date }.thenBy { it.order }).map { it.a }
    }

    suspend fun fetchAnnouncements(): List<Announcement> = withContext(Dispatchers.IO) {
        for (url in feedUrls("announcements.json")) {
            runCatching { return@withContext parseAnnouncements(URL(url).readText(Charsets.UTF_8), currentVersion()) }
        }
        emptyList()
    }

    /** 下载更新 APK 到 updates/ 目录并校验 sha256（可选 Ed25519 验签） */
    suspend fun downloadApk(m: UpdateManifest, onProgress: (Int, String) -> Unit = { _, _ -> }): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(m.downloadUrl.isNotEmpty() && m.hasChecksum) { "该更新只能到发布页手动下载" }
                val safe = m.version.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dest = File(paths.updatesDir, "itsl3-$safe.apk")
                val candidates = ItsL3Core.downloadCandidates(m.downloadUrl, "auto").toList() + listOf(m.downloadUrl)
                engine.downloadOne(DownloadEngine.Item(candidates.first(), dest, m.sha256, m.size, m.downloadUrl, candidates.drop(1)), "auto").getOrThrow()
                // sha256 双重校验（桌面 fileSha256 同款）
                val digest = MessageDigest.getInstance("SHA-256").digest(dest.readBytes())
                val hex = digest.joinToString("") { "%02x".format(it) }
                check(hex == m.sha256) { "更新包校验失败：sha256 不匹配" }
                if (m.signature.isNotEmpty()) {
                    val sig = android.util.Base64.decode(m.signature, android.util.Base64.DEFAULT)
                    check(sig.size == 64) { "签名数据无效" }
                    val ok = ItsL3Core.verifyEd25519(
                        dest.readBytes(), sig,
                        "b0b845445b126efdb6e13e6f1736dec7422096bc8f4dab764c3de89a076e9fdf",
                    )
                    check(ok) { "签名与本机内置的发布者公钥不匹配" }
                }
                dest
            }
        }

    /** 触发系统安装器（FileProvider 安全共享） */
    fun installApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
