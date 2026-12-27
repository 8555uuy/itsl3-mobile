package com.itsl3.mobile.core.share

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.zip.CRC32

/**
 * itsl3 实例/触控布局分享码（跨平台格式 v1，手机与电脑通用）。
 * 编码：固定字母序紧凑 JSON（UTF-8） + 4 字节大端 CRC32 → Crockford Base32（分组为 4 位）→ 前缀 "ITSL3-"。
 */
data class InstanceShareData(
    val name: String,
    val mcVersion: String,
    val loader: String = "vanilla",
    val loaderVersion: String = "",
    val ramMb: Int = 3072,
    val jvmArgs: String = "",
    val touch: String = "",
    val mods: List<ShareMod> = emptyList(),
)

data class ShareMod(val file: String, val name: String, val version: String = "")

object ShareCodeCodec {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private val PREFIX = "ITSL3-"
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(data: InstanceShareData): String {
        val sortedMods = data.mods.sortedWith(compareBy({ it.file }, { it.name }))
        val modsJson = sortedMods.joinToString(",") { m ->
            "{\"f\":\"${escape(m.file)}\",\"n\":\"${escape(m.name)}\",\"v\":\"${escape(m.version)}\"}"
        }
        // 固定按字母序：jvmArgs, loader, loaderVersion, mc, mods, name, ramMb, touch, v
        val jsonStr = buildString {
            append("{\"jvmArgs\":\"").append(escape(data.jvmArgs)).append("\"")
            append(",\"loader\":\"").append(escape(data.loader)).append("\"")
            append(",\"loaderVersion\":\"").append(escape(data.loaderVersion)).append("\"")
            append(",\"mc\":\"").append(escape(data.mcVersion)).append("\"")
            append(",\"mods\":[").append(modsJson).append("]")
            append(",\"name\":\"").append(escape(data.name)).append("\"")
            append(",\"ramMb\":").append(data.ramMb.coerceIn(512, 32768))
            append(",\"touch\":\"").append(escape(data.touch)).append("\"")
            append(",\"v\":1}")
        }
        val payload = jsonStr.toByteArray(Charsets.UTF_8)
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val full = payload + byteArrayOf(
            ((crc ushr 24) and 0xff).toByte(),
            ((crc ushr 16) and 0xff).toByte(),
            ((crc ushr 8) and 0xff).toByte(),
            (crc and 0xff).toByte(),
        )
        val b32 = encodeBase32(full)
        val grouped = b32.chunked(4).joinToString("-")
        return PREFIX + grouped
    }

    fun decode(code: String): InstanceShareData {
        val clean = code.trim().uppercase()
            .let { if (it.startsWith(PREFIX)) it.substring(PREFIX.length) else it }
            .replace("-", "").replace(Regex("\\s+"), "")
        require(clean.length in 8..8192) { "分享码长度不合法" }
        val bytes = decodeBase32(clean)
        require(bytes.size > 4) { "分享码内容不完整" }
        val payload = bytes.copyOfRange(0, bytes.size - 4)
        val crcExpected = ((bytes[bytes.size - 4].toLong() and 0xff) shl 24) or
            ((bytes[bytes.size - 3].toLong() and 0xff) shl 16) or
            ((bytes[bytes.size - 2].toLong() and 0xff) shl 8) or
            (bytes[bytes.size - 1].toLong() and 0xff)
        val crc = CRC32().apply { update(payload) }.value
        require(crc == crcExpected) { "分享码校验和不匹配，可能复制不完整或已损坏" }

        val root = json.parseToJsonElement(payload.decodeToString()).jsonObject
        require((root["v"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0) == 1) { "不支持的分享码版本" }
        val mods = (root["mods"]?.jsonArray.orEmpty()).map { el ->
            val o = el.jsonObject
            ShareMod(
                file = o["f"]?.jsonPrimitive?.content.orEmpty(),
                name = o["n"]?.jsonPrimitive?.content.orEmpty(),
                version = o["v"]?.jsonPrimitive?.content.orEmpty(),
            )
        }
        return InstanceShareData(
            name = root["name"]?.jsonPrimitive?.content.orEmpty().ifBlank { "导入的实例" },
            mcVersion = root["mc"]?.jsonPrimitive?.content.orEmpty().also { require(it.isNotBlank()) { "分享码缺少游戏版本" } },
            loader = root["loader"]?.jsonPrimitive?.content.orEmpty().ifBlank { "vanilla" },
            loaderVersion = root["loaderVersion"]?.jsonPrimitive?.content.orEmpty(),
            ramMb = (root["ramMb"]?.jsonPrimitive?.content?.toIntOrNull() ?: 3072).coerceIn(512, 32768),
            jvmArgs = root["jvmArgs"]?.jsonPrimitive?.content.orEmpty(),
            touch = root["touch"]?.jsonPrimitive?.content.orEmpty(),
            mods = mods,
        )
    }

    private val prettyJson = Json { prettyPrint = true }

    fun toPrettyJson(data: InstanceShareData): String {
        val obj = kotlinx.serialization.json.buildJsonObject {
            put("name", data.name)
            put("mcVersion", data.mcVersion)
            put("loader", data.loader)
            put("loaderVersion", data.loaderVersion)
            put("ramMb", data.ramMb)
            put("jvmArgs", data.jvmArgs)
            put("touch", data.touch)
            put("mods", kotlinx.serialization.json.buildJsonArray {
                data.mods.forEach { m ->
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("file", m.file); put("name", m.name); put("version", m.version)
                    })
                }
            })
        }
        return prettyJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), obj)
    }

    private fun escape(s: String): String = buildString {
        for (c in s) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\b' -> append("\\b")
                '\u000c' -> append("\\f")
                else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
            }
        }
    }

    private fun quote(s: String): String = "\"${escape(s)}\""

    private fun encodeBase32(bytes: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                bits -= 5
                sb.append(ALPHABET[(buffer ushr bits) and 0x1f])
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 0x1f])
        return sb.toString()
    }

    private fun decodeBase32(text: String): ByteArray {
        val out = mutableListOf<Byte>()
        var buffer = 0
        var bits = 0
        for (ch in text) {
            val c = when (ch) { 'O' -> '0'; 'I', 'L' -> '1'; else -> ch }
            val v = ALPHABET.indexOf(c)
            require(v >= 0) { "分享码包含非法字符：$ch" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer ushr bits) and 0xff).toByte())
            }
        }
        return out.toByteArray()
    }
}
