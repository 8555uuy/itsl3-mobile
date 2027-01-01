package com.itsl3.mobile.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.download.MinecraftDownloader
import com.itsl3.mobile.corebridge.ItsL3Core
import com.itsl3.mobile.core.mojang.VersionManifestEntry
import com.itsl3.mobile.core.runtime.RuntimeComponent
import com.itsl3.mobile.data.SettingsStore
import com.itsl3.mobile.desktop.AuthService
import com.itsl3.mobile.desktop.ContentItem
import com.itsl3.mobile.desktop.ContentService
import com.itsl3.mobile.desktop.ContentVersion
import com.itsl3.mobile.desktop.DesktopAccount
import com.itsl3.mobile.desktop.DesktopAccountStore
import com.itsl3.mobile.desktop.DesktopPaths
import com.itsl3.mobile.desktop.DownloadEngine
import com.itsl3.mobile.desktop.GameRepairService
import com.itsl3.mobile.desktop.InstanceExtraService
import com.itsl3.mobile.desktop.InstanceItem
import com.itsl3.mobile.desktop.InstanceRepository
import com.itsl3.mobile.desktop.ModEntry
import com.itsl3.mobile.desktop.ModService
import com.itsl3.mobile.desktop.UpdateService
import com.itsl3.mobile.runtime.AndroidGameRunner
import com.itsl3.mobile.runtime.GameActivity
import com.itsl3.mobile.runtime.JreRuntimeManager
import com.itsl3.mobile.runtime.OkHttpTransport
import com.itsl3.mobile.terracotta.TerracottaService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class AppTask(
    val id: String,
    val title: String,
    val progress: Float? = null,
    val status: String = "排队中",
    val done: Boolean = false,
    val failed: Boolean = false,
)

