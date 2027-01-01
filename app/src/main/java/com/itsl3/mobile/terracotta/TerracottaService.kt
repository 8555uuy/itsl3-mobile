package com.itsl3.mobile.terracotta

import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.itsl3.mobile.corebridge.ItsL3Core
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.burningtnt.terracotta.TerracottaAndroidAPI
import org.json.JSONObject
import java.io.File

/**
 * 联机大厅（陶瓦 Terracotta）：接入官方 TerracottaAndroidAPI（libterracotta.so），
 * 状态 JSON 字段与桌面 TerracottaManager 轮询的 HTTP /state 完全一致。
 */
object TerracottaService {

    /** 与桌面 /state 一致的状态名 */
    const val STATE_WAITING = "waiting"
    const val STATE_HOST_SCANNING = "host-scanning"
    const val STATE_HOST_STARTING = "host-starting"
    const val STATE_HOST_OK = "host-ok"
    const val STATE_GUEST_CONNECTING = "guest-connecting"
    const val STATE_GUEST_STARTING = "guest-starting"
    const val STATE_GUEST_OK = "guest-ok"
    const val STATE_EXCEPTION = "exception"

    data class TcState(
        val state: String,
        val index: Int,
        val room: String,
        val url: String,
        val profiles: List<String>,
        val raw: JSONObject,
    )

    @Volatile var initialized: Boolean = false
        private set

    @Volatile private var metadata: TerracottaAndroidAPI.Metadata? = null

    /** TUN fd 由 VpnService 建立，需持有直到 EasyTier 退出 */
    @Volatile var tun: ParcelFileDescriptor? = null

    private fun vpnCallback(context: Context): TerracottaAndroidAPI.VpnServiceCallback = TerracottaAndroidAPI.VpnServiceCallback {
        // 不在 UI 线程：拉起 VpnService 完成建立（调用方处于前台，允许 startService）
        runCatching {
            context.applicationContext.startService(Intent(context.applicationContext, TerracottaVpnService::class.java))
        }
    }

    @Synchronized
    fun initialize(context: Context): Result<TerracottaAndroidAPI.Metadata> = runCatching {
        metadata ?: TerracottaAndroidAPI.initialize(context.applicationContext, vpnCallback(context)).also {
            metadata = it
            initialized = true
        }
    }

    /** VPN 授权状态：返回 null 表示已授权可直接使用 */
    fun vpnPrepareIntent(context: Context): Intent? = VpnService.prepare(context)

    fun metadataInfo(): String? = metadata?.let {
        "陶瓦 ${it.terracottaVersion} · EasyTier ${it.easyTierVersion}"
    }

    /** 轮询当前状态（后台线程调用） */
    fun poll(): TcState? = runCatching {
        if (!initialized) return null
        val obj = JSONObject(TerracottaAndroidAPI.getState())
        val profiles = mutableListOf<String>()
        val arr = obj.optJSONArray("profiles")
        if (arr != null) for (i in 0 until arr.length()) profiles.add(arr.optString(i))
        TcState(
            state = obj.optString("state"),
            index = obj.optInt("index", -1),
            room = obj.optString("room"),
            url = obj.optString("url"),
            profiles = profiles,
            raw = obj,
        )
    }.getOrNull()

    /** 创建房间：room 为空则新建，非空复用原邀请码 */
    suspend fun host(context: Context, room: String, player: String): Boolean = withContext(Dispatchers.IO) {
        ensureInit(context)
        runCatching { TerracottaAndroidAPI.setScanning(room.trim().ifEmpty { null }, player.ifBlank { null }) }.isSuccess
    }

    /** 加入房间：房间码无效或不在待机状态返回 false */
    suspend fun join(context: Context, room: String, player: String): Boolean = withContext(Dispatchers.IO) {
        ensureInit(context)
        runCatching { TerracottaAndroidAPI.setGuesting(room.trim(), player.ifBlank { null }) }.getOrDefault(false)
    }

    suspend fun backToWaiting(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching { if (initialized) TerracottaAndroidAPI.setWaiting() }.isSuccess
    }

    /** 解析邀请码类型（waiting 等 UI 即时校验）：null 表示无效 */
    suspend fun roomType(context: Context, room: String): String? = withContext(Dispatchers.IO) {
        ensureInit(context)
        runCatching { TerracottaAndroidAPI.parseRoomCode(room)?.name }.getOrNull()
    }

    fun exportLogs(context: Context): String = runCatching {
        TerracottaAndroidAPI.collectLogs().use { r ->
            val sb = StringBuilder()
            val buf = CharArray(8192)
            while (true) {
                val n = r.read(buf)
                if (n < 0) break
                sb.append(buf, 0, n)
            }
            File(context.filesDir, "terracotta-logs.txt").writeText(sb.toString())
            sb.toString()
        }
    }.getOrDefault("")

    private fun ensureInit(context: Context) {
        if (!initialized) {
            val r = initialize(context)
            if (r.isFailure) throw r.exceptionOrNull() ?: IllegalStateException("陶瓦初始化失败")
        }
    }

    /** 状态中文提示（对齐桌面联机大厅文案） */
    fun stateLabel(s: TcState?): String = when (s?.state) {
        null -> "未初始化"
        STATE_WAITING -> "待机中"
        STATE_HOST_SCANNING -> "房间已创建，启动 Minecraft 并对局域网开放即可被加入"
        STATE_HOST_STARTING -> "正在建立虚拟网络…"
        STATE_HOST_OK -> "房间运行中"
        STATE_GUEST_CONNECTING -> "正在连接房间…"
        STATE_GUEST_STARTING -> "正在建立虚拟网络…"
        STATE_GUEST_OK -> "已连接，地址：${s.url}"
        STATE_EXCEPTION -> "联机出现异常，可返回待机后重试"
        else -> s.state
    }
}
