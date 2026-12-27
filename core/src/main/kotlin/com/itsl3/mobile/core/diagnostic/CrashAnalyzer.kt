package com.itsl3.mobile.core.diagnostic

data class Diagnosis(
    val ruleId: String,
    val summary: String,
    val evidence: String,
    val suggestions: List<String>,
)

/**
 * 与桌面版 CrashDoctor 对齐规则 ID 的崩溃诊断，额外补充 Android 运行时与图形转译专属规则。
 */
object CrashAnalyzer {
    private data class Rule(
        val id: String,
        val keywords: List<String>,
        val summary: String,
        val suggestions: List<String>,
    )

    private val rules = listOf(
        Rule("JAVA-001", listOf("UnsupportedClassVersionError"),
            "游戏或 Mod 需要更高版本的 Java。",
            listOf("检查实例的 Java 版本：1.16 及以下用 Java 8，1.17~1.20.4 用 Java 17，1.20.5 及以上用 Java 21。",
                "在「我的 → Java 运行时」一键下载对应版本的移动 JRE。")),
        Rule("JAVA-002", listOf("Unsupported major.minor version", "class file version"),
            "Java 版本过旧，无法运行当前内容。",
            listOf("证据行中的 class 版本：52=Java 8，61=Java 17，65=Java 21。",
                "切换到对应版本的 JRE 后再启动。")),
        Rule("JVM-001", listOf("Could not reserve enough space for object heap", "unable to create native thread"),
            "无法为 JVM 分配请求的内存或原生线程。",
            listOf("手机后台占用较高时调小实例最大内存（建议保留 2GB 以上给系统）。",
                "确认使用的是 64 位 ARM（arm64）移动 JRE。")),
        Rule("MEM-001", listOf("OutOfMemoryError"),
            "游戏运行内存不足。",
            listOf("适当提高实例最大内存（建议 3~4 GB），不要超出手机物理可用内存。",
                "光影和高分辨率材质包会显著吃内存，可临时关闭光影排查。")),
        Rule("RT-001", listOf("dlopen failed", "cannot locate symbol", "UnsatisfiedLinkError"),
            "移动运行时原生库加载失败（ABI 或依赖库缺失/不兼容）。",
            listOf("确认设备为 arm64-v8a（或对应 ABI）且运行时组件包与设备架构一致。",
                "在「我的 → Java 运行时」重新下载运行时底座组件包，修复缺失的 .so。",
                "若报错库来自某个 Mod 自带的 native 库，需确认该 Mod 支持 Android 平台。")),
        Rule("RT-002", listOf("SIGSEGV", "Fatal signal 11", "fatal error 11"),
            "原生层段错误（JVM、渲染转译层或 LWJGL 崩溃）。",
            listOf("优先切换渲染器：MobileGlues 崩溃可换 GL4ES 或 ANGLE 对比测试。",
                "导出崩溃日志查看崩溃栈顶部（libmobileglues/libgl4es/libjvm）定位模块。")),
        Rule("GPU-101", listOf("EGL_BAD_MATCH", "MobileGlues", "gl4es", "Failed to create GL context"),
            "图形转译层或 EGL 上下文初始化失败。",
            listOf("在设置中切换渲染器（老版本 MC 推荐 GL4ES，1.17+ 光影推荐 MobileGlues）。",
                "确保设备 GPU 支持 OpenGL ES 3.0 及以上。")),
        Rule("MOD-001", listOf("MissingModsException", "Missing or unsupported mandatory dependencies"),
            "日志显示缺少 Mod 前置。",
            listOf("检查证据行中的 ModID 与要求版本，在「资源」页下载匹配版本的前置 Mod。")),
        Rule("MOD-002", listOf("NoClassDefFoundError", "ClassNotFoundException"),
            "某个类无法加载，常见于前置缺失、Mod 版本不匹配或加载器混用。",
            listOf("核对证据行里报错的包名，找到所属 Mod。",
                "确认 Mod 同时匹配游戏版本与加载器，不要混用 Forge 和 Fabric 文件。")),
        Rule("MOD-003", listOf("MixinApplyError", "Mixin apply failed", "MixinTargetNotFound"),
            "Mod 的 Mixin 注入失败，可能与其他 Mod 或游戏版本冲突。",
            listOf("用二分法停用最近添加的 Mod，确认冲突组合。",
                "确认 Mod 与当前游戏小版本完全一致。")),
        Rule("MOD-004", listOf("DuplicateModsFoundException", "duplicate module"),
            "发现重复 Mod。",
            listOf("删除 mods 目录中同一 Mod 的重复文件，注意 jar 和 jar.disabled 同时存在不会重复。")),
        Rule("FILE-001", listOf("AccessDeniedException", "FileNotFoundException", "FileSystemException"),
            "文件读取或写入被拒绝。",
            listOf("游戏数据保存在应用私有目录可避免存储权限问题；若开启了外部目录隔离请检查目录可写性。")),
        Rule("DISK-001", listOf("No space left on device"),
            "存储空间不足。",
            listOf("清理缓存或卸载不用的运行时版本，保留至少 2 GB 剩余空间。")),
        Rule("GPU-001", listOf("Pixel format not accelerated", "Failed to create OpenGL context"),
            "OpenGL 环境初始化失败。",
            listOf("切换 GL4ES / MobileGlues 渲染器，或检查系统 WebView/GPU 驱动更新。")),
        Rule("GPU-002", listOf("OpenAL initialization failed", "Couldn't open OpenAL"),
            "音频设备初始化失败。",
            listOf("此错误通常不致命，游戏会自动回退无声；若伴随崩溃可检查蓝牙耳机/音频占用。")),
        Rule("NET-001", listOf("Failed to download", "Download failed"),
            "运行库或资源下载失败。",
            listOf("切换下载源（Mojang 官方 / BMCLAPI 镜像）后重试，已校验的文件会自动复用。")),
        Rule("NET-002", listOf("UnknownHostException", "Connection refused", "Connection reset", "Timed out"),
            "网络连接失败。",
            listOf("国内直连建议在下载源设置中选择 BMCLAPI 镜像；联机服务器确认地址与端口。")),
        Rule("AUTH-001", listOf("Invalid session", "InvalidSessionException", "SessionException"),
            "登录会话无效或令牌过期。",
            listOf("微软账号请在账号页重新登录刷新令牌；离线账号无法进入正版验证服务器。")),
        Rule("AUTH-002", listOf("ForbiddenOperationException", "Invalid credentials"),
            "账号凭据校验失败或该账号未拥有 Java 版。",
            listOf("确认登录的微软账号已购买 Minecraft: Java Edition，或稍后再试避免限流。")),
    )

    fun analyze(log: String): List<Diagnosis> {
        if (log.isBlank()) return emptyList()
        val out = mutableListOf<Diagnosis>()
        for (rule in rules) {
            val hit = rule.keywords.firstOrNull { log.contains(it, ignoreCase = false) } ?: continue
            val evidence = evidenceFor(log, rule, hit)
            out += Diagnosis(rule.id, rule.summary, evidence, rule.suggestions)
        }
        return out
    }

    private fun evidenceFor(log: String, rule: Rule, hit: String): String {
        var first = ""
        for (raw in log.lineSequence()) {
            val line = raw.trim()
            val matched = rule.keywords.firstOrNull { line.contains(it) } != null
            if (!matched) continue
            val short = line.take(500)
            if (first.isEmpty()) first = short
            if (rule.id == "MEM-001" && line.contains("Java heap space")) return short
            if (rule.id == "RT-001" && line.contains("UnsatisfiedLinkError")) return short
        }
        return first.ifEmpty { hit }
    }
}
