package com.itsl3.mobile.desktop

import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.UUID

data class MsDeviceSession(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val intervalSec: Int,
    val expiresAtMs: Long,
)

data class MsLoginProgress(val message: String, val done: Boolean = false, val account: DesktopAccount? = null)

/**
 * 桌面 Backend.cpp 的微软 OAuth（kMsClientId 直接复用桌面客户端 ID，开箱即用）与
 * authlib-injector 外置登录（Yggdrasil /authserver/authenticate）同源实现。
 * 账号落盘走 DesktopAccountStore（accounts.json 与桌面 AccountStore.cpp 字段一致）。
 */
class AuthService(private val paths: DesktopPaths, private val store: DesktopAccountStore, private val engine: DownloadEngine) {

    companion object {
        // 与桌面 Backend.cpp 127-130 完全一致
        const val MS_CLIENT_ID = "c36a9fb6-4f2a-41ff-90bd-ae7cc92031eb"
        const val MS_SCOPE = "XboxLive.signin offline_access"
        const val MS_DEVICE_CODE_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        const val MS_TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
    }

    private fun formEncode(pairs: List<Pair<String, String>>) =
        pairs.joinToString("&") { (k, v) -> "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}" }

    private suspend fun postForm(url: String, pairs: List<Pair<String, String>>): JSONObject {
        val txt = engine.getString(listOf(url), formEncode(pairs), contentType = "application/x-www-form-urlencoded")
        return JSONObject(txt)
    }

    private suspend fun postJson(url: String, obj: JSONObject, headers: Map<String, String> = emptyMap()): JSONObject {
        val txt = engine.getString(listOf(url), obj.toString(), headers)
        return JSONObject(txt)
    }

    private fun xboxErrorText(xerr: Long): String = when (xerr) {
        2148916233L -> "该微软账号还没有 Xbox 档案，请先登录 xbox.com 创建"
        2148916235L -> "该微软账号所在地区无法使用 Xbox Live"
        2148916236L, 2148916237L -> "该微软账号需要完成成人验证后才能登录"
        2148916238L -> "该微软账号是未成年人账号，需要加入微软家庭组后才能登录"
        else -> ""
    }

    suspend fun startMicrosoftLogin(): MsDeviceSession {
        val json = postForm(MS_DEVICE_CODE_URL, listOf("client_id" to MS_CLIENT_ID, "scope" to MS_SCOPE))
        val userCode = json.optString("user_code")
        if (userCode.isEmpty()) {
            val detail = json.optString("error_description").ifEmpty { json.optString("error") }.ifEmpty { "设备码响应缺少 user_code" }
            throw IllegalStateException("获取微软登录验证码失败：$detail")
        }
        return MsDeviceSession(
            deviceCode = json.getString("device_code"),
            userCode = userCode,
            verificationUri = json.optString("verification_uri").ifEmpty { "https://www.microsoft.com/link" },
            intervalSec = json.optInt("interval", 5).coerceAtLeast(1),
            expiresAtMs = System.currentTimeMillis() + json.optLong("expires_in", 900).coerceAtLeast(60) * 1000L,
        )
    }

    /** 挂起直到用户完成浏览器验证或超时/取消；isCancelled 返回 true 时立即中止 */
    suspend fun pollAndCompleteMicrosoft(
        session: MsDeviceSession,
        isCancelled: () -> Boolean = { false },
        onProgress: (MsLoginProgress) -> Unit = {},
    ): DesktopAccount = withContext(Dispatchers.IO) {
        var interval = session.intervalSec.toLong()
        while (true) {
            if (isCancelled()) throw IllegalStateException("已取消微软登录")
            if (System.currentTimeMillis() >= session.expiresAtMs) throw IllegalStateException("微软登录验证码已过期，请重新开始")
            delay(interval * 1000L)
            val json = postForm(
                MS_TOKEN_URL,
                listOf(
                    "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    "client_id" to MS_CLIENT_ID,
                    "device_code" to session.deviceCode,
                )
            )
            val accessToken = json.optString("access_token")
            if (accessToken.isNotEmpty()) {
                val refreshToken = json.optString("refresh_token")
                onProgress(MsLoginProgress("登录成功，正在验证 Xbox 与 Minecraft 档案…"))
                val acc = exchangeMicrosoftAndSave(accessToken, refreshToken)
                onProgress(MsLoginProgress("微软正版账号登录成功：${acc.name}", done = true, account = acc))
                return@withContext acc
            }
            when (val err = json.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "expired_token" -> throw IllegalStateException("微软登录验证码已过期，请重新开始")
                "access_denied", "authorization_declined" -> throw IllegalStateException("已取消微软登录授权")
                else -> {
                    val detail = json.optString("error_description").ifEmpty { json.optString("error") }.ifEmpty { err }
                    throw IllegalStateException("微软登录失败：$detail")
                }
            }
        }
        @Suppress("UNREACHABLE_CODE") error("unreachable")
    }

