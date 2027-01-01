package com.itsl3.mobile.core.launch

import com.itsl3.mobile.core.account.Account
import com.itsl3.mobile.core.download.MinecraftDownloader
import com.itsl3.mobile.core.instance.InstanceConfig
import com.itsl3.mobile.core.mojang.VersionSpec
import com.itsl3.mobile.core.rules.RuleEvaluator
import java.io.File
import java.util.Locale

enum class RendererOption(val label: String, val rendererId: String, val libName: String, val eglName: String) {
    MOBILE_GLUES("MobileGlues（推荐 / 光影友好）", "opengles3_mobileglues", "libmobileglues.so", "libmobileglues.so"),
    GL4ES("GL4ES（兼容老版本）", "opengles2", "libgl4es_114.so", ""),
    NG_GL4ES("NG-GL4ES / Krypton（新版 OpenGL3）", "opengles3", "libng_gl4es.so", ""),
}

data class JvmLaunchPlan(
    val instanceId: String,
    val javaHome: String,
    val libJvmPath: String,
    val jvmArgs: List<String>,
    val mainClass: String,
    val programArgs: List<String>,
    val classpath: List<String>,
    val env: Map<String, String>,
    val workingDir: String,
    val logPath: String,
    val lwjglVersion: String = "3.3.3",
    /** 传给 VMLauncher.launchJVM 的完整参数（首项为 bin/java 可执行路径） */
    val jniArgs: List<String> = emptyList(),
    val ldLibraryPath: String = "",
    val dlopenPaths: List<String> = emptyList(),
)

object LaunchPlanBuilder {
    data class RuntimeLayout(
        val javaHome: String,
        val isJava8: Boolean,
        val lwjglComponentDir: String,
        val lwjglVersionDir: String,
        val nativeLibDir: String,
        val cacioDir: String,
        val cacioAgentJar: String,
        val mioWrapperJar: String,
        val resolvConfPath: String,
        val tmpDir: String,
        val userHome: String,
        val screenWidth: Int = 1280,
        val screenHeight: Int = 720,
        val cpuCount: Int = 4,
        val abi: String = "arm64-v8a",
    )

