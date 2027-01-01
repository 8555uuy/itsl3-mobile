package com.itsl3.mobile.core.instance

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class InstanceConfig(
    val id: String,
    val name: String,
    val versionId: String,
    val mcVersion: String = "",
    val loader: String = "vanilla",
    val loaderVersion: String = "",
    val ramMb: Int = 3072,
    val gcMode: String = "auto",
    val serverAddress: String = "",
    val jvmArgs: String = "",
    val isolation: Boolean = true,
    val icon: String = "grass",
    val touchPresetId: String = "default",
    val createdAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = System.currentTimeMillis(),
)

data class ModFileInfo(
    val fileName: String,
    val enabled: Boolean,
    val sizeBytes: Long,
    val modIdGuess: String,
)

class InstanceManager(val rootDir: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val instancesDir: File get() = File(rootDir, "instances")

    init {
        instancesDir.mkdirs()
    }

    fun gameDir(config: InstanceConfig): File =
        if (config.isolation) File(instancesDir, config.id) else rootDir

    fun list(): List<InstanceConfig> {
        val dirs = instancesDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { d ->
            val f = File(d, "instance.json")
            if (!f.isFile) return@mapNotNull null
            runCatching { json.decodeFromString(InstanceConfig.serializer(), f.readText()) }.getOrNull()
        }.sortedByDescending { it.lastPlayedAt }
    }

    fun get(id: String): InstanceConfig? {
        val f = File(instancesDir, "$id/instance.json")
        if (!f.isFile) return null
        return runCatching { json.decodeFromString(InstanceConfig.serializer(), f.readText()) }.getOrNull()
    }

    fun save(config: InstanceConfig): InstanceConfig {
        require(isSafeId(config.id)) { "实例 id 不合法" }
        val dir = File(instancesDir, config.id)
        dir.mkdirs()
        listOf("mods", "saves", "config", "resourcepacks", "shaderpacks", "logs", "crash-reports").forEach {
            File(dir, it).mkdirs()
        }
        File(dir, "instance.json").writeText(json.encodeToString(InstanceConfig.serializer(), config))
        return config
    }

    fun create(
        name: String,
        versionId: String,
        loader: String = "vanilla",
        loaderVersion: String = "",
        ramMb: Int = 3072,
    ): InstanceConfig {
        val id = "inst_${System.currentTimeMillis().toString(36)}_${(100..999).random()}"
        return save(
            InstanceConfig(
                id = id,
                name = name.trim().ifEmpty { versionId },
                versionId = versionId,
                loader = loader,
                loaderVersion = loaderVersion,
                ramMb = ramMb.coerceIn(1024, 16384),
            ),
        )
    }

    fun delete(id: String): Boolean {
        require(isSafeId(id)) { "实例 id 不合法" }
        return File(instancesDir, id).deleteRecursively()
    }

    fun touchLastPlayed(id: String) {
        get(id)?.let { save(it.copy(lastPlayedAt = System.currentTimeMillis())) }
    }

    fun listMods(instanceId: String): List<ModFileInfo> {
        val modsDir = File(gameDirForId(instanceId), "mods")
        val files = modsDir.listFiles { f -> f.isFile && (f.name.endsWith(".jar") || f.name.endsWith(".jar.disabled")) }
            ?: return emptyList()
        return files.sortedBy { it.name }.map { f ->
            val enabled = !f.name.endsWith(".disabled")
            ModFileInfo(
                fileName = f.name,
                enabled = enabled,
                sizeBytes = f.length(),
                modIdGuess = f.name.removeSuffix(".jar.disabled").removeSuffix(".jar").substringBefore("-"),
            )
        }
    }

    fun setModEnabled(instanceId: String, fileName: String, enabled: Boolean): Boolean {
        require(fileName == File(fileName).name) { "文件名不能包含路径分隔符" }
        val modsDir = File(gameDirForId(instanceId), "mods")
        val src = File(modsDir, fileName)
        val targetName = when {
            enabled && fileName.endsWith(".jar.disabled") -> fileName.removeSuffix(".disabled")
            !enabled && fileName.endsWith(".jar") -> fileName + ".disabled"
            else -> return src.isFile
        }
        val dst = File(modsDir, targetName)
        if (!src.isFile) return false
        if (dst.exists()) dst.delete()
        return src.renameTo(dst)
    }

    private fun gameDirForId(id: String): File = get(id)?.let { gameDir(it) } ?: File(instancesDir, id)

    private fun isSafeId(id: String): Boolean =
        id.isNotBlank() && id.length <= 64 && id.all { it.isLetterOrDigit() || it == '_' || it == '-' || it == '.' } &&
            !id.contains("..")
}
