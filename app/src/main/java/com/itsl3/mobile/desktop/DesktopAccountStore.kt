package com.itsl3.mobile.desktop

import android.util.Base64
import com.itsl3.mobile.corebridge.ItsL3Core
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * 与电脑版 AccountStore.cpp 完全一致：
 * - 文件 <dataRoot>/accounts.json：{"accounts":[{id,type,name,uuid,token,refreshToken,expiresAt,server,authlibPath,skinUrl}]}
 * - token 存 "plain:" + Base64（桌面非 Windows 分支的 protectToken 格式，跨端可直接读取）
 * - 当前选中账号存 settings.ini 的 accounts/current
 */
data class DesktopAccount(
    val id: String,
    val type: String,       // offline / microsoft / external
    val name: String,
    val uuid: String,
    val token: String,
    val refreshToken: String = "",
    val expiresAt: Long = 0L,
    val server: String = "",
    val authlibPath: String = "",
    val skinUrl: String = "",
)

class DesktopAccountStore(private val paths: DesktopPaths) {
    private var cache: MutableList<JSONObject> = mutableListOf()

    init { load() }

    @Synchronized
    fun load() {
        cache = mutableListOf()
        if (paths.accountsFile.isFile) {
            runCatching {
                val root = JSONObject(paths.accountsFile.readText())
                val arr = root.optJSONArray("accounts") ?: JSONArray()
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { cache.add(it) }
            }
        }
        // 兼容早期手机版账号文件格式（如果迁移过来字段不同则转换）
        if (cache.isEmpty() && paths.accountsFile.isFile) {
            runCatching {
                val root = JSONObject(paths.accountsFile.readText())
                val arr = root.optJSONArray("accounts") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    cache.add(JSONObject().apply {
                        put("id", o.optString("id").ifEmpty { UUID.randomUUID().toString() })
                        put("type", if (o.optString("type") == "microsoft") "microsoft" else "offline")
                        put("name", o.optString("username").ifEmpty { o.optString("name", "Steve") })
                        put("uuid", o.optString("uuid"))
                        put("token", protect(o.optString("accessToken", "0")))
                        put("refreshToken", protect(o.optString("refreshToken", "")))
                        put("server", ""); put("authlibPath", "")
                    })
                }
            }
        }
        if (cache.isNotEmpty()) save()
    }

    private fun protect(token: String) = "plain:" + Base64.encodeToString(token.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
    private fun unprotect(stored: String): String {
        return when {
            stored.startsWith("plain:") -> runCatching { String(Base64.decode(stored.removePrefix("plain:"), Base64.NO_WRAP), Charsets.UTF_8) }.getOrDefault("")
            stored.startsWith("dpapi:") -> "" // Windows DPAPI 密文不能在手机解开，引导重新登录
            else -> stored
        }
    }

    @Synchronized
    fun save() {
        paths.dataRoot.mkdirs()
        val arr = JSONArray()
        for (o in cache) arr.put(o)
        val tmp = File(paths.accountsFile.absolutePath + ".tmp")
        tmp.writeText(JSONObject().put("accounts", arr).toString(), Charsets.UTF_8)
        if (!tmp.renameTo(paths.accountsFile)) {
            tmp.copyTo(paths.accountsFile, overwrite = true)
            tmp.delete()
        }
        if (tmp.exists()) tmp.delete()
    }

    private fun publicObj(raw: JSONObject): DesktopAccount = DesktopAccount(
        id = raw.optString("id"),
        type = raw.optString("type", "offline"),
        name = raw.optString("name"),
        uuid = raw.optString("uuid"),
        token = unprotect(raw.optString("token", "plain:MA==")),
        refreshToken = unprotect(raw.optString("refreshToken")),
        expiresAt = raw.optLong("expiresAt", 0L),
        server = raw.optString("server"),
        authlibPath = raw.optString("authlibPath"),
        skinUrl = raw.optString("skinUrl"),
    )

    fun list(): List<DesktopAccount> = synchronized(this) { cache.map { publicObj(it) } }
    fun currentId(): String = IniFile(paths.settingsFile).get("accounts/current")
    fun current(): DesktopAccount? = list().firstOrNull { it.id == currentId() } ?: list().firstOrNull()

    fun byId(id: String): DesktopAccount? = list().firstOrNull { it.id == id }

    fun addOffline(nameRaw: String): Result<DesktopAccount> {
        val name = nameRaw.trim()
        if (!ItsL3Core.offlineIsValidName(name)) return Result.failure(IllegalArgumentException("离线玩家名需为 3–16 位字母、数字或下划线（与电脑版规则一致）"))
        val md5Hex = MessageDigest.getInstance("MD5").digest("OfflinePlayer:$name".toByteArray()).joinToString("") { "%02x".format(it) }
        val uuid = ItsL3Core.offlineUuidFromMd5Hex(md5Hex)
        val obj = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("type", "offline")
            put("name", name)
            put("uuid", uuid)
            put("token", protect("0"))
            put("server", "")
            put("authlibPath", "")
        }
        synchronized(this) { cache.add(obj); save() }
        setCurrent(obj.getString("id"))
        return Result.success(publicObj(obj))
    }

    fun addExternal(name: String, uuid: String, token: String, server: String, authlibPath: String): DesktopAccount {
        val obj = JSONObject().apply {
            put("id", UUID.randomUUID().toString())
            put("type", "external")
            put("name", name); put("uuid", uuid)
            put("token", protect(token))
            put("server", server); put("authlibPath", authlibPath)
        }
        synchronized(this) { cache.add(obj); save() }
        setCurrent(obj.getString("id"))
        return publicObj(obj)
    }

    fun saveMicrosoft(name: String, uuid: String, accessToken: String, refreshToken: String, expiresAt: Long, skinUrl: String = ""): DesktopAccount {
        synchronized(this) {
            for (i in cache.indices) {
                val o = cache[i]
                if (o.optString("type") == "microsoft" && o.optString("uuid") == uuid) {
                    o.put("name", name).put("token", protect(accessToken)).put("refreshToken", protect(refreshToken))
                        .put("expiresAt", expiresAt.toDouble())
                    if (skinUrl.isNotEmpty()) o.put("skinUrl", skinUrl)
                    save()
                    setCurrent(o.getString("id"))
                    return publicObj(o)
                }
            }
            val obj = JSONObject().apply {
                put("id", UUID.randomUUID().toString())
                put("type", "microsoft")
                put("name", name); put("uuid", uuid)
                put("token", protect(accessToken)); put("refreshToken", protect(refreshToken))
                put("expiresAt", expiresAt.toDouble())
                put("skinUrl", skinUrl)
                put("server", ""); put("authlibPath", "")
            }
            cache.add(obj)
            save()
            setCurrent(obj.getString("id"))
            return publicObj(obj)
        }
    }

    fun setCurrent(id: String) {
        IniFile(paths.settingsFile).put("accounts/current", id)
    }

    fun remove(id: String) {
        synchronized(this) {
            cache.removeAll { it.optString("id") == id }
            save()
        }
        if (currentId() == id) setCurrent(list().firstOrNull()?.id ?: "")
    }
}
