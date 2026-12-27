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

    var sourceMode: DownloadSourceMode
        get() = if (prefs.getString("sourceMode", "BMCLAPI") == "OFFICIAL") DownloadSourceMode.OFFICIAL else DownloadSourceMode.BMCLAPI
        set(v) { prefs.edit().putString("sourceMode", v.name).apply() }

    var renderer: RendererOption
        get() = runCatching { RendererOption.valueOf(prefs.getString("renderer", RendererOption.MOBILE_GLUES.name)!!) }.getOrDefault(RendererOption.MOBILE_GLUES)
        set(v) { prefs.edit().putString("renderer", v.name).apply() }

    var touchPresetId: String
        get() = prefs.getString("touchPresetId", "default") ?: "default"
        set(v) { prefs.edit().putString("touchPresetId", v).apply() }

    var touchSensitivity: Float
        get() = prefs.getFloat("touchSensitivity", 1.4f)
        set(v) { prefs.edit().putFloat("touchSensitivity", v).apply() }

    var oauthClientId: String
        get() = prefs.getString("oauthClientId", "") ?: ""
        set(v) { prefs.edit().putString("oauthClientId", v.trim()).apply() }
}