    suspend fun refreshMicrosoftAccount(accountId: String): DesktopAccount = withContext(Dispatchers.IO) {
        val acc = store.byId(accountId) ?: throw IllegalStateException("微软账号不存在")
        if (acc.type != "microsoft") throw IllegalStateException("不是微软正版账号")
        if (acc.refreshToken.isBlank()) throw IllegalStateException("缺少刷新令牌，请重新登录")
        val json = postForm(
            MS_TOKEN_URL,
            listOf("client_id" to MS_CLIENT_ID, "grant_type" to "refresh_token", "refresh_token" to acc.refreshToken, "scope" to MS_SCOPE)
        )
        val accessToken = json.optString("access_token")
        if (accessToken.isBlank()) {
            val err = json.optString("error")
            val detail = if (err == "invalid_grant") "登录凭据已过期，请重新登录" else json.optString("error_description").ifEmpty { err }
            throw IllegalStateException(detail.ifEmpty { "刷新微软令牌失败" })
        }
        exchangeMicrosoftAndSave(accessToken, json.optString("refresh_token").ifEmpty { acc.refreshToken })
    }

    suspend fun ensureFreshToken(accountId: String): DesktopAccount {
        val acc = store.byId(accountId) ?: throw IllegalStateException("账号不存在")
        if (acc.type == "microsoft" && acc.token.isNotBlank() && acc.expiresAt > System.currentTimeMillis() + 60_000) return acc
        if (acc.type == "microsoft") return refreshMicrosoftAccount(accountId)
        return acc
    }

    private suspend fun exchangeMicrosoftAndSave(msAccess: String, msRefresh: String): DesktopAccount = withContext(Dispatchers.IO) {
        // 1. Xbox Live（桌面 msStepXbox）
        val xbl = postJson(
            "https://user.auth.xboxlive.com/user/authenticate",
            JSONObject().apply {
                put("Properties", JSONObject().put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com").put("RpsTicket", "d=$msAccess"))
                put("RelyingParty", "http://auth.xboxlive.com")
                put("TokenType", "JWT")
            },
            mapOf("x-xbl-contract-version" to "1"),
        )
        val xblToken = xbl.optString("Token")
        val uhs = xbl.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)?.optString("uhs").orEmpty()
        if (xblToken.isEmpty() || uhs.isEmpty()) {
            val detail = xboxErrorText(xbl.optLong("XErr"))
            throw IllegalStateException(detail.ifEmpty { "Xbox Live 认证失败" })
        }

        // 2. XSTS
        val xsts = postJson(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            JSONObject().apply {
                put("Properties", JSONObject().put("SandboxId", "RETAIL").put("UserTokens", org.json.JSONArray().put(xblToken)))
                put("RelyingParty", "rp://api.minecraftservices.com/")
                put("TokenType", "JWT")
            },
        )
        val xstsToken = xsts.optString("Token")
        val xstsUhs = xsts.optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)?.optString("uhs").orEmpty().ifEmpty { uhs }
        if (xstsToken.isEmpty()) {
            val detail = xboxErrorText(xsts.optLong("XErr"))
            throw IllegalStateException(detail.ifEmpty { "Xbox XSTS 认证失败" })
        }

        // 3. Minecraft 服务登录
        val mc = postJson(
            "https://api.minecraftservices.com/authentication/login_with_xbox",
            JSONObject().put("identityToken", "XBL3.0 x=$xstsUhs;$xstsToken"),
        )
        val mcToken = mc.optString("access_token")
        if (mcToken.isEmpty()) {
            val detail = mc.optString("errorMessage").ifEmpty { mc.optString("error") }
            throw IllegalStateException("Minecraft 服务登录失败：$detail")
        }

