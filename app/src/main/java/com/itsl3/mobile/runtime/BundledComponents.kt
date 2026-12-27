package com.itsl3.mobile.runtime

import android.content.Context
import com.itsl3.mobile.AppPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest

/**
 * 将 APK assets 中预置的补丁 LWJGL（3.3.3 / 3.4.1）、Cacio、MioLaunchWrapper 解包到 filesDir。
 * 解包前校验 LWJGL manifest.json 中声明的每个文件 SHA-1（从已解包目录校验）。
 */
object BundledComponents {
    private const val BUNDLE_VERSION = "2.9.3-lwjgl331-341"

    suspend fun ensureUnpacked(context: Context, onProgress: (String) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val root = AppPaths.bundleRoot(context)
            val marker = File(root, ".bundle-version")
            val ready = marker.isFile && marker.readText() == BUNDLE_VERSION &&
                File(root, "lwjgl/3.3.3/lwjgl.jar").isFile &&
                File(root, "lwjgl/3.4.1/lwjgl.jar").isFile
            if (ready) return@withContext root

            val tmp = File(context.filesDir, "bundled-components.tmp")
            tmp.deleteRecursively()
            tmp.mkdirs()
            onProgress("正在释放补丁 LWJGL 与兼容组件…")
            copyNode(context, "components", tmp)

            onProgress("正在校验 LWJGL 组件完整性（SHA-1）…")
            for (v in listOf("3.3.3", "3.4.1")) {
                val dir = File(tmp, "lwjgl/$v")
                val check = verifyLwjglManifest(dir)
                if (!check.ok) throw IllegalStateException("内置 LWJGL $v 校验失败：${check.badFiles.joinToString()}")
            }

            root.deleteRecursively()
            if (!tmp.renameTo(root)) throw IllegalStateException("内置组件目录迁移失败")
            File(root, ".bundle-version").writeText(BUNDLE_VERSION)
            root
        }

    fun verifyLwjglManifest(dir: File): LwjglManifestCheck {
        val manifest = File(dir, "manifest.json")
        if (!manifest.isFile) return LwjglManifestCheck(false, listOf("manifest.json 缺失"))
        val root = runCatching { Json.parseToJsonElement(manifest.readText()).jsonObject }.getOrNull()
            ?: return LwjglManifestCheck(false, listOf("manifest.json 解析失败"))
        val bad = mutableListOf<String>()
        val arr = root["files"]?.jsonArray ?: return LwjglManifestCheck(false, listOf("manifest.files 缺失"))
        for (el in arr) {
            val o = el.jsonObject
            val rel = o["path"]?.jsonPrimitive?.content ?: continue
            if (rel.startsWith("natives/") && !rel.startsWith("natives/arm64-v8a/")) continue
            val expected = o["sha1"]?.jsonPrimitive?.content.orEmpty()
            val f = File(dir, rel)
            if (!f.isFile || sha1Hex(f) != expected) bad += rel
        }
        return LwjglManifestCheck(bad.isEmpty(), bad)
    }

    data class LwjglManifestCheck(val ok: Boolean, val badFiles: List<String>)

    fun sha1Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun copyNode(context: Context, assetPath: String, dest: File) {
        val list = context.assets.list(assetPath)
        val isFile = try {
            context.assets.open(assetPath).use { true }
            true
        } catch (_: Exception) {
            false
        }
        if (isFile) {
            dest.parentFile?.mkdirs()
            context.assets.open(assetPath).use { input -> dest.outputStream().use { out -> input.copyTo(out) } }
        } else {
            dest.mkdirs()
            for (c in list.orEmpty()) copyNode(context, "$assetPath/$c", File(dest, c))
        }
    }
}