    /**
     * 生成完整 Pojav/ZL2 兼容启动参数与环境变量（纯 JVM 实现，可独立单元测试）。
     * 与 ZL2 对齐要点：补丁 LWJGL jar 置顶 classpath、过滤桌面 LWJGL 库、Cacio AWT、
     * 渲染器/openal/freetype 原生库指向、${classpath} 替换与系统属性覆盖保护。
     */
    fun build(
        spec: VersionSpec,
        instance: InstanceConfig,
        account: Account,
        rootDir: String,
        javaHome: String,
        renderer: RendererOption,
        userJvmArgs: String = instance.jvmArgs,
        width: Int = 1280,
        height: Int = 720,
        layout: RuntimeLayout? = null,
        nativeLibDir: String = layout?.nativeLibDir ?: "/data/app/lib",
        cacio8Dir: String = layout?.cacioDir ?: "/data/cacio8",
        cacio17Dir: String = layout?.cacioDir ?: "/data/cacio17",
        cacio17AgentJar: String = layout?.cacioAgentJar ?: "$cacio17Dir/cacio-agent.jar",
        mioWrapperJar: String = layout?.mioWrapperJar ?: "$rootDir/mio/MioLaunchWrapper.jar",
    ): JvmLaunchPlan {
        val gcMode = instance.gcMode.ifBlank { "auto" }
        val gameDir = if (instance.isolation) "$rootDir/instances/${instance.id}" else rootDir
        val assetsDir = "$rootDir/assets"
        val librariesDir = "$rootDir/libraries"
        val tmpDir = layout?.tmpDir ?: "$rootDir/cache"
        val isJava8 = layout?.isJava8 ?: (spec.javaMajorVersion <= 8)
        val realJavaHome = if (isJava8) "$javaHome/jre" else javaHome
        val screenW = layout?.screenWidth ?: width
        val screenH = layout?.screenHeight ?: height

        val lwjglVersionDir = layout?.lwjglVersionDir ?: detectLwjglComponentDir(spec)
        val lwjglDir = layout?.lwjglComponentDir ?: "$rootDir/components/lwjgl/$lwjglVersionDir"
        val lwjglNativesDir = "$lwjglDir/natives/${layout?.abi ?: "arm64-v8a"}"
        val versionJar = spec.client?.path?.let { "$rootDir/$it" }

        val ctx = RuleEvaluator.Context(osName = "linux", arch = "arm64")
        val mcLibs = mutableListOf<String>()
        for (lib in spec.libraries) {
            if (!lib.isAllowed(ctx) || MinecraftDownloader.isSkippedMobileLibrary(lib.name)) continue
            val art = lib.resolveArtifact() ?: continue
            if (art.path.isBlank()) continue
            mcLibs += File(librariesDir, art.path).absolutePath
        }

        val lwjglJars = File(lwjglDir).listFiles { f -> f.isFile && f.name.endsWith(".jar") }
            ?.sortedBy { f ->
                when (f.name) {
                    "lwjgl.jar" -> 0
                    "lwjgl-$lwjglVersionDir-merged-modules.jar" -> 1
                    "lwjgl-lwjglx.jar" -> 3
                    else -> 2
                }
            }
            ?.filter { isLwjgl2(spec) || it.name != "lwjgl-lwjglx.jar" }
            ?: emptyList()

        val classpath = mutableListOf<String>()
        classpath += lwjglJars.map { it.absolutePath }
        if (mioWrapperJar.isNotBlank()) classpath += mioWrapperJar
        classpath += mcLibs
        if (versionJar != null) classpath += versionJar
        val cpString = classpath.joinToString(":")

        val subs = mapOf(
            "auth_player_name" to account.username,
            "version_name" to spec.id,
            "game_directory" to gameDir,
            "assets_root" to assetsDir,
            "assets_index_name" to spec.assetIndexId,
            "auth_uuid" to account.uuid.replace("-", ""),
            "auth_access_token" to account.accessToken.ifBlank { "0" },
            "auth_session" to account.accessToken.ifBlank { "0" },
            "auth_xuid" to "",
            "clientid" to "",
            "user_type" to if (account.type.name == "MICROSOFT") "msa" else "legacy",
            "version_type" to spec.type,
            "natives_directory" to lwjglNativesDir,
            "library_directory" to librariesDir,
            "classpath_separator" to ":",
            "launcher_name" to "itsl3-mobile",
            "launcher_version" to "0.1.0",
            "classpath" to cpString,
            "game_assets" to "$assetsDir/virtual/legacy",
            "user_properties" to "{}",
            "resolution_width" to screenW.toString(),
            "resolution_height" to screenH.toString(),
        )
        fun substitute(s: String): String {
            var out = s
            for ((k, v) in subs) {
                out = out.replace("\${$k}", v)
            }
            return out
        }

        // 1. Cacio AWT 参数
        val jvmArgs = mutableListOf<String>()
        val cacioDir = layout?.cacioDir ?: if (isJava8) cacio8Dir else cacio17Dir
        val cacioAgent = layout?.cacioAgentJar ?: cacio17AgentJar
        jvmArgs += listOf(
            "-Djava.awt.headless=false",
            "-Dcacio.managed.screensize=${screenW}x${screenH}",
            "-Dcacio.font.fontmanager=sun.awt.X11FontManager",
            "-Dcacio.font.fontscaler=sun.font.FreetypeFontScaler",
            "-Dswing.defaultlaf=javax.swing.plaf.nimbus.NimbusLookAndFeel",
        )
        if (isJava8) {
            jvmArgs += "-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit"
            jvmArgs += "-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment"
        } else {
            jvmArgs += "-Dawt.toolkit=com.github.caciocavallosilano.cacio.ctc.CTCToolkit"
            jvmArgs += "-Djava.awt.graphicsenv=com.github.caciocavallosilano.cacio.ctc.CTCGraphicsEnvironment"
            jvmArgs += "-javaagent:$cacioAgent"
            jvmArgs += listOf(
                "--add-exports=java.desktop/java.awt=ALL-UNNAMED",
                "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt.image=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
                "--add-exports=java.desktop/java.awt.dnd.peer=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt.event=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt.datatransfer=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.font=ALL-UNNAMED",
                "--add-exports=java.base/sun.security.action=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED",
                "--add-opens=java.desktop/java.awt=ALL-UNNAMED",
                "--add-opens=java.desktop/sun.font=ALL-UNNAMED",
                "--add-opens=java.desktop/sun.java2d=ALL-UNNAMED",
                "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
                "--add-opens=java.base/java.net=ALL-UNNAMED",
            )
        }
        val cacioJars = File(cacioDir).listFiles { f -> f.isFile && f.name.endsWith(".jar") }
            ?.sortedBy { it.name }?.joinToString(":") { it.absolutePath } ?: ""
        if (cacioJars.isNotEmpty()) {
            jvmArgs += "-Xbootclasspath/${if (isJava8) "p" else "a"}:$cacioJars"
        }

        // 2. 系统属性（可被用户自定义 -D 覆盖）
        val props = linkedMapOf(
            "java.home" to realJavaHome,
            "java.io.tmpdir" to tmpDir,
            "jna.boot.library.path" to nativeLibDir,
            "user.home" to (layout?.userHome ?: gameDir),
            "user.language" to Locale.getDefault().language.ifBlank { "zh" },
            "user.country" to Locale.getDefault().country.ifBlank { "CN" },
            "user.timezone" to java.util.TimeZone.getDefault().id,
            "os.name" to "Linux",
            "os.version" to "Android",
            "pojav.path.minecraft" to rootDir,
            "pojav.path.private.account" to "$rootDir/accounts",
            "org.lwjgl.vulkan.libname" to "libvulkan.so",
            "org.lwjgl.librarypath" to lwjglNativesDir,
            "glfwstub.windowWidth" to screenW.toString(),
            "glfwstub.windowHeight" to screenH.toString(),
            "glfwstub.initEgl" to "false",
            "ext.net.resolvPath" to (layout?.resolvConfPath ?: "$rootDir/resolv.conf"),
            "log4j2.formatMsgNoLookups" to "true",
            "java.rmi.server.useCodebaseOnly" to "true",
            "com.sun.jndi.rmi.object.trustURLCodebase" to "false",
            "com.sun.jndi.cosnaming.object.trustURLCodebase" to "false",
            "net.minecraft.clientmodname" to "itsl3-mobile",
            "fml.earlyprogresswindow" to "false",
            "fml.ignoreInvalidMinecraftCertificates" to "true",
            "fml.ignorePatchDiscrepancies" to "true",
            "loader.disable_forked_guis" to "true",
            "jdk.lang.Process.launchMechanism" to "FORK",
            "sodium.checks.issue2561" to "false",
            "file.encoding" to "UTF-8",
            "sun.stdout.encoding" to "UTF-8",
            "sun.stderr.encoding" to "UTF-8",
        )

        val userCustomArgs = instance.jvmArgs.ifBlank { userJvmArgs }.splitPreservingQuotes()
        val customKeys = userCustomArgs.filter { it.startsWith("-D") }
            .map { it.removePrefix("-D").substringBefore('=') }.toSet()
        for ((k, v) in props) {
            if (k !in customKeys) jvmArgs += "-D$k=$v"
        }

        // 3. 版本自带 JVM 参数
        var hasClasspathToken = false
        val ldLibPath = ldLibraryPathForJre(javaHome, isJava8, lwjglNativesDir, nativeLibDir)
        for (raw in spec.jvmArguments) {
            if (raw == "-XstartOnFirstThread" || raw == "-d64" || raw == "-d32") continue
            when {
                raw.startsWith("-Djava.library.path=") -> jvmArgs += "-Djava.library.path=$ldLibPath"
                raw.startsWith("-Dorg.lwjgl.opengl.libname") -> continue
                else -> {
                    val resolved = substitute(raw)
                    if (raw.contains("\${classpath}")) hasClasspathToken = true
                    if (resolved.isNotBlank() && !(gcMode != "none" && isGcFlag(resolved))) jvmArgs += resolved
                }
            }
        }

        // 4. 用户参数与内存、原生库参数
        jvmArgs += userCustomArgs.filter { !it.startsWith("-Xmx") && !it.startsWith("-Xms") && !(gcMode != "none" && isGcFlag(it)) }

        // 5. GC 策略（与桌面 LaunchCommandBuilder.cpp 完全一致）
        if (gcMode != "none") {
            val javaMajor = spec.javaMajorVersion
            val isG1 = gcMode != "zgc"
            if (gcMode == "zgc" && javaMajor >= 15) {
                jvmArgs += listOf("-XX:+UnlockExperimentalVMOptions", "-XX:+UseZGC")
                if (javaMajor == 21 || javaMajor == 22) jvmArgs += "-XX:+ZGenerational"
            } else if (isG1 || javaMajor < 15) {
                jvmArgs += "-XX:+UseG1GC"
                if (javaMajor >= 9) {
                    // G1NewSizePercent/G1ReservePercent 属实验性 VM 选项，解锁参数必须先于它们出现
                    jvmArgs += listOf(
                        "-XX:+UnlockExperimentalVMOptions",
                        "-XX:G1NewSizePercent=20", "-XX:G1ReservePercent=20",
                        "-XX:G1HeapRegionSize=32M", "-XX:MaxGCPauseMillis=50",
                    )
                } else if (javaMajor <= 7) {
                    jvmArgs += "-XX:MaxPermSize=512m"
                }
            }
            if (javaMajor >= 24) jvmArgs += listOf("-XX:+UnlockExperimentalVMOptions", "-XX:+UseCompactObjectHeaders")
        }
        // Log4Shell 安全防御参数
        jvmArgs += "-Dlog4j2.formatMsgNoLookups=true"

        jvmArgs += listOf(
            "-Xms${(instance.ramMb / 2).coerceIn(512, instance.ramMb)}M",
            "-Xmx${instance.ramMb}M",
            "-Dorg.lwjgl.openal.libname=$nativeLibDir/libopenal.so",
            "-Dorg.lwjgl.freetype.libname=$lwjglNativesDir/libfreetype.so",
            "-Dorg.lwjgl.spvc.libname=spirv-cross-c-shared",
            "-Dorg.lwjgl.system.allocator=system",
            "-Dorg.lwjgl.opengl.libname=${renderer.libName}",
            "-XX:ActiveProcessorCount=${layout?.cpuCount ?: Runtime.getRuntime().availableProcessors()}",
        )
        if (!hasClasspathToken && "-cp" !in jvmArgs && "-classpath" !in jvmArgs) {
            jvmArgs += listOf("-cp", cpString)
        }
        jvmArgs += spec.mainClass

        val rawGameArgs = spec.gameArguments.map(::substitute).ifEmpty {
            listOf("--username", account.username, "--uuid", account.uuid, "--accessToken", account.accessToken.ifBlank { "0" })
        }
        val programArgs = rawGameArgs.toMutableList()
        if ("--width" !in programArgs) programArgs += listOf("--width", screenW.toString(), "--height", screenH.toString())
        if (instance.serverAddress.isNotBlank() && "--server" !in programArgs) {
            // 桌面 Backend::launch：host 与 port 拆分
            programArgs += listOf("--server", instance.serverAddress.substringBefore(':'), "--port", instance.serverAddress.substringAfter(':', "").ifBlank { "25565" })
        }

        val jniArgs = mutableListOf("$javaHome/bin/java") + jvmArgs + programArgs

        val libSub = detectJavaLibSubdir(javaHome, isJava8)
        val libJvmPath = "$javaHome/$libSub/server/libjvm.so"
        val dlopens = mutableListOf<String>()
        val jreLibRoot = "$javaHome/$libSub"
        for (n in listOf("libjli.so", "libjvm.so", "libfreetype.so", "libverify.so", "libjava.so", "libnet.so", "libnio.so", "libawt.so", "libawt_headless.so", "libfontmanager.so")) {
            val candidate = when {
                n == "libjli.so" && File("$jreLibRoot/jli/$n").isFile -> "$jreLibRoot/jli/$n"
                n == "libjvm.so" -> libJvmPath
                else -> "$jreLibRoot/$n"
            }
            dlopens += candidate
        }
        dlopens += "$nativeLibDir/libopenal.so"

        val env = mutableMapOf(
            "POJAV_NATIVEDIR" to nativeLibDir,
            "POJAV_RENDERER" to renderer.rendererId,
            "LIBGL_ES" to if (renderer == RendererOption.GL4ES) "2" else "3",
            "JAVA_HOME" to realJavaHome,
            "HOME" to gameDir,
            "TMPDIR" to tmpDir,
            "LD_LIBRARY_PATH" to ldLibPath,
            "PATH" to "$javaHome/bin:${System.getenv("PATH") ?: "/system/bin"}",
            "AWTSTUB_WIDTH" to screenW.toString(),
            "AWTSTUB_HEIGHT" to screenH.toString(),
            "ALSOFT_DRIVERS" to "opensl",
            "SDL_OPENGL_LIBRARY" to renderer.libName,
        )
        if (renderer.eglName.isNotEmpty()) {
            env["POJAVEXEC_EGL"] = renderer.eglName
            env["SDL_EGL_LIBRARY"] = "$nativeLibDir/${renderer.eglName}"
        }
        when (renderer) {
            RendererOption.MOBILE_GLUES -> env["LIBGL_EGL"] = "libmobileglues.so"
            RendererOption.GL4ES -> {
                env["LIBGL_MIPMAP"] = "3"
                env["LIBGL_NOERROR"] = "1"
                env["LIBGL_NOINTOVLHACK"] = "1"
                env["LIBGL_NORMALIZE"] = "1"
            }
            RendererOption.NG_GL4ES -> {
                env["LIBGL_USE_MC_COLOR"] = "1"
                env["LIBGL_GL"] = "31"
                env["LIBGL_NORMALIZE"] = "1"
                env["LIBGL_NOERROR"] = "1"
            }
        }

        return JvmLaunchPlan(
            instanceId = instance.id,
            javaHome = javaHome,
            libJvmPath = libJvmPath,
            jvmArgs = jvmArgs.dropLast(1),
            mainClass = spec.mainClass,
            programArgs = programArgs,
            classpath = classpath.distinct(),
            env = env,
            workingDir = gameDir,
            logPath = "$gameDir/logs/latest.log",
            lwjglVersion = lwjglVersionDir,
            jniArgs = jniArgs,
            ldLibraryPath = ldLibPath,
            dlopenPaths = dlopens,
        )
    }

