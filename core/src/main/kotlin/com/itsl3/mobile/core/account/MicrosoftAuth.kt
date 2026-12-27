package com.itsl3.mobile.core.account

import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class DeviceCodeInfo(
    val userCode: String,
    val verificationUri: String,
    val expiresInSec: Int,
    val intervalSec: Int,
    val message: String,
)

data class MicrosoftEndpoints(
    val loginHost: String = "https://login.microsoftonline.com",
    val xblUserAuth: String = "https://user.auth.xboxlive.com/user/authenticate",
    val xstsAuthorize: String = "https://xsts.auth.xboxlive.com/xsts/authorize",
    val mcLogin: String = "https://api.minecraftservices.com/authentication/login_with_xbox",
    val mcProfile: String = "https://api.minecraftservices.com/minecraft/profile",
)

class MicrosoftAuthException(message: String) : Exception(message)

class MicrosoftAuth(
    private val transport: HttpTransport,
    private val clientId: String,
    private val endpoints: MicrosoftEndpoints = MicrosoftEndpoints(),
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun loginWithDeviceCode(onCode: (DeviceCodeInfo) -> Unit): Account {
        val dcResp = postForm(
            "${endpoints.loginHost}/consumers/oauth2/v2.0/devicecode",
            mapOf("client_id" to clientId, "scope" to "XboxLive.signin offline_access"),
        )
        val deviceCode = dcResp["device_code"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("获取微软设备码失败：${dcResp["error_description"]?.jsonPrimitive?.content ?: dcResp}")
        val info = DeviceCodeInfo(
            userCode = dcResp["user_code"]!!.jsonPrimitive.content,
            verificationUri = dcResp["verification_uri"]!!.jsonPrimitive.content,
            expiresInSec = dcResp["expires_in"]?.jsonPrimitive?.content?.toIntOrNull() ?: 900,
            intervalSec = dcResp["interval"]?.jsonPrimitive?.content?.toIntOrNull() ?: 5,
            message = dcResp["message"]?.jsonPrimitive?.content.orEmpty(),
        )
        onCode(info)

        val deadline = clock() + info.expiresInSec * 1000L
        var intervalMs = info.intervalSec.coerceAtLeast(1) * 1000L
        while (clock() < deadline) {
            sleeper(intervalMs)
            val resp = transport.execute(
                HttpRequest(
                    url = "${endpoints.loginHost}/consumers/oauth2/v2.0/token",
                    method = "POST",
                    headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                    body = formBody(
                        mapOf(
                            "client_id" to clientId,
                            "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                            "device_code" to deviceCode,
                        ),
                    ).toByteArray(Charsets.UTF_8),
                ),
            )
            val obj = runCatching { json.parseToJsonElement(resp.text()).jsonObject }.getOrNull()
                ?: throw MicrosoftAuthException("微软令牌接口返回非 JSON（HTTP ${resp.code}）")
            val err = obj["error"]?.jsonPrimitive?.content
            if (err == null) {
                val access = obj["access_token"]!!.jsonPrimitive.content
                val refresh = obj["refresh_token"]?.jsonPrimitive?.content.orEmpty()
                return exchangeForMinecraft(access, refresh)
            }
            when (err) {
                "authorization_pending" -> Unit
                "slow_down" -> intervalMs += 5_000L
                else -> throw MicrosoftAuthException("微软登录未完成：${obj["error_description"]?.jsonPrimitive?.content ?: err}")
            }
        }
        throw MicrosoftAuthException("设备码登录已超时，请重新发起登录")
    }

    suspend fun refresh(account: Account): Account {
        if (account.refreshToken.isBlank()) throw MicrosoftAuthException("缺少刷新令牌，请重新登录微软账号")
        val obj = postForm(
            "${endpoints.loginHost}/consumers/oauth2/v2.0/token",
            mapOf(
                "client_id" to clientId,
                "grant_type" to "refresh_token",
                "refresh_token" to account.refreshToken,
                "scope" to "XboxLive.signin offline_access",
            ),
        )
        val access = obj["access_token"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("刷新令牌失败：${obj["error_description"]?.jsonPrimitive?.content ?: "未知错误"}")
        val refresh = obj["refresh_token"]?.jsonPrimitive?.content ?: account.refreshToken
        return exchangeForMinecraft(access, refresh).copy(id = account.id)
    }

    private suspend fun exchangeForMinecraft(msAccessToken: String, msRefreshToken: String): Account {
        val xbl = postJson(
            endpoints.xblUserAuth,
            """{"Properties":{"AuthMethod":"RPS","SiteName":"user.auth.xboxlive.com","RpsTicket":"d=$msAccessToken"},"RelyingParty":"http://auth.xboxlive.com","TokenType":"JWT"}""",
        )
        val xblToken = xbl["Token"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("Xbox Live 认证失败，请确认微软账号地区设置已完成")
        val uhs = xbl["DisplayClaims"]?.jsonObject?.get("xui")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("uhs")?.jsonPrimitive?.content.orEmpty()

        val xsts = postJson(
            endpoints.xstsAuthorize,
            """{"Properties":{"SandboxId":"RETAIL","UserTokens":["$xblToken"]},"RelyingParty":"rp://api.minecraftservices.com/","TokenType":"JWT"}""",
        )
        val xstsToken = xsts["Token"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("XSTS 授权失败：该微软账号可能需要完成 Xbox 家长验证或未绑定 Xbox 档案")

        val mcAuth = postJson(
            endpoints.mcLogin,
            """{"identityToken":"XBL3.0 x=$uhs;$xstsToken"}""",
        )
        val mcToken = mcAuth["access_token"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("Minecraft 服务登录失败")

        val profileResp = transport.execute(
            HttpRequest(url = endpoints.mcProfile, headers = mapOf("Authorization" to "Bearer $mcToken")),
        )
        if (profileResp.code == 404) throw MicrosoftAuthException("该微软账号未拥有 Minecraft: Java Edition")
        if (!profileResp.isSuccess) throw MicrosoftAuthException("获取 Minecraft 档案失败（HTTP ${profileResp.code}）")
        val profile = json.parseToJsonElement(profileResp.text()).jsonObject
        val uuidRaw = profile["id"]?.jsonPrimitive?.content
            ?: throw MicrosoftAuthException("Minecraft 档案缺少 UUID")
        val uuid = formatUuid(uuidRaw)
        return Account(
            id = "ms:$uuid",
            username = profile["name"]?.jsonPrimitive?.content ?: "Player",
            uuid = uuid,
            type = AccountType.MICROSOFT,
            accessToken = mcToken,
            refreshToken = msRefreshToken,
        )
    }

    private suspend fun postForm(url: String, fields: Map<String, String>) = runCatching {
        val resp = transport.execute(
            HttpRequest(
                url = url,
                method = "POST",
                headers = mapOf("Content-Type" to "application/x-www-form-urlencoded"),
                body = formBody(fields).toByteArray(Charsets.UTF_8),
            ),
        )
        val obj = json.parseToJsonElement(resp.text()).jsonObject
        if (!resp.isSuccess && obj["error"] == null) {
            throw MicrosoftAuthException("请求失败（HTTP ${resp.code}）")
        }
        obj
    }.getOrElse { e ->
        if (e is MicrosoftAuthException) throw e
        throw MicrosoftAuthException("网络请求失败：${e.message ?: e.javaClass.simpleName}")
    }

    private suspend fun postJson(url: String, jsonBody: String) = runCatching {
        val resp = transport.execute(
            HttpRequest(
                url = url,
                method = "POST",
                headers = mapOf("Content-Type" to "application/json", "Accept" to "application/json"),
                body = jsonBody.toByteArray(Charsets.UTF_8),
            ),
        )
        val obj = runCatching { json.parseToJsonElement(resp.text()).jsonObject }.getOrNull()
            ?: throw MicrosoftAuthException("接口返回非 JSON（HTTP ${resp.code}）")
        if (!resp.isSuccess) {
            val detail = obj["Message"]?.jsonPrimitive?.content ?: obj["errorMessage"]?.jsonPrimitive?.content
                ?: obj["error_description"]?.jsonPrimitive?.content ?: "HTTP ${resp.code}"
            throw MicrosoftAuthException(detail)
        }
        obj
    }.getOrElse { e ->
        if (e is MicrosoftAuthException) throw e
        throw MicrosoftAuthException("网络请求失败：${e.message ?: e.javaClass.simpleName}")
    }

    private fun formBody(fields: Map<String, String>): String = fields.entries.joinToString("&") { (k, v) ->
        "${java.net.URLEncoder.encode(k, "UTF-8")}=${java.net.URLEncoder.encode(v, "UTF-8")}"
    }

    companion object {
        fun formatUuid(raw: String): String =
            if (raw.contains('-')) raw else "${raw.substring(0, 8)}-${raw.substring(8, 12)}-${raw.substring(12, 16)}-${raw.substring(16, 20)}-${raw.substring(20, 32)}"
    }
}
