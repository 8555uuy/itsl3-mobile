package com.itsl3.mobile.runtime

import android.content.Context
import com.itsl3.mobile.AppPaths
import com.itsl3.mobile.core.account.Account
import com.itsl3.mobile.core.account.AccountType
import com.itsl3.mobile.core.download.MinecraftDownloader
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.instance.InstanceConfig
import com.itsl3.mobile.core.launch.JvmLaunchPlan
import com.itsl3.mobile.core.launch.LaunchPlanBuilder
import com.itsl3.mobile.core.launch.RendererOption
import com.itsl3.mobile.core.mojang.VersionSpec
import com.itsl3.mobile.desktop.DesktopPaths
import com.itsl3.mobile.desktop.DesktopAccountStore
import com.itsl3.mobile.desktop.InstanceRepository
import java.io.File

data class PreparedGame(
    val instance: InstanceConfig,
    val account: Account,
    val spec: VersionSpec,
    val gameDir: File,
    val jreDir: File,
    val plan: JvmLaunchPlan,
)

/**
 * 启动流程：实例与账号直接来自桌面同源层（instance.ini / accounts.json，与电脑版数据完全互通），
 * 下载与 JRE 复用 core 引擎（写入桌面同一 versions/libraries/assets/runtimes 布局）。
 */
