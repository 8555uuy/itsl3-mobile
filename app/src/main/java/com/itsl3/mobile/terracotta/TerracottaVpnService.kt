package com.itsl3.mobile.terracotta

import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import net.burningtnt.terracotta.TerracottaAndroidAPI

/** 陶瓦联机专用 VpnService：按官方文档「请求—响应」模式建立 TUN */
class TerracottaVpnService : VpnService() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val request = try {
            TerracottaAndroidAPI.getPendingVpnServiceRequest()
        } catch (_: IllegalStateException) {
            stopSelf()
            return START_NOT_STICKY
        }
        val tun: ParcelFileDescriptor? = try {
            val builder = Builder().setSession("itsl3-terracotta").setMtu(1400)
            request.startVpnService(builder)
        } catch (_: RuntimeException) {
            // establish() 返回 null：通常是用户尚未授权 VPN
            request.reject()
            stopSelf()
            return START_NOT_STICKY
        }
        if (tun == null) {
            request.reject()
            stopSelf()
            return START_NOT_STICKY
        }
        TerracottaService.tun?.close()
        TerracottaService.tun = tun
        return START_STICKY
    }

    override fun onDestroy() {
        // fd 交还给持有方（TerracottaService.tun）管理，这里不主动 close 以免打断运行中的 EasyTier
        super.onDestroy()
    }
}
