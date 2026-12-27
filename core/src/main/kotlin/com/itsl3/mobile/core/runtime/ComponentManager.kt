package com.itsl3.mobile.core.runtime

import com.itsl3.mobile.core.crypto.Ed25519Verifier
import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpTransport
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.Base64

@Serializable
data class ComponentFile(
    val name: String,
    val url: String,
    val sha256: String,
    val size: Long = 0L,
)

@Serializable
data class RuntimeComponent(
    val id: String,
    val kind: String, // jre | lwjgl | renderer | runtime-core
    val javaVersion: Int = 0,
    val abi: String = "arm64-v8a",
    val version: String,
    val archiveType: String = "tar.xz", // tar.xz | none
    val files: List<ComponentFile>,
)

@Serializable
data class ComponentCatalog(
    val components: List<RuntimeComponent> = emptyList(),
)

@Serializable
data class InstalledComponent(
    val id: String,
    val kind: String,
    val javaVersion: Int,
    val abi: String,
    val version: String,
    val installedAt: Long = System.currentTimeMillis(),
)

class ComponentException(message: String) : Exception(message)

class ComponentManager(
    private val rootDir: File,
    private val transport: HttpTransport,
    private val publicKeyHex: String = DEFAULT_RUNTIME_PUBLIC_KEY_HEX,
) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val componentsDir: File get() = File(rootDir, "components")

    /**
     * 解析带 detached 签名的信封格式：{"version":1, "payload":"<base64 JSON>", "signature":"<base64 Ed25519>"}。
     * 签名内容即 payload 解码后的原始字节。
     */
    fun parseSignedCatalog(envelopeJson: String): ComponentCatalog {
        val env = json.parseToJsonElement(envelopeJson).jsonObject
        val payloadB64 = env["payload"]?.jsonPrimitive?.contentOrNullSafe()
            ?: throw ComponentException("运行时清单缺少 payload")
        val payloadBytes = Base64.getDecoder().decode(payloadB64)
        val sigB64 = env["signature"]?.jsonPrimitive?.contentOrNullSafe().orEmpty()
        if (publicKeyHex.isNotBlank()) {
            if (sigB64.isBlank()) throw ComponentException("运行时清单缺少 Ed25519 签名")
            val sig = Base64.getDecoder().decode(sigB64)
            if (!Ed25519Verifier.verify(payloadBytes, sig, publicKeyHex)) {
                throw ComponentException("运行时组件清单签名校验失败，已拒绝使用")
            }
        }
        return json.decodeFromString(ComponentCatalog.serializer(), payloadBytes.decodeToString())
    }

    suspend fun fetchCatalog(url: String): ComponentCatalog {
        val resp = transport.execute(HttpRequest(url = url, headers = mapOf("User-Agent" to "itsl3-mobile-runtime")))
        if (!resp.isSuccess) throw ComponentException("获取运行时组件目录失败（HTTP ${resp.code}）")
        val catalog = parseSignedCatalog(resp.text())
        File(rootDir, "components/catalog.json").apply {
            parentFile?.mkdirs()
            writeText(resp.text())
        }
        return catalog
    }

    fun cachedCatalog(): ComponentCatalog? {
        val f = File(rootDir, "components/catalog.json")
        if (!f.isFile) return null
        return runCatching { parseSignedCatalog(f.readText()) }.getOrNull()
    }

    fun installed(): List<InstalledComponent> {
        val dirs = componentsDir.listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: return emptyList()
        return dirs.mapNotNull { d ->
            val meta = File(d, "component.json")
            if (!meta.isFile) return@mapNotNull null
            runCatching { json.decodeFromString(InstalledComponent.serializer(), meta.readText()) }.getOrNull()
                ?.takeIf { File(d, ".component-ok").isFile }
        }
    }

    fun findInstalledJre(javaMajor: Int, abi: String = "arm64-v8a"): File? =
        installed().firstOrNull { it.kind == "jre" && it.javaVersion == javaMajor && it.abi == abi }
            ?.let { File(componentsDir, it.id) }

    fun isInstalled(id: String): Boolean {
        val d = File(componentsDir, id)
        return File(d, ".component-ok").isFile && File(d, "component.json").isFile
    }

    fun componentDir(id: String): File = File(componentsDir, id)

    suspend fun install(component: RuntimeComponent, onProgress: (Float, String) -> Unit = { _, _ -> }) {
        require(component.id.matches(Regex("[A-Za-z0-9_.-]+"))) { "组件 id 不合法" }
        val cacheDir = File(rootDir, "cache/components/${component.id}").apply { mkdirs() }
        val localFiles = mutableListOf<File>()
        for ((idx, f) in component.files.withIndex()) {
            val target = File(cacheDir, f.name)
            if (!target.isFile || target.length() != f.size || sha256Hex(target) != f.sha256) {
                onProgress(0.05f + 0.55f * (idx.toFloat() / component.files.size), "下载 ${f.name}")
                val tmp = File(cacheDir, f.name + ".part")
                tmp.delete()
                val ins = transport.openStream(f.url)
                ins.use { input -> tmp.outputStream().use { out -> input.copyTo(out, 128 * 1024) } }
                val actualSha = sha256Hex(tmp)
                if (actualSha != f.sha256) {
                    tmp.delete()
                    throw ComponentException("${f.name} SHA-256 校验失败")
                }
                if (target.exists()) target.delete()
                check(tmp.renameTo(target)) { "无法保存缓存文件 ${f.name}" }
            }
            localFiles.add(target)
        }

        onProgress(0.65f, "正在解压并安装组件")
        val tmpDir = File(componentsDir, ".tmp-${component.id}")
        tmpDir.deleteRecursively()
        tmpDir.mkdirs()
        try {
            if (component.archiveType == "tar.xz") {
                for (file in localFiles) {
                    extractTarXz(file.inputStream(), tmpDir)
                }
            } else {
                localFiles.forEach { src -> src.copyTo(File(tmpDir, src.name), overwrite = true) }
            }
            val destDir = File(componentsDir, component.id)
            destDir.deleteRecursively()
            tmpDir.renameTo(destDir)
            File(destDir, ".component-ok").writeText(System.currentTimeMillis().toString())
            File(destDir, "component.json").writeText(
                json.encodeToString(
                    InstalledComponent.serializer(),
                    InstalledComponent(
                        id = component.id,
                        kind = component.kind,
                        javaVersion = component.javaVersion,
                        abi = component.abi,
                        version = component.version,
                    ),
                ),
            )
            onProgress(1f, "安装完成")
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    fun deleteComponent(id: String) {
        File(componentsDir, id).deleteRecursively()
    }

    /** 解压 tar.xz 并处理 zip-slip、符号链接与可执行权限。 */
    internal fun extractTarXz(input: InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        TarArchiveInputStream(XZCompressorInputStream(BufferedInputStream(input))).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val outFile = File(canonicalDest, entry.name).canonicalFile
                if (outFile != canonicalDest && !outFile.path.startsWith(canonicalDest.path + File.separator)) {
                    throw ComponentException("压缩包包含非法越界路径：${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else if (entry.isSymbolicLink) {
                    // 禁止绝对链接或指向解压根目录之外的相对链接，防止后续文件写入穿透符号链接逃逸
                    val target = entry.linkName
                    if (target.startsWith("/")) {
                        throw ComponentException("压缩包包含绝对路径符号链接：${entry.name} -> $target")
                    }
                    val resolvedLink = outFile.parentFile!!.canonicalFile.resolve(target).canonicalFile
                    if (resolvedLink != canonicalDest && !resolvedLink.path.startsWith(canonicalDest.path + File.separator)) {
                        throw ComponentException("压缩包包含越界符号链接：${entry.name} -> $target")
                    }
                    outFile.parentFile?.mkdirs()
                    outFile.delete()
                    runCatching {
                        Files.createSymbolicLink(outFile.toPath(), Paths.get(target))
                    }
                } else if (entry.isFile) {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out -> tar.copyTo(out, 64 * 1024) }
                    if (entry.name.contains("/bin/") || entry.name.endsWith(".so") || outFile.name.endsWith("jexec")) {
                        outFile.setExecutable(true, false)
                    }
                }
            }
        }
    }

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        /** 与桌面版一致的官方签名公钥 hex，用于校验官方分发的移动运行时组件清单。 */
        const val DEFAULT_RUNTIME_PUBLIC_KEY_HEX = "b0b845445b126efdb6e13e6f1736dec7422096bc8f4dab764c3de89a076e9fdf"

        fun canonicalEnvelopePayload(catalog: ComponentCatalog): ByteArray =
            Json { encodeDefaults = true }.encodeToString(ComponentCatalog.serializer(), catalog)
                .toByteArray(Charsets.UTF_8)
    }
}

private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull() =
    (this as? kotlinx.serialization.json.JsonPrimitive)

private fun kotlinx.serialization.json.JsonElement?.contentOrNullSafe(): String? =
    this?.jsonPrimitiveOrNull()?.content?.takeIf { it != "null" }
