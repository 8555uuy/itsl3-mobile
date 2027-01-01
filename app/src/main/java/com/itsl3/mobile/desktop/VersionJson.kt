package com.itsl3.mobile.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 桌面 VersionJson.cpp / LaunchRules.cpp 的一一对应移植（使用 Android 自带 org.json）。
 */
object VersionJson {

    fun mavenPath(rawName: String): String {
        var name = rawName.trim()
        if (name.isEmpty()) return ""
        var ext = "jar"
        val at = name.indexOf('@')
        if (at >= 0) {
            ext = name.substring(at + 1)
            name = name.substring(0, at)
        }
        val parts = name.split(':')
        if (parts.size < 3) return ""
        val group = parts[0].replace('.', '/')
        var path = "$group/${parts[1]}/${parts[2]}/${parts[1]}-${parts[2]}"
        if (parts.size > 3 && parts[3].isNotEmpty()) path += "-${parts[3]}"
        return "$path.$ext"
    }

    private fun libraryKey(lib: JSONObject): String {
        val name = lib.optString("name")
        val natives = lib.optJSONObject("natives")
        if (natives != null) {
            val parts = mutableListOf<String>()
            val keys = natives.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                parts.add("$k=${natives.optString(k)}")
            }
            parts.sort()
            return "$name|${parts.joinToString(",")}"
        }
        return name
    }

    private fun mergeLibraries(parent: JSONArray, child: JSONArray): JSONArray {
        val result = JSONArray()
        val seen = mutableSetOf<String>()
        val append = { source: JSONArray ->
            for (i in 0 until source.length()) {
                val lib = source.optJSONObject(i) ?: continue
                val key = libraryKey(lib)
                if (key.isEmpty() || seen.contains(key)) continue
                seen.add(key)
                result.put(lib)
            }
        }
        // 子版本（加载器）库在前，同名以子版本为准（桌面完全一致）
        append(child)
        append(parent)
        return result
    }

    private fun mergeArgumentArray(parent: JSONArray, child: JSONArray): JSONArray {
        val result = JSONArray()
        for (i in 0 until parent.length()) result.put(parent.get(i))
        for (i in 0 until child.length()) result.put(child.get(i))
        return result
    }

    fun merge(parent: JSONObject, child: JSONObject): JSONObject {
        val result = JSONObject(parent.toString())
        val keys = child.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k == "inheritsFrom" || k == "libraries" || k == "arguments") continue
            result.put(k, child.opt(k))
        }
        result.remove("inheritsFrom")
        if (child.has("libraries")) {
            result.put("libraries", mergeLibraries(parent.optJSONArray("libraries") ?: JSONArray(), child.optJSONArray("libraries") ?: JSONArray()))
        }
        if (child.has("arguments")) {
            val parentArgs = parent.optJSONObject("arguments") ?: JSONObject()
            val args = JSONObject(child.optJSONObject("arguments")?.toString() ?: "{}")
            for (key in listOf("game", "jvm")) {
                val merged = mergeArgumentArray(parentArgs.optJSONArray(key) ?: JSONArray(), args.optJSONArray(key) ?: JSONArray())
                if (merged.length() > 0 || args.has(key) || parentArgs.has(key)) args.put(key, merged)
            }
            result.put("arguments", args)
        }
        return result
    }

    fun rawJson(versionsDir: File, id: String): JSONObject? {
        val f = File(File(versionsDir, id), "$id.json")
        if (!f.isFile) return null
        return runCatching { JSONObject(f.readText()) }.getOrNull()
    }

    /** 桌面 VersionJson::resolve：最多 8 层继承、循环检测、Forge 1.17+ BootstrapLauncher 不回退原版 jar */
    fun resolve(versionsDir: File, id: String): JSONObject? {
        if (id.isEmpty()) return null
        val chain = mutableListOf<String>()
        var current = id
        val stack = ArrayDeque<JSONObject>()
        while (true) {
            if (chain.size > 8 || current in chain) return null
            val obj = rawJson(versionsDir, current) ?: return null
            stack.addFirst(obj)
            chain.add(current)
            val parent = obj.optString("inheritsFrom").trim()
            if (parent.isEmpty()) break
            current = parent
        }
        var merged = stack.last()
        for (i in stack.size - 2 downTo 0) merged = merge(merged, stack[i])
        merged.put("id", id)
        val bootstrap = merged.optString("mainClass") == "cpw.mods.bootstraplauncher.BootstrapLauncher"
        if (merged.optString("jar").isEmpty() && !bootstrap) merged.put("jar", chain.last())
        return merged
    }

    fun clientJarId(resolved: JSONObject, id: String): String {
        val jar = resolved.optString("jar")
        return jar.ifEmpty { id }
    }

    /** 桌面规则求值（移动端 os.name=linux, arch=arm64） */
    fun rulesAllow(rules: JSONArray?, features: Map<String, Boolean> = emptyMap()): Boolean {
        if (rules == null || rules.length() == 0) return true
        var allowed = false
        for (i in 0 until rules.length()) {
            val rule = rules.optJSONObject(i) ?: continue
            val os = rule.optJSONObject("os")
            var match = true
            if (os != null) {
                if (os.has("name") && os.optString("name") !in listOf("linux", "android")) match = false
                if (os.has("arch")) {
                    val arch = os.optString("arch")
                    if (arch != "arm64" && arch != "aarch64") match = false
                }
            }
            if (match) {
                val req = rule.optJSONObject("features")
                if (req != null) {
                    val ks = req.keys()
                    while (ks.hasNext()) {
                        val k = ks.next()
                        if ((features[k] ?: false) != req.optBoolean(k)) { match = false; break }
                    }
                }
            }
            if (match) allowed = rule.optString("action") == "allow"
        }
        return allowed
    }

    fun libraryAllowed(lib: JSONObject): Boolean = rulesAllow(lib.optJSONArray("rules"))

    /** 移动端不下载/不进 classpath 的桌面 LWJGL 组件（与 Pojav/ZL2 规则一致） */
    fun isSkippedDesktopLwjgl(name: String): Boolean =
        name.contains("org.lwjgl") || name.contains("jinput-platform") || name.contains("twitch-platform")
}
