package com.itsl3.mobile.desktop

import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 桌面 DownloadScheduler / DownloadSource 规则的下载引擎：
 * - 下载源候选与镜像优先级全部来自 C++ ItsL3Core.downloadCandidates
 * - SHA-1 + 文件大小校验（与桌面 GameRepair.fileMatches 一致）
 * - 失败重试等待使用 ItsL3Core.downloadRetryDelayMs（线性退避封顶 4s）
 * - 文件并发数参考桌面 DownloadScheduler.kDefaultParallelFiles = 6（移动端默认 8）
 */
class DownloadEngine(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {
    data class Item(
        val officialUrl: String,
        val dest: File,
        val sha1: String = "",
        val size: Long = 0L,
        val label: String = dest.name,
        val extraUrls: List<String> = emptyList(),
    )

    data class BatchResult(val total: Int, val downloaded: Int, val skipped: Int, val failed: List<String>)

    companion object {
        fun sha1Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-1")
            file.inputStream().use { ins ->
                val buf = ByteArray(65536)
                while (true) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }

        fun fileMatches(file: File, sha1: String, size: Long): Boolean {
            if (!file.isFile) return false
            if (size > 0 && file.length() != size) return false
            if (sha1.isBlank()) return file.length() > 0
            return sha1Of(file).equals(sha1, ignoreCase = true)
        }

        /** 复用桌面 GameRepair.fileMatches 语义（对「存在但无 sha1 的小文件」） */
        fun quickMatches(file: File, sha1: String, size: Long): Boolean {
            if (!file.isFile) return false
            if (size > 0 && file.length() != size) return false
            if (sha1.isBlank()) return file.length() > 0
            return sha1Of(file).equals(sha1, ignoreCase = true)
        }
    }

    fun candidates(officialUrl: String, sourceMode: String, extra: List<String> = emptyList()): List<String> {
        if (officialUrl.isBlank() && extra.isEmpty()) return emptyList()
        val base = if (officialUrl.isBlank()) emptyList() else ItsL3Core.downloadCandidates(officialUrl, sourceMode).toList()
        return (base + extra.filter { it.isNotBlank() }).distinct()
    }

    suspend fun downloadOne(
        item: Item,
        sourceMode: String = "auto",
        onBytes: (Long, Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): Result<File> = withContext(Dispatchers.IO) {
        if (quickMatches(item.dest, item.sha1, item.size)) return@withContext Result.success(item.dest)
        item.dest.parentFile?.mkdirs()
        val urls = candidates(item.officialUrl, sourceMode, item.extraUrls)
        if (urls.isEmpty()) return@withContext Result.failure(IllegalStateException("下载地址为空：${item.label}"))

        var lastError = "未知错误"
        for (attempt in 0 until 2) {
            for (url in urls) {
                if (isCancelled()) return@withContext Result.failure(IllegalStateException("已取消"))
                val part = File(item.dest.absolutePath + ".itsl3-part")
                try {
                    val req = Request.Builder().url(url).header("User-Agent", "itsl3-launcher").get().build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val body = resp.body ?: throw IllegalStateException("空响应")
                        val total = if (item.size > 0) item.size else body.contentLength()
                        part.parentFile?.mkdirs()
                        var written = 0L
                        part.outputStream().use { out ->
                            body.byteStream().use { ins ->
                                val buf = ByteArray(65536)
                                while (true) {
                                    if (isCancelled()) throw IllegalStateException("已取消")
                                    val n = ins.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    written += n
                                    onBytes(written, total)
                                }
                            }
                        }
                    }
                    if (item.size > 0 && part.length() != item.size) throw IllegalStateException("大小不符（${part.length()} != ${item.size}）")
                    if (item.sha1.isNotBlank() && !sha1Of(part).equals(item.sha1, ignoreCase = true)) {
                        part.delete()
                        throw IllegalStateException("SHA-1 校验失败")
                    }
                    item.dest.delete()
                    if (!part.renameTo(item.dest)) {
                        part.copyTo(item.dest, overwrite = true)
                        part.delete()
                    }
                    return@withContext Result.success(item.dest)
                } catch (e: Exception) {
                    part.delete()
                    lastError = e.message ?: e.toString()
                }
            }
            if (attempt == 0) {
                val delay = ItsL3Core.downloadRetryDelayMs(attempt).toLong()
                if (delay > 0) kotlinx.coroutines.delay(delay)
            }
        }
        Result.failure(IllegalStateException("${item.label}：$lastError"))
    }

    suspend fun downloadBatch(
        items: List<Item>,
        sourceMode: String = "auto",
        parallelism: Int = 8,
        onProgress: (done: Int, total: Int, label: String, speedText: String) -> Unit = { _, _, _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): BatchResult = coroutineScope {
        if (items.isEmpty()) return@coroutineScope BatchResult(0, 0, 0, emptyList())
        val sem = Semaphore(parallelism.coerceIn(1, 16))
        val doneCount = java.util.concurrent.atomic.AtomicInteger(0)
        val failed = java.util.concurrent.CopyOnWriteArrayList<String>()
        val skipped = java.util.concurrent.atomic.AtomicInteger(0)
        val downloaded = java.util.concurrent.atomic.AtomicInteger(0)
        val totalBytes = java.util.concurrent.atomic.AtomicLong(0L)
        val markStart = System.currentTimeMillis()
        val lastReport = java.util.concurrent.atomic.AtomicLong(0L)

        items.map { item ->
            async {
                sem.withPermit {
                    ensureActive()
                    val label = item.label
                    val wasReady = DownloadEngine.quickMatches(item.dest, item.sha1, item.size)
                    var lastW = 0L
                    val r = downloadOne(item, sourceMode, { w, _ ->
                        totalBytes.addAndGet(w - lastW)
                        lastW = w
                        val now = System.currentTimeMillis()
                        if (now - lastReport.get() >= 400) {
                            lastReport.set(now)
                            val secs = (now - markStart).coerceAtLeast(1) / 1000.0
                            onProgress(doneCount.get(), items.size, label, ItsL3Core.downloadFormatSpeed((totalBytes.get() / secs).toLong()))
                        }
                    }, isCancelled)
                    if (r.isSuccess) {
                        if (wasReady) skipped.incrementAndGet() else downloaded.incrementAndGet()
                    } else {
                        failed.add("${item.label}：${r.exceptionOrNull()?.message ?: "失败"}")
                    }
                    val d = doneCount.incrementAndGet()
                    val secs = (System.currentTimeMillis() - markStart).coerceAtLeast(1) / 1000.0
                    onProgress(d, items.size, label, ItsL3Core.downloadFormatSpeed((totalBytes.get() / secs).toLong()))
                }
            }
        }.awaitAll()
        BatchResult(items.size, downloaded.get(), skipped.get(), failed.toList())
    }

    suspend fun getString(
        urls: List<String>,
        postBody: String? = null,
        headers: Map<String, String> = emptyMap(),
        contentType: String = "application/json; charset=utf-8",
    ): String = withContext(Dispatchers.IO) {
        var last = "网络请求失败"
        for (u in urls) {
            try {
                val builder = Request.Builder().url(u).header("User-Agent", "itsl3/1.3.0 (https://github.com/8555uuy/itsl3)")
                headers.forEach { (k, v) -> builder.header(k, v) }
                if (postBody != null) builder.post(postBody.toRequestBody(contentType.toMediaType()))
                else builder.get()
                client.newCall(builder.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) return@withContext text
                    // 把服务端返回的 errorMessage / error_description 透传出来，便于桌面同源错误提示
                    val serverMsg = runCatching {
                        val j = org.json.JSONObject(text)
                        j.optString("error_description").ifEmpty { j.optString("errorMessage").ifEmpty { j.optString("error") } }
                    }.getOrDefault("")
                    last = if (serverMsg.isNotBlank()) serverMsg else "HTTP ${resp.code}"
                    // OAuth 业务错误（如 authorization_pending）不做下一候选重试，直接抛出供上层判断
                    if (u.contains("login.microsoftonline.com") || u.contains("/authserver/") || u.contains("minecraftservices.com") || u.contains("xboxlive.com")) {
                        val obj = runCatching { org.json.JSONObject(text) }.getOrNull()
                        if (obj != null) return@withContext text
                        throw IllegalStateException(last)
                    }
                }
            } catch (e: IllegalStateException) {
                throw e
            } catch (e: Exception) {
                last = e.message ?: e.toString()
            }
        }
        throw IllegalStateException(last)
    }

    suspend fun getJson(urls: List<String>, postBody: String? = null, headers: Map<String, String> = emptyMap()): org.json.JSONObject =
        org.json.JSONObject(getString(urls, postBody, headers))

    fun formatSpeed(bps: Long) = ItsL3Core.downloadFormatSpeed(bps)
}
