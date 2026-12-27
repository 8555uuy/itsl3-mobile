package com.itsl3.mobile.runtime

import android.content.Context
import com.itsl3.mobile.AppPaths
import com.itsl3.mobile.core.launch.LaunchPlanBuilder
import com.itsl3.mobile.core.net.HttpTransport
import com.itsl3.mobile.core.runtime.ComponentManager
import com.itsl3.mobile.core.runtime.RuntimeComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 管理从签名运行时源下载的 Android JRE（Java 8 / 17 / 21）。
 * 安装流程：Ed25519 清单验签 -> 下载 tar.xz 并校验 SHA-256 -> 双层 tar.xz 顺序合并解压 ->
 * libunpack200 解包 .pack（JDK8） -> 补齐 libawt_xawt/libjsound -> 字体库别名处理。
 */
class JreRuntimeManager(
    private val context: Context,
    private val transport: HttpTransport,
    val catalogUrl: String = DEFAULT_CATALOG_URL,
) {
    private val mcRoot: File get() = AppPaths.mcRoot(context)
    val componentManager = ComponentManager(mcRoot, transport)

    suspend fun catalog(forceRefresh: Boolean = false): List<RuntimeComponent> = withContext(Dispatchers.IO) {
        val cached = componentManager.cachedCatalog()
        if (!forceRefresh && cached != null && cached.components.isNotEmpty()) return@withContext cached.components
        componentManager.fetchCatalog(catalogUrl).components
    }

    fun installedJavaMajors(): Set<Int> =
        componentManager.installed()
            .filter { it.kind == "jre" && File(File(mcRoot, "components"), it.id).resolve(".post-ok").isFile }
            .map { it.javaVersion }.toSet()

    fun findReadyJre(javaMajor: Int): File? {
        val m = componentManager.findInstalledJre(javaMajor) ?: return null
        if (!m.resolve(".post-ok").isFile) return null
        val libSub = LaunchPlanBuilder.detectJavaLibSubdir(m.absolutePath, javaMajor <= 8)
        return if (File(m, "$libSub/server/libjvm.so").isFile) m else null
    }

    suspend fun ensureJre(javaMajor: Int, onProgress: (Float, String) -> Unit = { _, _ -> }): File =
        withContext(Dispatchers.IO) {
            findReadyJre(javaMajor)?.let {
                onProgress(1f, "Java $javaMajor 运行时已就绪")
                return@withContext it
            }
            val items = catalog(forceRefresh = false)
            val comp = items.firstOrNull { it.kind == "jre" && it.javaVersion == javaMajor }
                ?: items.firstOrNull { it.kind == "jre" && it.javaVersion == 17 }
                ?: throw IllegalStateException("运行时目录中没有可用的 JRE $javaMajor")
            componentManager.install(comp, onProgress)
            postPrepare(componentManager.componentDir(comp.id), comp.javaVersion, onProgress)
            findReadyJre(javaMajor) ?: throw IllegalStateException("JRE $javaMajor 安装后校验失败（未找到 libjvm.so）")
        }

    suspend fun installSpecific(comp: RuntimeComponent, onProgress: (Float, String) -> Unit = { _, _ -> }): File =
        withContext(Dispatchers.IO) {
            componentManager.install(comp, onProgress)
            postPrepare(componentManager.componentDir(comp.id), comp.javaVersion, onProgress)
            componentManager.componentDir(comp.id)
        }

    private fun postPrepare(jreDir: File, javaMajor: Int, onProgress: (Float, String) -> Unit) {
        val is8 = javaMajor <= 8
        val libSub = LaunchPlanBuilder.detectJavaLibSubdir(jreDir.absolutePath, is8) // jre/lib or lib/...
        val libDir = File(jreDir, if (is8) libSub else libSub).apply { mkdirs() }
        val nativeLibDir = AppPaths.nativeLibDir(context)

        // 1. libunpack200 解包 JDK8 的 .pack 文件
        val unpackBin = File(nativeLibDir, "libunpack200.so")
        val packs = jreDir.walkTopDown().filter { it.isFile && it.name.endsWith(".pack") }.toList()
        if (packs.isNotEmpty() && unpackBin.isFile) {
            onProgress(0.8f, "正在使用 unpack200 还原 ${packs.size} 个压缩 jar…")
            unpackBin.setExecutable(true, false)
            for (p in packs) {
                val dest = File(p.parentFile, p.name.removeSuffix(".pack"))
                runCatching {
                    val pb = ProcessBuilder(unpackBin.absolutePath, "-r", p.absolutePath, dest.absolutePath)
                        .directory(File(nativeLibDir))
                        .redirectErrorStream(true)
                    val proc = pb.start()
                    proc.inputStream.close()
                    val code = proc.waitFor()
                    if (code == 0 && dest.isFile) p.delete()
                }
            }
        }

        // 2. 字体库与 AWT/声音原生桥补齐
        val ft6 = File(libDir, "libfreetype.so.6")
        val ft = File(libDir, "libfreetype.so")
        if (ft6.exists() && (!ft.exists() || ft.length() != ft6.length())) {
            ft.delete()
            ft6.renameTo(ft)
        }
        for (name in listOf("libawt_xawt.so", "libjsound.so")) {
            val src = File(nativeLibDir, name)
            if (src.isFile) {
                val dst = File(libDir, name)
                src.copyTo(dst, overwrite = true)
                dst.setReadable(true, false)
                dst.setExecutable(true, false)
            }
        }
        // 确保 .so 可执行可读权限（Android 15 对 dlopen 权限要求）
        libDir.walkTopDown().filter { it.isFile && it.name.endsWith(".so") }.forEach {
            it.setReadable(true, false)
            it.setExecutable(true, false)
        }
        File(jreDir, "bin/java").setExecutable(true, false)
        File(jreDir, ".post-ok").writeText(System.currentTimeMillis().toString())
        onProgress(1f, "Java $javaMajor 运行时安装完成")
    }

    companion object {
        const val DEFAULT_CATALOG_URL =
            "https://github.com/8555uuy/itsl3-mobile/releases/download/runtime-components-v1/catalog.json"
    }
}