    private fun isLwjgl2(spec: VersionSpec): Boolean {
        val lwjglLib = spec.libraries.firstOrNull {
            it.name.startsWith("org.lwjgl:lwjgl:") || it.name.startsWith("org.lwjgl.lwjgl:lwjgl:")
        } ?: return false
        val ver = lwjglLib.name.substringAfterLast(':')
        return ver.startsWith("2.")
    }

    fun detectLwjglComponentDir(spec: VersionSpec): String {
        val lib = spec.libraries.firstOrNull { it.name.startsWith("org.lwjgl:lwjgl:") } ?: return "3.3.3"
        val ver = lib.name.substringAfterLast(':')
        val parts = ver.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size >= 3) {
            val num = parts[0] * 10000 + parts[1] * 100 + parts[2]
            return if (num >= 30401) "3.4.1" else "3.3.3"
        }
        return "3.3.3"
    }

    fun detectJavaLibSubdir(javaHome: String, isJava8: Boolean): String {
        val base = if (isJava8) "jre/lib" else "lib"
        for (arch in listOf("aarch64", "arm64")) {
            if (File("$javaHome/$base/$arch").isDirectory) return "$base/$arch"
        }
        return base
    }

    private fun ldLibraryPathForJre(javaHome: String, isJava8: Boolean, lwjglNativesDir: String, nativeLibDir: String): String {
        val libSub = detectJavaLibSubdir(javaHome, isJava8).removePrefix("jre/")
        val base = "$javaHome/${if (isJava8) "jre/$libSub" else "lib"}"
        return listOf(
            "$base/jli",
            if (isJava8) "$base/server:$base" else "$base/server",
            lwjglNativesDir,
            nativeLibDir,
            "/system/lib64",
            "/vendor/lib64",
            "/vendor/lib64/hw",
        ).joinToString(":")
    }

    fun findLibJvmPath(javaHome: String): String {
        val candidates = listOf(
            "$javaHome/lib/server/libjvm.so",
            "$javaHome/jre/lib/aarch64/server/libjvm.so",
            "$javaHome/jre/lib/arm64/server/libjvm.so",
            "$javaHome/lib/aarch64/server/libjvm.so",
        )
        return candidates.firstOrNull { File(it).isFile } ?: candidates.first()
    }

    fun applyOptionsTxtOverrides(gameDir: File, width: Int, height: Int) {
        gameDir.mkdirs()
        val f = File(gameDir, "options.txt")
        val map = LinkedHashMap<String, String>()
        if (f.isFile) {
            f.forEachLine { line ->
                val idx = line.indexOf(':')
                if (idx > 0) map[line.substring(0, idx)] = line.substring(idx + 1)
            }
        }
        map["overrideWidth"] = width.toString()
        map["overrideHeight"] = height.toString()
        map["fullscreen"] = "false"
        map["touchscreen"] = "false"
        f.writeText(map.entries.joinToString("\n") { "${it.key}:${it.value}" } + "\n")
    }
}

internal fun String.splitPreservingQuotes(): List<String> {
    val out = mutableListOf<String>()
    val sb = StringBuilder()
    var inQuote = false
    var quoteChar = '"'
    for (ch in this) {
        when {
            ch == '"' || ch == '\'' -> {
                if (inQuote && quoteChar == ch) {
                    inQuote = false; out += sb.toString(); sb.setLength(0)
                } else if (!inQuote) {
                    inQuote = true; quoteChar = ch
                } else sb.append(ch)
            }
            ch.isWhitespace() && !inQuote -> {
                if (sb.isNotEmpty()) { out += sb.toString(); sb.setLength(0) }
            }
            else -> sb.append(ch)
        }
    }
    if (sb.isNotEmpty()) out += sb.toString()
    return out
}

/** 桌面 LaunchCommandBuilder::isGcFlag 同源正则 */
private val gcFlagRegex = Regex("^-XX:(\\+|-)?(Use\\w*GC|ZGenerational|UseCompactObjectHeaders|G1\\w+Percent|G1\\w+Size|MaxGCPauseMillis|MinHeapFreeRatio|MaxHeapFreeRatio)$")
internal fun isGcFlag(arg: String): Boolean = gcFlagRegex.matches(arg)
