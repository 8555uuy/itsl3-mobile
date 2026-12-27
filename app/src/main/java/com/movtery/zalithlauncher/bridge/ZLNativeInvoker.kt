package com.movtery.zalithlauncher.bridge

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * 供原生层 stdio_is.c / awt_bridge.c 反射调用的入口（类名与方法签名须与 C 层保持一致）。
 * 只持有应用 Context 与应用层回调，不引入 ZL2 的上层 Activity 依赖。
 */
object ZLNativeInvoker {
    interface HostCallback {
        fun onJvmExit(exitCode: Int, isSignal: Boolean)
        fun onRequestOpenLink(url: String): Boolean = false
        fun onRequestClipboardPush() {}
    }

    @Volatile
    var appContext: Context? = null

    @Volatile
    var hostCallback: HostCallback? = null

    @JvmStatic
    fun jvmExit(code: Int, isSignal: Boolean) {
        hostCallback?.onJvmExit(code, isSignal)
    }

    @JvmStatic
    fun openLink(link: String) {
        val cb = hostCallback
        if (cb != null && cb.onRequestOpenLink(link)) return
        val ctx = appContext ?: return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
    }

    @JvmStatic
    fun querySystemClipboard() {
        hostCallback?.onRequestClipboardPush()
    }

    @JvmStatic
    fun putClipboardData(data: String?, mimeTypeSub: String?) {
        // 游戏 JVM 侧请求写入剪贴板
        val ctx = appContext ?: return
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("itsl3", data ?: ""))
        }
    }
}
