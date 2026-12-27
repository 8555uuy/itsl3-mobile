package com.itsl3.mobile.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.itsl3.mobile.AppPaths
import com.itsl3.mobile.core.account.Account
import com.itsl3.mobile.core.account.AccountRepository
import com.itsl3.mobile.core.account.DeviceCodeInfo
import com.itsl3.mobile.core.account.MicrosoftAuth
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.download.MinecraftDownloader
import com.itsl3.mobile.core.instance.InstanceConfig
import com.itsl3.mobile.core.instance.InstanceManager
import com.itsl3.mobile.core.instance.ModFileInfo
import com.itsl3.mobile.core.instance.MrpackImporter
import com.itsl3.mobile.core.java.JavaRuntimeRule
import com.itsl3.mobile.core.loader.FabricLoaderVersion
import com.itsl3.mobile.core.loader.FabricSupport
import com.itsl3.mobile.core.modrinth.ModrinthClient
import com.itsl3.mobile.core.modrinth.ModrinthProject
import com.itsl3.mobile.core.mojang.VersionManifestEntry
import com.itsl3.mobile.core.plugin.PermissionReview
import com.itsl3.mobile.core.plugin.PluginBridge
import com.itsl3.mobile.core.plugin.PluginManifestInfo
import com.itsl3.mobile.core.runtime.RuntimeComponent
import com.itsl3.mobile.core.share.InstanceShareData
import com.itsl3.mobile.core.share.ShareCodeCodec
import com.itsl3.mobile.data.SettingsStore
import com.itsl3.mobile.runtime.AndroidGameRunner
import com.itsl3.mobile.runtime.GameActivity
import com.itsl3.mobile.runtime.JreRuntimeManager
import com.itsl3.mobile.runtime.OkHttpTransport
import kotlinx.coroutines.Dispatchers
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

