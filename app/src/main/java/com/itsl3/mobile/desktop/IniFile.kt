package com.itsl3.mobile.desktop

import java.io.File

/**
 * 与桌面 QSettings(path, IniFormat) 兼容的 INI 读写：
 * 键路径形如 "instance/name" -> [instance] 段下 name=...；
 * 顶层无斜杠键写入 [%General]（与 Qt QSettings IniFormat 一致）。
 */
class IniFile(private val file: File) {
    // LinkedHashMap<section, LinkedHashMap<key, value>>，空字符串代表根段（读取时也兼容 [%General]）
    private val sections = linkedMapOf<String, LinkedHashMap<String, String>>()

    init {
        load()
    }

    @Synchronized
    fun load() {
        sections.clear()
        if (!file.isFile) return
        var current = ""
        for (raw in file.readLines(Charsets.UTF_8)) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                current = line.substring(1, line.length - 1)
                sections.getOrPut(current) { linkedMapOf() }
            } else {
                val eq = line.indexOf('=')
                if (eq <= 0) continue
                val k = line.substring(0, eq).trim()
                var v = line.substring(eq + 1)
                if (v.startsWith("\"") && v.endsWith("\"") && v.length >= 2) v = v.substring(1, v.length - 1)
                sections.getOrPut(current) { linkedMapOf() }[k] = v
            }
        }
    }

    @Synchronized
    private fun locate(keyPath: String): Pair<String, String> {
        val slash = keyPath.indexOf('/')
        return if (slash < 0) "" to keyPath else keyPath.substring(0, slash) to keyPath.substring(slash + 1)
    }

    @Synchronized
    fun get(keyPath: String, default: String = ""): String {
        val (sec, key) = locate(keyPath)
        val direct = sections[sec]?.get(key)
        if (direct != null) return direct
        if (sec.isEmpty()) {
            val general = sections["%General"]?.get(key)
            if (general != null) return general
        }
        return default
    }

    fun getInt(keyPath: String, default: Int): Int = get(keyPath).trim().toIntOrNull() ?: default
    fun getBool(keyPath: String, default: Boolean): Boolean {
        val v = get(keyPath, if (default) "true" else "false").trim().lowercase()
        return v == "true" || v == "1" || v == "yes"
    }

    @Synchronized
    fun put(keyPath: String, value: Any?) {
        val (sec, key) = locate(keyPath)
        val realSec = if (sec.isEmpty() && sections.containsKey("%General") && !sections.containsKey("")) "%General" else sec
        val str = when (value) {
            null -> return
            is Boolean -> if (value) "true" else "false"
            else -> value.toString()
        }
        sections.getOrPut(realSec) { linkedMapOf() }[key] = str
        save()
    }

    @Synchronized
    fun remove(keyPath: String) {
        val (sec, key) = locate(keyPath)
        sections[sec]?.remove(key)
        sections["%General"]?.remove(key)
        save()
    }

    @Synchronized
    fun save() {
        file.parentFile?.mkdirs()
        val sb = StringBuilder()
        // 桌面兼容：根段写到 [%General]
        val generalEntries = linkedMapOf<String, String>()
        sections[""]?.let { generalEntries.putAll(it) }
        val explicitGeneral = sections["%General"]
        if (explicitGeneral != null) generalEntries.putAll(explicitGeneral)
        sb.append("[%General]\n")
        for ((k, v) in generalEntries) sb.append(k).append('=').append(encodeValue(v)).append('\n')
        sb.append('\n')
        for ((sec, map) in sections) {
            if (sec.isEmpty() || sec == "%General") continue
            sb.append('[').append(sec).append("]\n")
            for ((k, v) in map) sb.append(k).append('=').append(encodeValue(v)).append('\n')
            sb.append('\n')
        }
        val tmp = File(file.absolutePath + ".tmp")
        tmp.writeText(sb.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    private fun encodeValue(v: String): String =
        if (v.any { it == '\n' || it == '\r' }) "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
        else v
}
