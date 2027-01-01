package com.itsl3.mobile.data

import android.content.Context
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.launch.RendererOption

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("itsl3_mobile_settings", Context.MODE_PRIVATE)

    var selectedInstanceId: String?
        get() = prefs.getString("selectedInstanceId", null)
        set(v) { prefs.edit().putString("selectedInstanceId", v).apply() }

    var defaultRamMb: Int
        get() = prefs.getInt("defaultRamMb", 3072)
        set(v) { prefs.edit().putInt("defaultRamMb", v).apply() }

    /** 桌面 download/source 同款三档：auto（智能测速）/ official（直连 Mojang）/ mirror（仅镜像） */
    var downloadSource: String
        get() = prefs.getString("downloadSource", "auto")?.takeIf { it in listOf("auto", "official", "mirror") } ?: "auto"
        set(v) { prefs.edit().putString("downloadSource", v).apply() }

    var sourceMode: DownloadSourceMode
        get() = if (downloadSource == "official") DownloadSourceMode.OFFICIAL else DownloadSourceMode.BMCLAPI
        set(v) { downloadSource = if (v == DownloadSourceMode.OFFICIAL) "official" else "mirror" }

    var renderer: RendererOption
        get() = runCatching { RendererOption.valueOf(prefs.getString("renderer", RendererOption.MOBILE_GLUES.name)!!) }.getOrDefault(RendererOption.MOBILE_GLUES)
        set(v) { prefs.edit().putString("renderer", v.name).apply() }

    var touchPresetId: String
        get() = prefs.getString("touchPresetId", "default") ?: "default"
        set(v) { prefs.edit().putString("touchPresetId", v).apply() }

    var touchSensitivity: Float
        get() = prefs.getFloat("touchSensitivity", 1.4f)
        set(v) { prefs.edit().putFloat("touchSensitivity", v).apply() }

    var seenAnnouncementIds: Set<String>
        get() = prefs.getStringSet("seenAnnouncementIds", emptySet()) ?: emptySet()
        set(v) { prefs.edit().putStringSet("seenAnnouncementIds", HashSet(v)).apply() }

    var oauthClientId: String
        get() = prefs.getString("oauthClientId", "") ?: ""
        set(v) { prefs.edit().putString("oauthClientId", v.trim()).apply() }
}
