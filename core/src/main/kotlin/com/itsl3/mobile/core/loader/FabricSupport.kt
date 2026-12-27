package com.itsl3.mobile.core.loader

import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class FabricLoaderVersion(val version: String, val stable: Boolean)

class FabricSupport(
    private val transport: HttpTransport,
    private val metaBaseUrl: String = "https://meta.fabricmc.net/v2",
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun listLoaders(mcVersion: String): List<FabricLoaderVersion> {
        val url = "$metaBaseUrl/versions/loader/$mcVersion"
        val resp = transport.execute(HttpRequest(url = url))
        require(resp.isSuccess) { "获取 Fabric 版本列表失败（HTTP ${resp.code}）" }
        return json.parseToJsonElement(resp.text()).jsonArray.mapNotNull { el ->
            val loader = (el.jsonObject["loader"] as? JsonObject) ?: return@mapNotNull null
            val v = loader["version"]?.jsonPrimitive?.content ?: return@mapNotNull null
            FabricLoaderVersion(v, loader["stable"]?.jsonPrimitive?.booleanOrNull ?: false)
        }
    }

    /** 返回官方 Fabric profile JSON（含 inheritsFrom、mainClass、libraries）。 */
    suspend fun fetchProfile(mcVersion: String, loaderVersion: String): JsonObject {
        val url = "$metaBaseUrl/versions/loader/$mcVersion/$loaderVersion/profile/json"
        val resp = transport.execute(HttpRequest(url = url))
        require(resp.isSuccess) { "获取 Fabric profile 失败（HTTP ${resp.code}）" }
        return json.parseToJsonElement(resp.text()).jsonObject
    }
}
