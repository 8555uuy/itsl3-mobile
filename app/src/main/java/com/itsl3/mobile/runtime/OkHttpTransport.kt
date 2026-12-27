package com.itsl3.mobile.runtime

import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpResponse
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.InputStream
import java.util.concurrent.TimeUnit

class OkHttpTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) : HttpTransport {

    override suspend fun execute(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
        val body = request.body
        val mediaType = (request.headers["Content-Type"] ?: "application/json").toMediaType()
        val method = request.method.uppercase()
        val rb = when (method) {
            "GET", "HEAD" -> null
            else -> (body ?: ByteArray(0)).toRequestBody(mediaType)
        }
        val builder = Request.Builder().url(request.url)
        request.headers.forEach { (k, v) -> builder.header(k, v) }
        builder.method(method, rb)
        client.newCall(builder.build()).execute().use { resp ->
            val respBody = resp.body
            HttpResponse(
                code = resp.code,
                body = respBody?.bytes() ?: ByteArray(0),
                headers = resp.headers.toMultimap().mapValues { it.value.toList() },
            )
        }
    }

    override suspend fun openStream(url: String, headers: Map<String, String>, timeoutMs: Int): InputStream =
        withContext(Dispatchers.IO) {
            val c = client.newBuilder().readTimeout(timeoutMs.toLong(), TimeUnit.MILLISECONDS).build()
            val b = Request.Builder().url(url)
            headers.forEach { (k, v) -> b.header(k, v) }
            val resp = c.newCall(b.build()).execute()
            if (!resp.isSuccessful) {
                val code = resp.code
                resp.close()
                throw java.io.IOException("HTTP $code：$url")
            }
            val body = resp.body ?: throw java.io.IOException("响应体为空：$url")
            // 包装为关闭时连同 Response 一起释放的流
            val raw = body.byteStream()
            object : java.io.FilterInputStream(raw) {
                override fun close() {
                    runCatching { raw.close() }
                    resp.close()
                }
            }
        }
}