class AndroidGameRunner(
    private val context: Context,
    private val transport: OkHttpTransport,
) {
    val desktopPaths = DesktopPaths(context).also { it.migrateLegacyIfNeeded() }
    val mcRoot: File get() = desktopPaths.dataRoot
    val instanceRepository = InstanceRepository(desktopPaths)
    val accountStore = DesktopAccountStore(desktopPaths)
    val jreManager = JreRuntimeManager(context, transport)

    private fun desktopToCoreAccount(a: com.itsl3.mobile.desktop.DesktopAccount): Account = Account(
        id = a.id,
        username = a.name,
        uuid = a.uuid,
        type = when (a.type.lowercase()) {
            "microsoft" -> AccountType.MICROSOFT
            else -> AccountType.OFFLINE
        },
        accessToken = a.token,
        refreshToken = a.refreshToken,
    )

    suspend fun prepare(
        instanceId: String,
        renderer: RendererOption,
        sourceMode: DownloadSourceMode,
        width: Int,
        height: Int,
        onProgress: (Float, String) -> Unit,
    ): PreparedGame {
        onProgress(0.03f, "正在释放内置补丁 LWJGL 组件…")
        val bundleRoot = BundledComponents.ensureUnpacked(context)

        val item = instanceRepository.get(instanceId)
            ?: throw IllegalStateException("实例 $instanceId 不存在或已被删除")
        val inst = InstanceConfig(
            id = item.id,
            name = item.name,
            versionId = item.id,
            mcVersion = item.gameVersion,
            loader = item.loader,
            loaderVersion = item.loaderVersion,
            ramMb = item.memoryMb,
            gcMode = item.gcMode,
            jvmArgs = item.jvmArgs,
            isolation = item.isolated,
            touchPresetId = item.touchPresetId,
            lastPlayedAt = item.lastPlayedAt,
            serverAddress = item.serverAddress,
        )
        val account = accountStore.current()?.let(::desktopToCoreAccount)
            ?: AccountRepositoryCompat.createOffline("Steve")

        val dl = MinecraftDownloader(mcRoot, transport, sourceMode)
        onProgress(0.06f, "正在检查版本 JSON 与客户端完整性…")
        var spec = dl.loadCachedSpec(inst.versionId)
        val clientReady = spec?.client?.let { File(mcRoot, it.path).isFile } == true
        if (spec == null || !clientReady) {
            if (inst.loader in listOf("fabric", "quilt") && inst.loaderVersion.isNotBlank() && inst.mcVersion.isNotBlank()) {
                val mcEntry = dl.fetchManifest().versions.firstOrNull { it.id == inst.mcVersion }
                if (mcEntry != null) dl.loadAndResolveSpec(mcEntry)
                val profile = com.itsl3.mobile.core.loader.FabricSupport(transport).fetchProfile(inst.mcVersion, inst.loaderVersion)
                spec = dl.installVersion(inst.versionId, profile, manifestEntryForParent = mcEntry) { p ->
                    val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                    onProgress(0.08f + 0.34f * r, "下载游戏文件：${p.stage}（${p.completedTasks}/${p.totalTasks}）")
                }
            } else {
                val mcVersion = inst.mcVersion.ifBlank { inst.versionId }
                val manifest = dl.fetchManifest()
                val entry = manifest.versions.firstOrNull { it.id == mcVersion }
                    ?: throw IllegalStateException("版本清单中找不到 MC $mcVersion")
                val resolved = dl.loadAndResolveSpec(entry)
                spec = dl.installResolvedSpec(resolved) { p ->
                    val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                    onProgress(0.08f + 0.34f * r, "下载游戏文件：${p.stage}（${p.completedTasks}/${p.totalTasks}）")
                }
            }
        }
        val resolvedSpec = checkNotNull(spec)

        val javaMajor = when (resolvedSpec.javaMajorVersion) {
            8, 17, 21 -> resolvedSpec.javaMajorVersion
            else -> if (resolvedSpec.javaMajorVersion < 17) 17 else 21
        }
        val jreDir = jreManager.ensureJre(javaMajor) { f, msg ->
            onProgress(0.42f + 0.48f * f, msg)
        }

        val gameDir = desktopPaths.instanceRunDir(inst.id).apply { mkdirs() }
        // DNS 配置（避免 Java 在 Android 上解析不到系统 DNS）
        val resolvFile = File(mcRoot, "resolv.conf")
        runCatching {
            resolvFile.writeText("nameserver 223.5.5.5\nnameserver 119.29.29.29\nnameserver 1.1.1.1\n")
        }

        val lwjglVer = LaunchPlanBuilder.detectLwjglComponentDir(resolvedSpec)
        val lwjglCompDir = File(bundleRoot, "lwjgl/$lwjglVer")
        val isJava8 = javaMajor <= 8
        val cacioDir = File(bundleRoot, if (isJava8) "caciocavallo" else "caciocavallo17")

        LaunchPlanBuilder.applyOptionsTxtOverrides(gameDir, width, height)

        val layout = LaunchPlanBuilder.RuntimeLayout(
            javaHome = jreDir.absolutePath,
            isJava8 = isJava8,
            lwjglComponentDir = lwjglCompDir.absolutePath,
            lwjglVersionDir = lwjglVer,
            nativeLibDir = AppPaths.nativeLibDir(context),
            cacioDir = cacioDir.absolutePath,
            cacioAgentJar = File(bundleRoot, "caciocavallo17/cacio-agent.jar").absolutePath,
            mioWrapperJar = File(bundleRoot, "launcher/MioLaunchWrapper.jar").absolutePath,
            resolvConfPath = resolvFile.absolutePath,
            tmpDir = AppPaths.cacheTmp(context).absolutePath,
            userHome = gameDir.absolutePath,
            screenWidth = width,
            screenHeight = height,
            cpuCount = Runtime.getRuntime().availableProcessors(),
        )
        val plan = LaunchPlanBuilder.build(
            spec = resolvedSpec,
            instance = inst,
            account = account,
            rootDir = mcRoot.absolutePath,
            javaHome = jreDir.absolutePath,
            renderer = renderer,
            width = item.width.takeIf { it > 0 } ?: width,
            height = item.height.takeIf { it > 0 } ?: height,
            layout = layout,
        )
        instanceRepository.touchLastPlayed(inst.id)
        onProgress(0.95f, "正在初始化原生渲染与 JVM 桥接…")
        return PreparedGame(inst, account, resolvedSpec, gameDir, jreDir, plan)
    }
}

/** 离线账号兜底（经桌面规则生成合法离线 UUID） */
private object AccountRepositoryCompat {
    fun createOffline(name: String): Account {
        val md5 = java.security.MessageDigest.getInstance("MD5")
            .digest(name.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
        return Account(id = "offline-$name", username = name, uuid = com.itsl3.mobile.corebridge.ItsL3Core.offlineUuidFromMd5Hex(md5), type = AccountType.OFFLINE)
    }
}