        // 4. 角色档案
        val profile = JSONObject(
            engine.getString(
                listOf("https://api.minecraftservices.com/minecraft/profile"),
                headers = mapOf("Authorization" to "Bearer $mcToken"),
            )
        )
        val name = profile.optString("name")
        val uuid = profile.optString("id")
        if (name.isEmpty() || uuid.isEmpty()) throw IllegalStateException("该微软账号未拥有 Minecraft Java Edition，无法添加为正版账号")
        var skinUrl = ""
        val skins = profile.optJSONArray("skins")
        if (skins != null) {
            for (i in 0 until skins.length()) {
                val s = skins.optJSONObject(i) ?: continue
                val u = s.optString("url")
                if (u.isEmpty()) continue
                if (skinUrl.isEmpty() || s.optString("state").uppercase() == "ACTIVE") skinUrl = u
                if (s.optString("state").uppercase() == "ACTIVE") break
            }
        }
        val expiresIn = mc.optLong("expires_in", 86400L).let { if (it > 0) it else 86400L }
        store.saveMicrosoft(name, uuid, mcToken, msRefresh, System.currentTimeMillis() + expiresIn * 1000L, skinUrl)
    }

    /** 桌面 authenticateExternal（authlib-injector Yggdrasil 认证，密码绝不落盘） */
    suspend fun authenticateExternal(server: String, username: String, password: String, authlibPath: String): DesktopAccount = withContext(Dispatchers.IO) {
        val base = server.trim().trimEnd('/')
        if (base.isEmpty() || username.isBlank() || password.isEmpty()) throw IllegalStateException("皮肤站地址、用户名和密码不能为空")
        if (!base.startsWith("http://") && !base.startsWith("https://")) throw IllegalStateException("皮肤站地址格式不正确")
        val jarPath = File(authlibPath).takeIf { it.isFile }?.absolutePath ?: ensureAuthlibInjector().absolutePath
        val body = JSONObject().apply {
            put("agent", JSONObject().put("name", "Minecraft").put("version", 1))
            put("username", username.trim())
            put("password", password)
            put("requestUser", true)
            put("clientToken", UUID.randomUUID().toString())
        }
        val root = JSONObject(engine.getString(listOf("$base/authserver/authenticate"), body.toString()))
        var profile = root.optJSONObject("selectedProfile")
        if (profile == null) profile = root.optJSONArray("availableProfiles")?.optJSONObject(0)
        val token = root.optString("accessToken")
        if (profile == null || token.isEmpty()) throw IllegalStateException("皮肤站未返回角色或访问令牌")
        store.addExternal(profile.optString("name"), profile.optString("id"), token, base, jarPath)
    }

    /** 下载官方 authlib-injector（最新 release，经桌面 DownloadSource 镜像候选加速） */
    suspend fun ensureAuthlibInjector(customTarget: String = ""): File = withContext(Dispatchers.IO) {
        val target = customTarget.takeIf { it.isNotBlank() }?.let(::File) ?: File(paths.toolsDir, "authlib-injector.jar")
        if (target.isFile && target.length() > 100_000) return@withContext target
        val latestJson = runCatching {
            JSONObject(engine.getString(listOf("https://authlib-injector.yushi.moe/artifact/latest.json")))
        }.getOrNull()
        val officialUrl = latestJson?.optJSONObject("download")?.optString("url")?.takeIf { it.isNotEmpty() }
            ?: "https://github.com/yushijinhun/authlib-injector/releases/download/v1.2.5/authlib-injector-1.2.5.jar"
        val sha1 = latestJson?.optJSONObject("checksums")?.optString("sha1").orEmpty()
        val mode = "auto"
        val candidates = ItsL3Core.downloadCandidates(officialUrl, mode).toList() + listOf(officialUrl)
        val r = engine.downloadOne(DownloadEngine.Item(candidates.first(), target, sha1, 0, "authlib-injector.jar", candidates.drop(1)))
        r.getOrThrow()
        target
    }

    /** 把桌面账号映射为 :core 运行时账号模型（供 AndroidGameRunner / VMLauncher 使用） */
    fun toCoreAccount(a: DesktopAccount): com.itsl3.mobile.core.account.Account {
        val type = when (a.type) {
            "microsoft" -> com.itsl3.mobile.core.account.AccountType.MICROSOFT
            else -> com.itsl3.mobile.core.account.AccountType.OFFLINE
        }
        return com.itsl3.mobile.core.account.Account(
            id = a.id, type = type, username = a.name, uuid = a.uuid,
            accessToken = a.token.ifBlank { "0" }, refreshToken = a.refreshToken,
        )
    }

}
