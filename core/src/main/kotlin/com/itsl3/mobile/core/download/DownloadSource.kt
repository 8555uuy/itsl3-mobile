package com.itsl3.mobile.core.download

enum class DownloadSourceMode(val label: String) {
    OFFICIAL("Mojang 官方源"),
    BMCLAPI("BMCLAPI 国内镜像"),
}

object DownloadMirrors {
    private val bmclapiHost = "https://bmclapi2.bangbang93.com"

    fun rewrite(url: String): String {
        if (url.isBlank()) return url
        return when {
            url.startsWith("https://piston-meta.mojang.com/") -> url.replace("https://piston-meta.mojang.com/", "$bmclapiHost/")
            url.startsWith("https://launchermeta.mojang.com/") -> url.replace("https://launchermeta.mojang.com/", "$bmclapiHost/")
            url.startsWith("https://piston-data.mojang.com/") -> url.replace("https://piston-data.mojang.com/", "$bmclapiHost/")
            url.startsWith("https://launcher.mojang.com/") -> url.replace("https://launcher.mojang.com/", "$bmclapiHost/")
            url.startsWith("https://libraries.minecraft.net/") -> url.replace("https://libraries.minecraft.net/", "$bmclapiHost/maven/")
            url.startsWith("https://resources.download.minecraft.net/") ->
                url.replace("https://resources.download.minecraft.net/", "$bmclapiHost/assets/")
            url.startsWith("http://resources.download.minecraft.net/") ->
                url.replace("http://resources.download.minecraft.net/", "$bmclapiHost/assets/")
            else -> url
        }
    }

    /** 首选源 + 自动回退源列表（去重）。 */
    fun candidates(url: String, mode: DownloadSourceMode): List<String> {
        val primary = if (mode == DownloadSourceMode.BMCLAPI) rewrite(url) else url
        return listOf(primary, url).distinct()
    }

    fun manifestUrl(mode: DownloadSourceMode): String =
        if (mode == DownloadSourceMode.BMCLAPI) "$bmclapiHost/mc/game/version_manifest_v2.json"
        else "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json"
}