data class CrashSummary(val time: Long, val exitCode: Int, val summaries: List<String>)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    val transport = OkHttpTransport()
    val desktopPaths = DesktopPaths(context).also { it.migrateLegacyIfNeeded() }
    val mcRoot: File get() = desktopPaths.dataRoot
    val repo = InstanceRepository(desktopPaths)
    val accountStore = DesktopAccountStore(desktopPaths)
    val settings = SettingsStore(context)
    val jreManager = JreRuntimeManager(context, transport)
    private val engine = DownloadEngine(transport.client)
    private val installer = com.itsl3.mobile.desktop.VersionInstallService(context, desktopPaths, engine, jreManager)
    private val content = ContentService(context, engine)
    private val mods = ModService(desktopPaths, engine)
    private val extras = InstanceExtraService(desktopPaths, repo, installer, engine)
    private val repairer = GameRepairService(desktopPaths, engine)
    val auth = AuthService(desktopPaths, accountStore, engine)
    val updateService = UpdateService(desktopPaths, engine)
    private val downloader get() = MinecraftDownloader(mcRoot, transport, settings.sourceMode)

    private val _accounts = MutableStateFlow<List<DesktopAccount>>(emptyList())
    val accounts: StateFlow<List<DesktopAccount>> = _accounts.asStateFlow()

    private val _currentAccount = MutableStateFlow<DesktopAccount?>(null)
    val currentAccount: StateFlow<DesktopAccount?> = _currentAccount.asStateFlow()

    private val _instances = MutableStateFlow<List<InstanceItem>>(emptyList())
    val instances: StateFlow<List<InstanceItem>> = _instances.asStateFlow()

    private val _selectedInstance = MutableStateFlow<InstanceItem?>(null)
    val selectedInstance: StateFlow<InstanceItem?> = _selectedInstance.asStateFlow()

    private val _tasks = MutableStateFlow<List<AppTask>>(emptyList())
    val tasks: StateFlow<List<AppTask>> = _tasks.asStateFlow()

    private val _installedJava = MutableStateFlow<Set<Int>>(emptySet())
    val installedJava: StateFlow<Set<Int>> = _installedJava.asStateFlow()

    private val _runtimeComponents = MutableStateFlow<List<RuntimeComponent>>(emptyList())
    val runtimeComponents: StateFlow<List<RuntimeComponent>> = _runtimeComponents.asStateFlow()

    private val _manifestVersions = MutableStateFlow<List<VersionManifestEntry>>(emptyList())
    val manifestVersions: StateFlow<List<VersionManifestEntry>> = _manifestVersions.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ContentItem>>(emptyList())
    val searchResults: StateFlow<List<ContentItem>> = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _deviceCode = MutableStateFlow<String?>(null)
    val deviceCode: StateFlow<String?> = _deviceCode.asStateFlow()

    private val _deviceCodeUrl = MutableStateFlow("")
    val deviceCodeUrl: StateFlow<String> = _deviceCodeUrl.asStateFlow()

    private val _msLoggingIn = MutableStateFlow(false)
    val msLoggingIn: StateFlow<Boolean> = _msLoggingIn.asStateFlow()

    private val _fabricLoaders = MutableStateFlow<List<String>>(emptyList())
    val fabricLoaders: StateFlow<List<String>> = _fabricLoaders.asStateFlow()

    private val _crashSummary = MutableStateFlow<CrashSummary?>(null)
    val crashSummary: StateFlow<CrashSummary?> = _crashSummary.asStateFlow()

    private val _instanceMods = MutableStateFlow<List<ModEntry>>(emptyList())
    val instanceMods: StateFlow<List<ModEntry>> = _instanceMods.asStateFlow()

    private val _instanceVersionsOk = MutableStateFlow<Set<String>>(emptySet())
    val instanceVersionsOk: StateFlow<Set<String>> = _instanceVersionsOk.asStateFlow()

    // 资源中心
    private val _contentSource = MutableStateFlow("modrinth")
    val contentSource: StateFlow<String> = _contentSource.asStateFlow()

    // 应用内公告与更新
    private val _announcements = MutableStateFlow<List<UpdateService.Announcement>>(emptyList())
    val announcements: StateFlow<List<UpdateService.Announcement>> = _announcements.asStateFlow()

    private val _latestUpdate = MutableStateFlow<UpdateService.UpdateManifest?>(null)

    // 桌面 VersionRepository::probeLoaders 同源：Fabric/Quilt/Forge/NeoForge 可用性探测
    data class LoaderProbe(val game: String, val fabric: String, val quilt: String, val forge: String, val neoforge: String)

    private val _loaderProbe = MutableStateFlow<LoaderProbe?>(null)
    val loaderProbe: StateFlow<LoaderProbe?> = _loaderProbe.asStateFlow()

    private val _loaderProbeBusy = MutableStateFlow(false)
    val loaderProbeBusy: StateFlow<Boolean> = _loaderProbeBusy.asStateFlow()

    private var probeGeneration = 0

    data class DiagItem(val ruleId: String, val summary: String, val evidence: String, val suggestions: List<String>)
    val latestUpdate: StateFlow<UpdateService.UpdateManifest?> = _latestUpdate.asStateFlow()

    // 联机
    val terracotta get() = TerracottaService

    init {
        runCatching { refreshAll() }.onFailure { android.util.Log.e("ItsL3", "init refresh failed", it) }
        runCatching { loadManifestQuietly() }.onFailure { android.util.Log.e("ItsL3", "manifest load failed", it) }
        refreshAnnouncements()
        checkUpdateQuietly()
    }

    fun refreshAll() {
        accountStore.load()
        _accounts.value = accountStore.list()
        _currentAccount.value = accountStore.current()
        val list = repo.list()
        _instances.value = list
        val selId = settings.selectedInstanceId
        _selectedInstance.value = list.firstOrNull { it.id == selId } ?: list.firstOrNull().also {
            settings.selectedInstanceId = it?.id
        }
        _installedJava.value = jreManager.installedJavaMajors()
        refreshMods(_selectedInstance.value)
        refreshCrashReport()
        updateInstanceVersionsOk()
    }

    private fun updateInstanceVersionsOk() {
        val ok = mutableSetOf<String>()
        for (inst in _instances.value) {
            val vDir = desktopPaths.versionJsonFile(inst.id)
            val mc = inst.gameVersion.ifBlank { inst.id }
            val mcJar = desktopPaths.versionJarFile(mc)
            if (vDir.isFile || mcJar.isFile) ok.add(inst.id)
        }
        _instanceVersionsOk.value = ok
    }

    fun refreshCrashReport() {
        val f = File(context.filesDir, "last-crash.json")
        if (!f.isFile) { _crashSummary.value = null; return }
        _crashSummary.value = runCatching {
            val o = org.json.JSONObject(f.readText())
            val items = o.optJSONArray("items")
            val list = mutableListOf<String>()
            if (items != null) for (i in 0 until items.length()) list.add(items.getJSONObject(i).optString("summary"))
            CrashSummary(o.optLong("time"), o.optInt("exitCode"), list)
        }.getOrNull()
    }

    fun clearCrashReport() {
        File(context.filesDir, "last-crash.json").delete()
        _crashSummary.value = null
    }

    fun consumeToast() { _toast.value = null }
    fun showToast(msg: String) { toast(msg) }
    private fun toast(msg: String) { _toast.value = msg }

    /** core 的 DownloadSourceMode → 桌面同源服务字符串（official/mirror） */
    private fun sm(): String = settings.downloadSource

    // ---------- 账号（accounts.json 与桌面互通） ----------
    fun addOfflineAccount(username: String) {
        val clean = username.trim()
        if (!com.itsl3.mobile.corebridge.ItsL3Core.offlineIsValidName(clean)) {
            toast("离线用户名需为 1~16 位字母、数字或下划线")
            return
        }
        val r = accountStore.addOffline(clean)
        toast(if (r.isSuccess) "已创建并切换到离线账号 $clean" else "创建失败：${r.exceptionOrNull()?.message}")
        refreshAll()
    }

    fun selectAccount(id: String) {
        accountStore.setCurrent(id)
        refreshAll()
    }

    fun removeAccount(id: String) {
        accountStore.remove(id)
        refreshAll()
    }

    /** 微软登录：直接复用桌面 kMsClientId，开箱即用，无需用户填 clientId */
    fun startMicrosoftLogin(clientId: String = "") {
        if (_msLoggingIn.value) return
        _msLoggingIn.value = true
        viewModelScope.launch {
            try {
                val session = auth.startMicrosoftLogin()
                _deviceCode.value = session.userCode
                _deviceCodeUrl.value = session.verificationUri
                val acc = auth.pollAndCompleteMicrosoft(session) { msg -> _deviceCode.value = if (msg.done) null else _deviceCode.value }
                toast("微软账号 ${acc.name} 登录成功")
            } catch (e: Exception) {
                toast("微软登录未完成：${e.message ?: "已取消或超时"}")
            } finally {
                _msLoggingIn.value = false
                _deviceCode.value = null
                refreshAll()
            }
        }
    }

    fun cancelMicrosoftUi() {
        _deviceCode.value = null
    }

    /** authlib-injector 外置登录 */
    fun addExternalAccount(server: String, username: String, password: String) {
        viewModelScope.launch {
            try {
                val acc = auth.authenticateExternal(server, username, password, "")
                refreshAll()
                toast("外置账号 ${acc.name} 登录成功（${acc.server}）")
            } catch (e: Exception) {
                toast("外置登录失败：${e.message}")
            }
        }
    }

    // ---------- 实例 ----------
    fun selectInstance(id: String) {
        settings.selectedInstanceId = id
        _selectedInstance.value = repo.get(id)
        refreshMods(_selectedInstance.value)
    }

    fun loadManifest(onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            try {
                val m = downloader.fetchManifest()
                _manifestVersions.value = m.versions
                toast("已获取版本清单：最新正式版 ${m.release} / 快照 ${m.snapshot}")
                onDone?.invoke()
            } catch (e: Exception) {
                toast("获取版本清单失败：${e.message}")
            }
        }
    }

    private fun loadManifestQuietly() {
        viewModelScope.launch {
            runCatching { downloader.fetchManifest() }.onSuccess { _manifestVersions.value = it.versions }
        }
    }

    fun createInstance(
        name: String,
        mcVersion: String,
        loader: String = "vanilla",
        loaderVersion: String = "",
        ramMb: Int = settings.defaultRamMb,
        isolation: Boolean = true,
        touchPresetId: String = settings.touchPresetId,
        onCreated: ((InstanceItem) -> Unit)? = null,
    ) {
        if (name.isBlank()) { toast("请填写实例名称"); return }
        if (mcVersion.isBlank()) { toast("请选择 MC 版本"); return }
        val taskId = "inst_${UUID.randomUUID().toString().take(8)}"
        upsertTask(AppTask(taskId, "创建实例「$name」", 0f, "准备元数据"))
        viewModelScope.launch {
            try {
                val out = if (loader in listOf("fabric", "quilt", "forge", "neoforge") && loaderVersion.isNotBlank()) {
                    updateTask(taskId, progress = 0.02f, status = "安装 $loader 加载器…")
                    installer.installLoader(mcVersion, loader, loaderVersion, sm(), onProgress = { p, s ->
                        updateTask(taskId, progress = 0.05f + 0.85f * p / 100f, status = s)
                    })
                } else {
                    installer.installVanilla(mcVersion, sm()) { p, s ->
                        updateTask(taskId, progress = 0.05f + 0.85f * p / 100f, status = s)
                    }
                }
                val versionId = out.versionId
                val ini = com.itsl3.mobile.desktop.IniFile(desktopPaths.instanceConfigFile(versionId))
                if (ini.get("instance/name").isEmpty()) {
                    ini.put("instance/name", name.trim())
                    ini.put("instance/isolated", isolation)
                    ini.put("launch/memoryMb", ramMb)
                    ini.put("touch/presetId", touchPresetId)
                    ini.save()
                }
                settings.selectedInstanceId = versionId
                updateTask(taskId, progress = 1f, status = "创建完成", done = true)
                refreshAll()
                selectInstance(versionId)
                toast("实例「$name」已就绪，可直接启动")
                repo.get(versionId)?.let { onCreated?.invoke(it) }
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("创建实例失败：${e.message}")
            }
        }
    }

    fun createInstanceWithSpecificLoader(
        name: String, mcVersion: String, loader: String, loaderVersion: String, ramMb: Int, isolation: Boolean, touchPresetId: String,
        onCreated: ((InstanceItem) -> Unit)? = null,
    ) = createInstance(name, mcVersion, loader, loaderVersion, ramMb, isolation, touchPresetId, onCreated)

    /** 桌面 DownloadsPage「已安装」列标记：versions/<id>/<id>.json 存在即视为已安装 */
    fun isVersionInstalled(id: String): Boolean = desktopPaths.versionJsonFile(id).isFile

    /** 桌面 VersionRepository::probeLoaders 完全同源（4 路并发，generation 防串） */
    fun probeLoaders(gameVersion: String) {
        val game = gameVersion.trim()
        if (game.isEmpty()) return
        val gen = ++probeGeneration
        _loaderProbe.value = LoaderProbe(game, "", "", "", "")
        _loaderProbeBusy.value = true
        viewModelScope.launch {
            val fabric = async { probeLoaderMeta("https://meta.fabricmc.net/v2/versions/loader/$game") }
            val quilt = async { probeLoaderMeta("https://meta.quiltmc.org/v3/versions/loader/$game") }
            val forge = async {
                runCatching {
                    val root = engine.getJson(listOf("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json"))
                    val promos = root.optJSONObject("promos") ?: org.json.JSONObject()
                    promos.optString("$game-recommended").ifEmpty { promos.optString("$game-latest") }.ifEmpty { "none" }
                }.getOrElse { "error" }
            }
            val neoforge = async {
                runCatching {
                    val url = ItsL3Core.neoForgeMetadataUrl(game)
                    val urls = ItsL3Core.downloadCandidates(url, "auto").toList() + listOf(url)
                    val versions = org.json.JSONArray(ItsL3Core.neoForgeParseMetadata(engine.getString(urls)))
                    ItsL3Core.neoForgeSelectVersion(game, versions.toString(), "").ifEmpty { "none" }
                }.getOrElse { "error" }
            }
            val result = LoaderProbe(game, fabric.await(), quilt.await(), forge.await(), neoforge.await())
            if (gen == probeGeneration) {
                _loaderProbe.value = result
                _loaderProbeBusy.value = false
            }
        }
    }

    /** Fabric / Quilt meta 接口首个可用 loader 版本（桌面 parseLoaderList 同规则） */
    private suspend fun probeLoaderMeta(url: String): String = runCatching {
        val arr = org.json.JSONArray(engine.getString(listOf(url)))
        var found = "none"
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i)?.optJSONObject("loader")?.optString("version").orEmpty()
            if (v.isNotEmpty()) { found = v; break }
        }
        found
    }.getOrElse { "error" }

    /** 桌面 CrashDoctor::analyze（纯 C++ core，离线） */
    fun diagnoseLog(log: String): List<DiagItem> = runCatching {
        val arr = org.json.JSONArray(ItsL3Core.crashDoctorAnalyze(log.take(20 * 1024 * 1024)))
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val sug = o.optJSONArray("suggestions") ?: org.json.JSONArray()
            DiagItem(o.optString("ruleId"), o.optString("summary"), o.optString("evidence"), (0 until sug.length()).map { sug.optString(it) })
        }
    }.getOrDefault(emptyList())

    /**
     * 桌面 DownloadsPage → VersionDetailView「确认下载」同源安装：
     * 未装原版时 installLoader 内部会先补装；完成后写 instance.ini 偏好并选中实例。
     */
    fun installVersionFromCatalog(
        entry: VersionManifestEntry,
        loader: String,
        loaderVersion: String,
        sourceMode: String,
        instanceName: String,
        ramMb: Int,
        isolated: Boolean,
        touchPresetId: String,
        onDone: ((Boolean, String) -> Unit)? = null,
    ) {
        val game = entry.id
        val taskId = "ver_${UUID.randomUUID().toString().take(8)}"
        val label = if (loader.isBlank()) "安装 $game" else "安装 $game + $loader"
        upsertTask(AppTask(taskId, label, 0f, "准备元数据"))
        viewModelScope.launch {
            try {
                val out = if (loader.isBlank()) {
                    installer.installVanilla(game, sourceMode) { p, s ->
                        updateTask(taskId, progress = 0.03f + 0.92f * p / 100f, status = s)
                    }
                } else {
                    updateTask(taskId, status = "安装 ${repo.loaderLabel(loader)} 加载器…")
                    installer.installLoader(game, loader, loaderVersion, sourceMode, onProgress = { p, s ->
                        updateTask(taskId, progress = 0.03f + 0.92f * p / 100f, status = s)
                    })
                }
                val versionId = out.versionId
                val ini = com.itsl3.mobile.desktop.IniFile(desktopPaths.instanceConfigFile(versionId))
                if (ini.get("instance/name").isEmpty()) {
                    ini.put("instance/name", instanceName.trim().ifEmpty { game })
                    ini.put("instance/isolated", isolated)
                    ini.put("launch/memoryMb", ramMb)
                    ini.put("touch/presetId", touchPresetId)
                    ini.save()
                }
                settings.selectedInstanceId = versionId
                updateTask(taskId, progress = 1f, status = "安装完成", done = true)
                refreshAll()
                selectInstance(versionId)
                toast("「${instanceName.ifEmpty { game }}」安装完成，可直接启动")
                onDone?.invoke(true, versionId)
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("安装失败：${e.message}")
                onDone?.invoke(false, e.message ?: "")
            }
        }
    }

    suspend fun listLoaderVersions(kind: String, gameVersion: String): List<String> =
        installer.listLoaderVersions(kind, gameVersion)

    fun loadFabricLoaders(mcVersion: String) {
        viewModelScope.launch {
            try {
                _fabricLoaders.value = installer.listLoaderVersions("fabric", mcVersion)
            } catch (e: Exception) {
                toast("获取 Fabric Loader 失败：${e.message}")
            }
        }
    }

    fun launchInstance(instance: InstanceItem) {
        // 若尚未有账号，自动建立默认离线账号方便一键开玩
        if (accountStore.current() == null) {
            runCatching { accountStore.addOffline("Steve") }
        }
        refreshAll()
        settings.selectedInstanceId = instance.id
        val it = Intent(context, GameActivity::class.java)
            .putExtra("instanceId", instance.id)
            .putExtra("renderer", settings.renderer.name)
            .putExtra("touchPresetId", instance.touchPresetId.ifBlank { settings.touchPresetId })
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(it)
    }

    fun repairInstanceFiles(instance: InstanceItem) {
        val taskId = "repair_${instance.id}"
        upsertTask(AppTask(taskId, "检查并补齐「${instance.name}」文件", 0f, "按桌面规则构建任务清单"))
        viewModelScope.launch {
            try {
                val report = repairer.repair(instance.id, sm()) { p, s ->
                    updateTask(taskId, progress = p / 100f, status = s)
                }
                updateTask(taskId, progress = 1f, status = "校验与补齐完成", done = true)
                refreshAll()
                toast("「${instance.name}」已补齐 ${report.repaired}/${report.total} 个文件，跳过 ${report.skipped}")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("补齐文件失败：${e.message}")
            }
        }
    }

    fun deleteInstance(id: String) {
        val r = repo.deleteInstance(id)
        toast(if (r.isSuccess) "实例已删除" else "删除失败：${r.exceptionOrNull()?.message}")
        refreshAll()
    }

    fun toggleFavorite(id: String) {
        repo.toggleFavorite(id)
        refreshAll()
    }

    fun renameInstance(oldId: String, newName: String, onDone: (() -> Unit)? = null) {
        val r = repo.renameInstance(oldId, newName)
        toast(if (r.isSuccess) "已重命名为 ${r.getOrNull()}" else "重命名失败：${r.exceptionOrNull()?.message}")
        refreshAll()
        onDone?.invoke()
    }

    fun copyInstance(oldId: String, onDone: (() -> Unit)? = null) {
        val r = repo.copyInstance(oldId)
        toast(if (r.isSuccess) "已复制为 ${r.getOrNull()}" else "复制失败：${r.exceptionOrNull()?.message}")
        refreshAll()
        onDone?.invoke()
    }

    /** 保存实例设置（内存/JVM/隔离/GC/服务器地址/触控预设），与桌面 instance.ini 键一致 */
    fun updateInstance(item: InstanceItem) {
        repo.saveConfig(item.id, item.name, item.javaPath, item.memoryMb, item.accountId)
        repo.saveExtras(item.id, mapOf(
            "instance/isolated" to item.isolated,
            "launch/jvmArgs" to item.jvmArgs,
            "launch/gcMode" to item.gcMode,
            "launch/serverAddress" to item.serverAddress,
            "touch/presetId" to item.touchPresetId,
        ))
        refreshAll()
    }

    // ---------- Mod 管理（桌面同源） ----------
    fun refreshMods(instance: InstanceItem?) {
        if (instance == null) { _instanceMods.value = emptyList(); return }
        viewModelScope.launch(Dispatchers.IO) {
            _instanceMods.value = runCatching { mods.listMods(instance.id) }.getOrDefault(emptyList())
        }
    }

    fun toggleMod(instanceId: String, fileName: String, enabled: Boolean) {
        mods.setModEnabled(instanceId, fileName, enabled)
        refreshMods(repo.get(instanceId))
    }

    fun deleteMod(instanceId: String, fileName: String) {
        mods.deleteMod(instanceId, fileName)
        refreshMods(repo.get(instanceId))
        toast("已删除 $fileName")
    }

    fun importLocalMod(uri: Uri, instance: InstanceItem) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cache = File(context.cacheDir, "import_mod_${System.currentTimeMillis()}.jar")
                context.contentResolver.openInputStream(uri)?.use { ins -> cache.outputStream().use { ins.copyTo(it) } }
                    ?: throw IllegalStateException("无法读取所选文件")
                val n = mods.installLocalModFiles(instance.id, listOf(cache.absolutePath))
                cache.delete()
                withContext(Dispatchers.Main) {
                    refreshMods(instance)
                    toast(if (n > 0) "已导入 Mod" else "导入失败：不是有效的 Mod jar")
                }
            } catch (e: Exception) {
                toast("导入 Mod 失败：${e.message}")
            }
        }
    }

    /** Modrinth 批量更新检查（sha1 比对，与桌面 checkModUpdates 一致） */
    fun checkModUpdates(instance: InstanceItem, onDone: ((Int, Int) -> Unit)? = null) {
        viewModelScope.launch {
            try {
                val (updates, total) = mods.checkModUpdates(instance.id, instance.gameVersion, instance.loader, sm())
                toast(if (updates > 0) "发现 $updates/$total 个可更新 Mod" else "全部 $total 个 Mod 均为最新")
                onDone?.invoke(updates, total)
            } catch (e: Exception) {
                toast("检查更新失败：${e.message}")
            }
        }
    }

    fun updateInstanceMods(instance: InstanceItem, files: List<String> = emptyList()) {
        val taskId = "modupd_${instance.id}"
        upsertTask(AppTask(taskId, "更新「${instance.name}」的 Mod", 0f, "下载新版本"))
        viewModelScope.launch {
            try {
                val (updated, _) = mods.updateMods(instance.id, files, sm())
                updateTask(taskId, progress = 1f, status = "已更新 $updated 个 Mod", done = true)
                refreshMods(instance)
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
            }
        }
    }

    // ---------- 资源中心（Modrinth + CurseForge 双源 + 中文索引） ----------
    fun setContentSource(source: String) {
        _contentSource.value = source
    }

    fun searchMods(query: String, projectType: String = "mod") {
        _searching.value = true
        viewModelScope.launch {
            try {
                _searchResults.value = content.search(projectType, query, _contentSource.value, sm())
            } catch (e: Exception) {
                toast("搜索失败：${e.message}")
            } finally {
                _searching.value = false
            }
        }
    }

    fun installModToInstance(item: ContentItem, instance: InstanceItem, projectType: String = "mod") {
        if (projectType == "modpack") { installContentPack(item); return }
        val taskId = "mod_${item.id}_${instance.id}"
        val kindLabel = when (projectType) { "shader" -> "光影"; else -> "Mod" }
        upsertTask(AppTask(taskId, "安装${kindLabel}「${item.title}」", 0f, "解析版本与前置依赖"))
        viewModelScope.launch {
            try {
                val targetDir = if (projectType == "shader") "shaderpacks" else "mods"
                val versions = content.fetchFilteredVersions(
                    projectType, item, instance.gameVersion.ifBlank { instance.id },
                    instance.loader, sm(),
                )
                val v = versions.firstOrNull() ?: throw IllegalStateException("没有适配 ${instance.gameVersion} / ${instance.loader} 的版本")
                content.installModVersion(
                    v, item.source == "curseforge",
                    File(desktopPaths.instanceRunDir(instance.id), targetDir),
                    instance.gameVersion, instance.loader, sm(),
                    onProgress = { p, s -> updateTask(taskId, progress = p / 100f, status = s) },
                    installDependencies = projectType == "mod",
                )
                updateTask(taskId, progress = 1f, status = "安装完成", done = true)
                if (projectType == "mod") refreshMods(instance)
                toast("「${item.title}」已安装到「${instance.name}」的 $targetDir")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("${kindLabel}安装失败：${e.message}")
            }
        }
    }

    /** 整合包安装：取最新版本文件（.mrpack/.zip）下载到缓存后走桌面同源导入管线 */
    fun installContentPack(item: ContentItem) {
        val taskId = "pack_${item.id}"
        upsertTask(AppTask(taskId, "安装整合包「${item.title}」", 0f, "解析整合包版本"))
        viewModelScope.launch {
            try {
                val versions = content.fetchVersions("modpack", item, sm())
                val v = versions.firstOrNull() ?: throw IllegalStateException("没有可用的整合包文件")
                updateTask(taskId, progress = 0.15f, status = "下载 ${v.filename}…")
                val cache = File(context.cacheDir, "pack_${System.currentTimeMillis()}_${ContentService.sanitizeFileName(v.filename)}")
                engine.downloadOne(
                    DownloadEngine.Item(v.url, cache, v.sha1, v.size, v.filename, content.versionDownloadCandidates(v, sm()).drop(1)),
                    sm(),
                    onBytes = { got, total ->
                        if (total > 0) updateTask(taskId, progress = 0.15f + 0.55f * got / total, status = "下载 ${v.filename}")
                    },
                ).getOrThrow()
                updateTask(taskId, progress = 0.75f, status = "解压并安装整合包…")
                val id = extras.importModpackZip(cache.absolutePath) { p, s ->
                    updateTask(taskId, progress = 0.75f + 0.24f * p / 100f, status = s)
                }.getOrThrow()
                cache.delete()
                settings.selectedInstanceId = id
                updateTask(taskId, progress = 1f, status = "整合包安装完成", done = true)
                refreshAll()
                selectInstance(id)
                toast("整合包「${item.title}」已安装，可直接启动")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("整合包安装失败：${e.message}")
            }
        }
    }

    // ---------- 整合包（.mrpack / MCBBS / CurseForge zip，桌面同源） ----------
    fun importMrpack(uri: Uri) {
        val taskId = "pack_${System.currentTimeMillis()}"
        upsertTask(AppTask(taskId, "导入整合包", 0f, "读取文件"))
        viewModelScope.launch {
            try {
                val cache = File(context.cacheDir, "import_${System.currentTimeMillis()}.pack")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ins -> cache.outputStream().use { ins.copyTo(it) } }
                        ?: throw IllegalStateException("无法读取文件")
                }
                val id = extras.importModpackZip(cache.absolutePath) { p, s ->
                    updateTask(taskId, progress = p / 100f, status = s)
                }.getOrThrow()
                cache.delete()
                settings.selectedInstanceId = id
                updateTask(taskId, progress = 1f, status = "整合包安装完成", done = true)
                refreshAll()
                selectInstance(id)
                toast("整合包导入完成，可直接启动")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("导入整合包失败：${e.message}")
            }
        }
    }

    // ---------- 备份 / 存档 / 截图 / options ----------
    fun listBackups(id: String) = extras.listBackups(id)
    fun createBackup(id: String, label: String = "", onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            val r = extras.createBackup(id, label)
            toast(if (r.isSuccess) "备份完成：${r.getOrNull()?.name}" else "备份失败：${r.exceptionOrNull()?.message}")
            onDone?.invoke()
        }
    }
    fun restoreBackup(id: String, fileName: String, onDone: (() -> Unit)? = null) {
        viewModelScope.launch {
            val b = extras.listBackups(id).firstOrNull { it.name == fileName }
            if (b == null) { toast("找不到备份 $fileName"); return@launch }
            val r = extras.restoreBackup(id, b.path)
            toast(if (r.isSuccess) "已还原 $fileName" else "还原失败：${r.exceptionOrNull()?.message}")
            onDone?.invoke()
        }
    }
    fun deleteBackup(fileName: String) { extras.deleteBackup(fileName) }

    fun listSaves(id: String) = extras.listSaves(id)
    fun deleteSave(id: String, dirName: String, onDone: (() -> Unit)? = null) {
        extras.deleteSave(id, dirName)
        onDone?.invoke()
    }
    fun listScreenshots(id: String) = extras.listScreenshots(id)
    fun readOptions(id: String) = extras.readOptions(id)
    fun writeOptions(id: String, values: Map<String, String>) = extras.writeOptions(id, values)

    // ---------- 外部实例扫描导入 ----------
    fun scanExternalGames(root: String) = extras.scanExternalGames(root)
    fun importExternalGame(versionDir: String, gameRoot: String, link: Boolean, onDone: (() -> Unit)? = null) {
        viewModelScope.launch(Dispatchers.IO) {
            val r = extras.importExternalGame(versionDir, gameRoot, link)
            withContext(Dispatchers.Main) {
                toast(if (r.isSuccess) "已导入 ${r.getOrNull()}" else "导入失败：${r.exceptionOrNull()?.message}")
                refreshAll()
                onDone?.invoke()
            }
        }
    }

    // ---------- 分享码 ----------
    fun exportShareCode(instance: InstanceItem): String = runCatching { extras.encodeShareCode(instance.id) }
        .getOrElse { "分享码生成失败：${it.message}" }

    fun importShareCode(code: String) {
        val taskId = "share_${System.currentTimeMillis()}"
        upsertTask(AppTask(taskId, "按分享码创建实例", 0f, "解析分享码"))
        viewModelScope.launch {
            try {
                val id = extras.createInstanceFromShare(code, onProgress = { p, s ->
                    updateTask(taskId, progress = p / 100f, status = s)
                }).getOrThrow()
                settings.selectedInstanceId = id
                updateTask(taskId, progress = 1f, status = "创建完成", done = true)
                refreshAll()
                selectInstance(id)
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("分享码无效：${e.message}")
            }
        }
    }

    // ---------- 应用内更新与公告 ----------
    /** 桌面 hasUnreadAnnouncements：存在未读公告 id */
    fun hasUnreadAnnouncements(anns: List<UpdateService.Announcement>): Boolean =
        anns.any { it.id !in settings.seenAnnouncementIds }

    /** 桌面 markAnnouncementsSeen */
    fun markAnnouncementsSeen(anns: List<UpdateService.Announcement>) {
        settings.seenAnnouncementIds = (settings.seenAnnouncementIds + anns.map { it.id }).toSet()
    }

    fun refreshAnnouncements() {
        viewModelScope.launch(Dispatchers.IO) {
            _announcements.value = runCatching { updateService.fetchAnnouncements() }.getOrDefault(emptyList())
        }
    }

    private fun checkUpdateQuietly() {
        viewModelScope.launch {
            _latestUpdate.value = updateService.checkUpdate().getOrNull()
        }
    }

    fun checkUpdateNow() {
        viewModelScope.launch {
            try {
                val m = updateService.checkUpdate().getOrNull()
                _latestUpdate.value = m
                toast(if (m == null) "检查更新失败：无法连接更新源" else if (m.version > updateService.currentVersion()) "发现新版本 v${m.version}" else "已是最新版本 v${updateService.currentVersion()}")
            } catch (e: Exception) {
                toast("检查更新失败：${e.message}")
            }
        }
    }

    fun downloadAndInstallUpdate() {
        val m = _latestUpdate.value ?: return
        val taskId = "update_${m.version}"
        upsertTask(AppTask(taskId, "下载更新 v${m.version}", 0f, "准备下载"))
        viewModelScope.launch {
            try {
                val apk = updateService.downloadApk(m) { p, s ->
                    updateTask(taskId, progress = p / 100f, status = s)
                }.getOrThrow()
                updateTask(taskId, progress = 1f, status = "下载完成，等待安装", done = true)
                updateService.installApk(context, apk)
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("更新下载失败：${e.message}")
            }
        }
    }

    // ---------- 联机（陶瓦 Terracotta） ----------
    fun tcInitialize() {
        viewModelScope.launch(Dispatchers.IO) {
            val r = TerracottaService.initialize(context)
            if (r.isFailure) toast("联机初始化失败：${r.exceptionOrNull()?.message}")
        }
    }

    fun tcHost(room: String, player: String) {
        viewModelScope.launch {
            val ok = TerracottaService.host(context, room, player)
            if (!ok) toast("创建房间失败：陶瓦当前不在待机状态，请稍后重试")
        }
    }

    fun tcJoin(room: String, player: String) {
        viewModelScope.launch {
            if (room.isBlank()) { toast("请输入房间码"); return@launch }
            val ok = TerracottaService.join(context, room, player)
            if (!ok) toast("加入房间失败：房间码格式不正确，或当前不在待机状态")
        }
    }

    fun tcBackToWaiting() {
        viewModelScope.launch { TerracottaService.backToWaiting(context) }
    }

    // ---------- JRE 运行时 ----------
    fun refreshRuntimeCatalog(force: Boolean = true) {
        viewModelScope.launch {
            try {
                val list = jreManager.catalog(forceRefresh = force)
                _runtimeComponents.value = list
                _installedJava.value = jreManager.installedJavaMajors()
                toast("已加载签名运行时目录（${list.size} 个组件）")
            } catch (e: Exception) {
                toast("获取运行时目录失败：${e.message}")
            }
        }
    }

    fun installJre(javaMajor: Int) {
        val taskId = "jre_$javaMajor"
        upsertTask(AppTask(taskId, "安装 Java $javaMajor 运行时", 0f, "下载签名清单与组件包"))
        viewModelScope.launch {
            try {
                jreManager.ensureJre(javaMajor) { f, msg -> updateTask(taskId, progress = f, status = msg) }
                _installedJava.value = jreManager.installedJavaMajors()
                updateTask(taskId, progress = 1f, status = "Java $javaMajor 安装完成", done = true)
                toast("Java $javaMajor 运行时安装完成（SHA-256 校验通过）")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("JRE 安装失败：${e.message}")
            }
        }
    }

    // ---------- 插件（本轮未启用运行时，保留桥接占位） ----------
    fun reviewPluginPack(uri: Uri) { toast("插件系统将在后续版本开放") }
    fun clearPluginReview() {}

    // ---------- 工具 ----------
    fun clearFinishedTasks() {
        _tasks.update { list -> list.filterNot { it.done } }
    }

    fun copyText(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        toast("已复制到剪贴板")
    }

    private fun upsertTask(t: AppTask) {
        _tasks.update { list -> listOf(t) + list.filterNot { it.id == t.id } }
    }

    private fun updateTask(id: String, progress: Float? = null, status: String? = null, done: Boolean = false, failed: Boolean = false) {
        _tasks.update { list ->
            list.map { t ->
                if (t.id == id) t.copy(
                    progress = progress ?: t.progress,
                    status = status ?: t.status,
                    done = done || t.done,
                    failed = failed || t.failed,
                ) else t
            }
        }
    }
}
