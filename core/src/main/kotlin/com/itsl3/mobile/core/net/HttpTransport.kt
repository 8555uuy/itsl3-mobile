package com.itsl3.mobile.core.net

import java.io.InputStream

data class HttpRequest(
    val url: String,
    val method: String = "GET",
    val headers: Map<String, String> = emptyMap(),
    val body: ByteArray? = null,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 60_000,
)

data class HttpResponse(
    val code: Int,
    val body: ByteArray,
    val headers: Map<String, List<String>> = emptyMap(),
) {
    val isSuccess: Boolean get() = code in 200..299
    fun text(): String = body.toString(Charsets.UTF_8)
}

interface HttpTransport {
    suspend fun execute(request: HttpRequest): HttpResponse
    suspend fun openStream(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 120_000): InputStream
}