data class PluginReviewResult(
    val info: PluginManifestInfo,
    val review: PermissionReview,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Context get() = getApplication()
    val transport = OkHttpTransport()
    val mcRoot: File get() = AppPaths.mcRoot(context)
    val instanceManager = InstanceManager(mcRoot)
    val accountRepository = AccountRepository(File(mcRoot, "accounts.json"))
    val settings = SettingsStore(context)
    val jreManager = JreRuntimeManager(context, transport)
    private val downloader get() = MinecraftDownloader(mcRoot, transport, settings.sourceMode)
    private val modrinth = ModrinthClient(transport)
    private val fabricSupport = FabricSupport(transport)

    private val _accounts = MutableStateFlow<List<Account>>(emptyList())
    val accounts: StateFlow<List<Account>> = _accounts.asStateFlow()

    private val _currentAccount = MutableStateFlow<Account?>(null)
    val currentAccount: StateFlow<Account?> = _currentAccount.asStateFlow()

    private val _instances = MutableStateFlow<List<InstanceConfig>>(emptyList())
    val instances: StateFlow<List<InstanceConfig>> = _instances.asStateFlow()

    private val _selectedInstance = MutableStateFlow<InstanceConfig?>(null)
    val selectedInstance: StateFlow<InstanceConfig?> = _selectedInstance.asStateFlow()

    private val _tasks = MutableStateFlow<List<AppTask>>(emptyList())
    val tasks: StateFlow<List<AppTask>> = _tasks.asStateFlow()

    private val _installedJava = MutableStateFlow<Set<Int>>(emptySet())
    val installedJava: StateFlow<Set<Int>> = _installedJava.asStateFlow()

    private val _runtimeComponents = MutableStateFlow<List<RuntimeComponent>>(emptyList())
    val runtimeComponents: StateFlow<List<RuntimeComponent>> = _runtimeComponents.asStateFlow()

    private val _manifestVersions = MutableStateFlow<List<VersionManifestEntry>>(emptyList())
    val manifestVersions: StateFlow<List<VersionManifestEntry>> = _manifestVersions.asStateFlow()

    private val _searchResults = MutableStateFlow<List<ModrinthProject>>(emptyList())
    val searchResults: StateFlow<List<ModrinthProject>> = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    private val _deviceCode = MutableStateFlow<DeviceCodeInfo?>(null)
    val deviceCode: StateFlow<DeviceCodeInfo?> = _deviceCode.asStateFlow()

    private val _msLoggingIn = MutableStateFlow(false)
    val msLoggingIn: StateFlow<Boolean> = _msLoggingIn.asStateFlow()

    private val _fabricLoaders = MutableStateFlow<List<FabricLoaderVersion>>(emptyList())
    val fabricLoaders: StateFlow<List<FabricLoaderVersion>> = _fabricLoaders.asStateFlow()

    private val _crashSummary = MutableStateFlow<CrashSummary?>(null)
    val crashSummary: StateFlow<CrashSummary?> = _crashSummary.asStateFlow()

    private val _pluginReview = MutableStateFlow<PluginReviewResult?>(null)
    val pluginReview: StateFlow<PluginReviewResult?> = _pluginReview.asStateFlow()

    private val _instanceMods = MutableStateFlow<List<ModFileInfo>>(emptyList())
    val instanceMods: StateFlow<List<ModFileInfo>> = _instanceMods.asStateFlow()

    private val _instanceVersionsOk = MutableStateFlow<Set<String>>(emptySet())
    val instanceVersionsOk: StateFlow<Set<String>> = _instanceVersionsOk.asStateFlow()

    init {
        runCatching { refreshAll() }.onFailure { android.util.Log.e("ItsL3", "init refresh failed", it) }
        runCatching { loadManifestQuietly() }.onFailure { android.util.Log.e("ItsL3", "manifest load failed", it) }
    }

    fun refreshAll() {
        _accounts.value = accountRepository.list()
        _currentAccount.value = accountRepository.current()
        val list = instanceManager.list()
        _instances.value = list
        val selId = settings.selectedInstanceId
        _selectedInstance.value = list.firstOrNull { it.id == selId } ?: list.firstOrNull().also {
            settings.selectedInstanceId = it?.id
        }
        _installedJava.value = jreManager.installedJavaMajors()
        _runtimeComponents.value = jreManager.componentManager.cachedCatalog()?.components ?: emptyList()
        refreshMods(_selectedInstance.value)
        refreshCrashReport()
        updateInstanceVersionsOk()
    }

    private fun updateInstanceVersionsOk() {
        val ok = mutableSetOf<String>()
        val entries = _manifestVersions.value
        for (inst in _instances.value) {
            val vDir = File(mcRoot, "versions/${inst.versionId}/${inst.versionId}.json")
            val mc = inst.mcVersion.ifBlank { inst.versionId }
            val mcJar = File(mcRoot, "versions/$mc/$mc.jar")
            if (vDir.isFile || mcJar.isFile || entries.isNotEmpty()) {
                if (mcJar.isFile || vDir.isFile) ok.add(inst.id)
            }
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
    private fun toast(msg: String) { _toast.value = msg }

    // ---------- 账号 ----------
    fun addOfflineAccount(username: String) {
        val clean = username.trim()
        if (clean.length !in 1..16 || !clean.all { it.isLetterOrDigit() || it == '_' }) {
            toast("离线用户名需为 1~16 位字母、数字或下划线")
            return
        }
        val acc = AccountRepository.createOffline(clean)
        accountRepository.save(acc, select = true)
        refreshAll()
        toast("已创建并切换到离线账号 $clean")
    }

    fun selectAccount(id: String) {
        accountRepository.select(id)
        refreshAll()
    }

    fun removeAccount(id: String) {
        accountRepository.remove(id)
        refreshAll()
    }

    fun startMicrosoftLogin(clientId: String) {
        val id = clientId.trim()
        if (id.isBlank()) {
            toast("请先填写支持设备码登录的 Azure 公共客户端 clientId")
            return
        }
        settings.oauthClientId = id
        if (_msLoggingIn.value) return
        _msLoggingIn.value = true
        _deviceCode.value = null
        viewModelScope.launch {
            try {
                val auth = MicrosoftAuth(transport, id)
                val acc = auth.loginWithDeviceCode { code -> _deviceCode.value = code }
                accountRepository.save(acc, select = true)
                toast("微软账号 ${acc.username} 登录成功")
            } catch (e: Exception) {
                toast("微软登录未完成：${e.message ?: "已取消或超时"}")
            } finally {
                _msLoggingIn.value = false
                refreshAll()
            }
        }
    }

    fun cancelMicrosoftUi() {
        _deviceCode.value = null
    }

    // ---------- 实例与下载 ----------
    fun selectInstance(id: String) {
        settings.selectedInstanceId = id
        _selectedInstance.value = instanceManager.get(id)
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
        onCreated: ((InstanceConfig) -> Unit)? = null,
    ) {
        if (name.isBlank()) { toast("请填写实例名称"); return }
        if (mcVersion.isBlank()) { toast("请选择 MC 版本"); return }
        val taskId = "inst_${UUID.randomUUID().toString().take(8)}"
        upsertTask(AppTask(taskId, "创建实例「$name」", 0f, "准备元数据"))
        viewModelScope.launch {
            try {
                val versionId: String
                if (loader.equals("fabric", ignoreCase = true)) {
                    require(loaderVersion.isNotBlank()) { "未指定 Fabric Loader 版本" }
                    versionId = "$mcVersion-fabric-$loaderVersion"
                    val manifest = downloader.fetchManifest()
                    val mcEntry = manifest.versions.firstOrNull { it.id == mcVersion }
                        ?: throw IllegalStateException("版本清单找不到 MC $mcVersion")
                    updateTask(taskId, progress = 0.05f, status = "下载 MC $mcVersion 基础文件")
                    downloader.loadAndResolveSpec(mcEntry)
                    updateTask(taskId, progress = 0.15f, status = "获取 Fabric $loaderVersion profile")
                    val profile = fabricSupport.fetchProfile(mcVersion, loaderVersion)
                    downloader.installVersion(versionId, profile, manifestEntryForParent = mcEntry) { p ->
                        val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                        updateTask(taskId, progress = 0.15f + 0.75f * r, status = "${p.stage} ${p.completedTasks}/${p.totalTasks}")
                    }
                } else {
                    versionId = mcVersion
                    val manifest = downloader.fetchManifest()
                    val entry = manifest.versions.firstOrNull { it.id == mcVersion }
                        ?: throw IllegalStateException("版本清单找不到 MC $mcVersion")
                    val resolved = downloader.loadAndResolveSpec(entry)
                    downloader.installResolvedSpec(resolved) { p ->
                        val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                        updateTask(taskId, progress = 0.05f + 0.85f * r, status = "${p.stage} ${p.completedTasks}/${p.totalTasks}")
                    }
                }

                val created = instanceManager.create(
                    name = name.trim(),
                    versionId = versionId,
                    loader = loader,
                    loaderVersion = loaderVersion,
                    ramMb = ramMb,
                ).let { c ->
                    instanceManager.save(
                        c.copy(
                            mcVersion = mcVersion,
                            isolation = isolation,
                            touchPresetId = touchPresetId,
                        ),
                    )
                }
                settings.selectedInstanceId = created.id
                updateTask(taskId, progress = 1f, status = "创建完成", done = true)
                withContext(Dispatchers.Main) {
                    refreshAll()
                    selectInstance(created.id)
                    toast("实例「${created.name}」已就绪，可直接启动")
                    onCreated?.invoke(created)
                }
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("创建实例失败：${e.message}")
            }
        }
    }

    fun createInstanceWithSpecificLoader(
        name: String, mcVersion: String, loader: String, loaderVersion: String, ramMb: Int, isolation: Boolean, touchPresetId: String,
        onCreated: ((InstanceConfig) -> Unit)? = null,
    ) = createInstance(name, mcVersion, loader, loaderVersion, ramMb, isolation, touchPresetId, onCreated)

    fun launchInstance(instance: InstanceConfig) {
        // 若尚未有账号，自动建立默认离线账号方便一键开玩
        if (accountRepository.current() == null) {
            val acc = AccountRepository.createOffline("Steve")
            accountRepository.save(acc, select = true)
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

    fun repairInstanceFiles(instance: InstanceConfig) {
        val taskId = "repair_${instance.id}"
        upsertTask(AppTask(taskId, "检查并补齐「${instance.name}」文件", 0f, "读取本地元数据"))
        viewModelScope.launch {
            try {
                val mcVer = instance.mcVersion.ifBlank { instance.versionId }
                val dl = downloader
                val spec = if (instance.loader.equals("fabric", true) && instance.loaderVersion.isNotBlank()) {
                    val manifest = dl.fetchManifest()
                    val mcEntry = manifest.versions.firstOrNull { it.id == mcVer }
                    if (mcEntry != null) dl.loadAndResolveSpec(mcEntry)
                    val profile = fabricSupport.fetchProfile(mcVer, instance.loaderVersion)
                    dl.resolveSpecFromJson(instance.versionId, profile)
                } else {
                    val manifest = dl.fetchManifest()
                    val entry = manifest.versions.firstOrNull { it.id == mcVer } ?: throw IllegalStateException("找不到 MC $mcVer")
                    dl.loadAndResolveSpec(entry)
                }
                dl.installResolvedSpec(spec) { p ->
                    val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                    updateTask(taskId, progress = r, status = "${p.stage} ${p.completedTasks}/${p.totalTasks}")
                }
                updateTask(taskId, progress = 1f, status = "校验与补齐完成", done = true)
                refreshAll()
                toast("「${instance.name}」游戏文件已检查并补齐")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("补齐文件失败：${e.message}")
            }
        }
    }

    fun deleteInstance(id: String) {
        instanceManager.delete(id)
        refreshAll()
        toast("实例已删除")
    }

    fun updateInstance(config: InstanceConfig) {
        instanceManager.save(config)
        refreshAll()
    }

    fun refreshMods(instance: InstanceConfig?) {
        _instanceMods.value = if (instance == null) emptyList() else instanceManager.listMods(instance.id)
    }

    fun toggleMod(instanceId: String, fileName: String, enabled: Boolean) {
        instanceManager.setModEnabled(instanceId, fileName, enabled)
        refreshMods(instanceManager.get(instanceId))
    }

    fun importLocalMod(uri: Uri, instance: InstanceConfig) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val modsDir = File(instanceManager.gameDir(instance), "mods").apply { mkdirs() }
                val name = displayNameOfUri(uri)?.let { if (it.endsWith(".jar")) it else "$it.jar" } ?: "mod_${System.currentTimeMillis()}.jar"
                val safeName = name.replace(Regex("[/\\\\]"), "_")
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    File(modsDir, safeName).outputStream().use { out -> ins.copyTo(out) }
                } ?: throw IllegalStateException("无法读取所选文件")
                withContext(Dispatchers.Main) { refreshMods(instance); toast("已导入 Mod：$safeName") }
            } catch (e: Exception) {
                toast("导入 Mod 失败：${e.message}")
            }
        }
    }

    fun importMrpack(uri: Uri) {
        val taskId = "mrpack_${System.currentTimeMillis()}"
        upsertTask(AppTask(taskId, "导入整合包 (.mrpack)", 0f, "读取整合包清单"))
        viewModelScope.launch {
            try {
                val cacheMr = File(context.cacheDir, "import_${System.currentTimeMillis()}.mrpack")
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { ins -> cacheMr.outputStream().use { ins.copyTo(it) } }
                        ?: throw IllegalStateException("无法读取 .mrpack 文件")
                }
                val importer = MrpackImporter(transport)
                val plan = importer.inspect(cacheMr)
                updateTask(taskId, progress = 0.1f, status = "整合包：${plan.name}（MC ${plan.gameVersion}）")

                // 先安装基础 MC（和 Fabric）运行库与游戏文件
                val loaderVer = plan.fabricLoaderVersion ?: ""
                val loader = if (loaderVer.isNotBlank()) "fabric" else "vanilla"
                val versionId = if (loaderVer.isNotBlank()) "${plan.gameVersion}-fabric-$loaderVer" else plan.gameVersion
                val manifest = downloader.fetchManifest()
                val mcEntry = manifest.versions.firstOrNull { it.id == plan.gameVersion }
                    ?: throw IllegalStateException("找不到整合包要求的 MC 版本 ${plan.gameVersion}")
                downloader.loadAndResolveSpec(mcEntry)
                val spec = if (loader == "fabric") {
                    val profile = fabricSupport.fetchProfile(plan.gameVersion, loaderVer)
                    downloader.installVersion(versionId, profile, manifestEntryForParent = mcEntry) { p ->
                        val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                        updateTask(taskId, progress = 0.1f + 0.35f * r, status = "基础游戏：${p.stage} ${p.completedTasks}/${p.totalTasks}")
                    }
                } else {
                    val resolved = downloader.loadAndResolveSpec(mcEntry)
                    downloader.installResolvedSpec(resolved) { p ->
                        val r = if (p.totalTasks > 0) p.completedTasks.toFloat() / p.totalTasks else 0f
                        updateTask(taskId, progress = 0.1f + 0.35f * r, status = "基础游戏：${p.stage} ${p.completedTasks}/${p.totalTasks}")
                    }
                }

                val inst = instanceManager.create(
                    name = plan.name.ifBlank { "整合包 ${plan.gameVersion}" },
                    versionId = versionId,
                    loader = loader,
                    loaderVersion = loaderVer,
                    ramMb = (settings.defaultRamMb + 1024).coerceAtMost(8192),
                ).let { c -> instanceManager.save(c.copy(mcVersion = plan.gameVersion)) }
                val target = instanceManager.gameDir(inst)
                target.mkdirs()
                updateTask(taskId, progress = 0.5f, status = "下载整合包内 Mod 资源（共 ${plan.files.size} 个）")
                importer.downloadPackFiles(plan, target) { done, total ->
                    updateTask(taskId, progress = 0.5f + 0.35f * (if (total > 0) done.toFloat() / total else 1f), status = "整合包文件 $done/$total")
                }
                updateTask(taskId, progress = 0.88f, status = "解压整合包覆盖配置与资源")
                withContext(Dispatchers.IO) { importer.extractOverrides(cacheMr, target) }
                cacheMr.delete()
                settings.selectedInstanceId = inst.id
                updateTask(taskId, progress = 1f, status = "整合包安装完成", done = true)
                refreshAll()
                toast("整合包「${plan.name}」导入完成，可直接启动")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("导入整合包失败：${e.message}")
            }
        }
    }

    fun loadFabricLoaders(mcVersion: String) {
        viewModelScope.launch {
            try {
                val list = fabricSupport.listLoaders(mcVersion)
                _fabricLoaders.value = list
                toast("找到 ${list.size} 个适用于 $mcVersion 的 Fabric Loader")
            } catch (e: Exception) {
                toast("获取 Fabric Loader 失败：${e.message}")
            }
        }
    }

    // ---------- Modrinth ----------
    fun searchMods(query: String, projectType: String = "mod") {
        if (query.isBlank() && projectType == "mod") {
            // 允许空关键词获取热门榜单
        }
        _searching.value = true
        viewModelScope.launch {
            try {
                _searchResults.value = modrinth.search(query, projectType, limit = 25)
            } catch (e: Exception) {
                toast("Modrinth 搜索失败：${e.message}")
            } finally {
                _searching.value = false
            }
        }
    }

    fun installModToInstance(project: ModrinthProject, instance: InstanceConfig) {
        val mcVer = instance.mcVersion.ifBlank { instance.versionId.substringBefore("-fabric-") }
        val loader = if (instance.loader.equals("fabric", true)) "fabric" else null
        val taskId = "mod_${project.projectId}_${instance.id}"
        upsertTask(AppTask(taskId, "安装 Mod「${project.title}」", 0f, "解析版本与前置依赖"))
        viewModelScope.launch {
            try {
                val resolved = modrinth.resolveWithDependencies(project.projectId, mcVer, loader)
                if (resolved.isEmpty()) throw IllegalStateException("未找到适配 MC $mcVer ${loader ?: "vanilla"} 的文件版本")
                val modsDir = File(instanceManager.gameDir(instance), "mods").apply { mkdirs() }
                val okResolved = resolved.filter { r ->
                    val extOk = r.file.filename.endsWith(".jar") || r.file.filename.endsWith(".zip")
                    extOk
                }
                val targetList = if (okResolved.isNotEmpty()) okResolved else resolved
                for ((idx, r) in targetList.withIndex()) {
                    val dest = File(modsDir, r.file.filename)
                    modrinth.downloadVerified(r.file, dest) { got, total ->
                        val fileRatio = if (total > 0) got.toFloat() / total else 0f
                        val overall = (idx + fileRatio) / targetList.size
                        updateTask(taskId, progress = overall, status = "下载 ${r.file.filename}（${idx + 1}/${targetList.size}）")
                    }
                }
                updateTask(taskId, progress = 1f, status = "已安装 ${targetList.size} 个 jar（含前置依赖）", done = true)
                refreshMods(instance)
                toast("「${project.title}」及依赖已安装到「${instance.name}」")
            } catch (e: Exception) {
                updateTask(taskId, status = "失败：${e.message}", failed = true)
                toast("Mod 安装失败：${e.message}")
            }
        }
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

    // ---------- 分享码与插件预留桥 ----------
    fun exportShareCode(instance: InstanceConfig): String {
        val mods = instanceManager.listMods(instance.id).map {
            com.itsl3.mobile.core.share.ShareMod(file = it.fileName, name = it.modIdGuess, version = "")
        }
        return ShareCodeCodec.encode(
            InstanceShareData(
                name = instance.name,
                mcVersion = instance.mcVersion.ifBlank { instance.versionId },
                loader = instance.loader,
                loaderVersion = instance.loaderVersion,
                ramMb = instance.ramMb,
                jvmArgs = instance.jvmArgs,
                touch = instance.touchPresetId,
                mods = mods,
            ),
        )
    }

    fun importShareCode(code: String) {
        try {
            val data = ShareCodeCodec.decode(code)
            toast("正在按分享码创建「${data.name}」…")
            createInstance(
                name = data.name, mcVersion = data.mcVersion, loader = data.loader,
                loaderVersion = data.loaderVersion, ramMb = data.ramMb,
                touchPresetId = data.touch.ifBlank { settings.touchPresetId },
            )
        } catch (e: Exception) {
            toast("分享码无效：${e.message}")
        }
    }

    fun reviewPluginPack(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val f = File(context.cacheDir, "review_plugin.itslpack")
                context.contentResolver.openInputStream(uri)?.use { ins -> f.outputStream().use { ins.copyTo(it) } }
                    ?: throw IllegalStateException("无法读取插件包")
                val info = PluginBridge.readFromItslpack(f)
                val review = PluginBridge.reviewPermissions(info.permissions)
                _pluginReview.value = PluginReviewResult(info, review)
            } catch (e: Exception) {
                toast("插件包解析失败：${e.message}")
            }
        }
    }

    fun clearPluginReview() { _pluginReview.value = null }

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

    private fun displayNameOfUri(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
