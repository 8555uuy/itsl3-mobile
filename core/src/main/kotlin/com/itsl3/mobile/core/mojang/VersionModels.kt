package com.itsl3.mobile.core.mojang

import com.itsl3.mobile.core.rules.OsRule
import com.itsl3.mobile.core.rules.RuleEvaluator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class VersionManifestEntry(
    val id: String,
    val type: String,
    val url: String,
    val sha1: String = "",
    val releaseTime: String = "",
)

data class VersionManifest(
    val release: String,
    val snapshot: String,
    val versions: List<VersionManifestEntry>,
)

data class Artifact(
    val path: String,
    val url: String,
    val sha1: String = "",
    val size: Long = 0L,
)

data class LibrarySpec(
    val name: String,
    val mavenUrl: String = "https://libraries.minecraft.net/",
    val artifact: Artifact? = null,
    val rules: List<OsRule> = emptyList(),
    val nativeClassifiers: Map<String, String> = emptyMap(),
) {
    val groupArtifact: String get() {
        val parts = name.split(":")
        return if (parts.size >= 2) "${parts[0]}:${parts[1]}" else name
    }

    /** 解析实际下载用的普通 jar（跳过 Android 不适用的桌面 natives classifier）。 */
    fun resolveArtifact(arch: String = "arm64"): Artifact? {
        artifact?.let { if (it.path.endsWith(".jar")) return it }
        // 只有 natives 分类器的桌面库（如部分 LWJGL native 包）交给运行时组件包提供，不拉桌面 jar
        if (artifact == null && nativeClassifiers.isNotEmpty() && mavenUrl == "https://libraries.minecraft.net/") return null
        // 兼容 Fabric 等模组加载器提供的 Maven 根 URL（无 downloads.artifact）
        if (name.isEmpty()) return null
        val parts = name.split(":")
        if (parts.size < 3 || parts.size > 5) return null
        val (group, artifactId, version) = parts
        val classifier = if (parts.size >= 4) parts[3] else null
        if (classifier != null && classifier.startsWith("natives")) return null
        val path = "${group.replace('.', '/')}/$artifactId/$version/$artifactId-$version" +
            (classifier?.let { "-$it" } ?: "") + ".jar"
        return Artifact(path = path, url = mavenUrl.trimEnd('/') + "/" + path)
    }

    fun isAllowed(rulesContext: RuleEvaluator.Context): Boolean =
        RuleEvaluator.isAllowed(rules, rulesContext)
}

data class VersionSpec(
    val id: String,
    val type: String = "release",
    val inheritsFrom: String? = null,
    val mainClass: String,
    val minecraftVersion: String,
    val javaMajorVersion: Int,
    val assetIndexId: String,
    val assetIndexUrl: String,
    val assetIndexSha1: String,
    val client: Artifact?,
    val libraries: List<LibrarySpec>,
    val gameArguments: List<String>,
    val jvmArguments: List<String>,
    val rawJson: JsonObject,
)

object VersionSpecParser {
    val json: Json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseManifest(text: String): VersionManifest {
        val root = json.parseToJsonElement(text).jsonObject
        val latest = root["latest"]?.jsonObject
        return VersionManifest(
            release = latest?.get("release")?.jsonPrimitive?.contentOrNull.orEmpty(),
            snapshot = latest?.get("snapshot")?.jsonPrimitive?.contentOrNull.orEmpty(),
            versions = (root["versions"] as? JsonArray).orEmpty().mapNotNull { el ->
                val o = el as? JsonObject ?: return@mapNotNull null
                val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                VersionManifestEntry(
                    id = id,
                    type = o["type"]?.jsonPrimitive?.contentOrNull ?: "release",
                    url = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    sha1 = o["sha1"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    releaseTime = o["releaseTime"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            },
        )
    }

    /** 解析单份 Mojang / Fabric / 加载器 version JSON；inheritFrom 合并由 [mergeInherited] 完成。 */
    fun parse(jsonObj: JsonObject, fallbackMcVersion: String = ""): VersionSpec {
        val id = jsonObj["id"]?.jsonPrimitive?.contentOrNull ?: "unknown"
        val inherits = jsonObj["inheritsFrom"]?.jsonPrimitive?.contentOrNull
        val mcVersion = jsonObj["minecraftVersion"]?.jsonPrimitive?.contentOrNull
            ?: fallbackMcVersion.ifEmpty { id }
        val assetIdxObj = jsonObj["assetIndex"] as? JsonObject
        val assetId = assetIdxObj?.get("id")?.jsonPrimitive?.contentOrNull
            ?: jsonObj["assets"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val assetUrl = assetIdxObj?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        val assetSha1 = assetIdxObj?.get("sha1")?.jsonPrimitive?.contentOrNull.orEmpty()

        val clientObj = (jsonObj["downloads"] as? JsonObject)?.get("client") as? JsonObject
        val client = clientObj?.let {
            Artifact(
                path = "versions/$id/$id.jar",
                url = it["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                sha1 = it["sha1"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                size = it["size"]?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }

        val libs = (jsonObj["libraries"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val name = o["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val rules = parseRules(o["rules"] as? JsonArray)
            val nativeClassifiers = linkedMapOf<String, String>()
            (o["natives"] as? JsonObject)?.entries?.forEach { (k, v) ->
                v.jsonPrimitive.contentOrNull?.let { nativeClassifiers[k] = it }
            }
            val downloads = o["downloads"] as? JsonObject
            val artObj = downloads?.get("artifact") as? JsonObject
            val artifact = if (artObj != null) {
                Artifact(
                    path = artObj["path"]?.jsonPrimitive?.contentOrNull ?: mavenPath(name),
                    url = artObj["url"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    sha1 = artObj["sha1"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    size = artObj["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                )
            } else {
                null
            }
            LibrarySpec(
                name = name,
                mavenUrl = o["url"]?.jsonPrimitive?.contentOrNull ?: "https://libraries.minecraft.net/",
                artifact = artifact ?: if (o["url"] == null) fallbackArtifactByName(name) else null,
                rules = rules,
                nativeClassifiers = nativeClassifiers,
            )
        }

        val argsObj = jsonObj["arguments"] as? JsonObject
        val gameArgs: List<String>
        val jvmArgs: List<String>
        if (argsObj != null) {
            gameArgs = parseArgumentList(argsObj["game"] as? JsonArray)
            jvmArgs = parseArgumentList(argsObj["jvm"] as? JsonArray)
        } else {
            val legacy = jsonObj["minecraftArguments"]?.jsonPrimitive?.contentOrNull.orEmpty()
            gameArgs = legacy.split(Regex("\\s+")).filter { it.isNotBlank() }
            jvmArgs = emptyList()
        }

        return VersionSpec(
            id = id,
            type = jsonObj["type"]?.jsonPrimitive?.contentOrNull ?: "release",
            inheritsFrom = inherits,
            mainClass = jsonObj["mainClass"]?.jsonPrimitive?.contentOrNull ?: "net.minecraft.client.main.Main",
            minecraftVersion = mcVersion,
            javaMajorVersion = ((jsonObj["javaVersion"] as? JsonObject)?.get("majorVersion")?.jsonPrimitive?.intOrNull)
                ?: com.itsl3.mobile.core.java.JavaRuntimeRule.requiredJavaMajor(mcVersion),
            assetIndexId = assetId,
            assetIndexUrl = assetUrl,
            assetIndexSha1 = assetSha1,
            client = client,
            libraries = libs,
            gameArguments = gameArgs,
            jvmArguments = jvmArgs,
            rawJson = jsonObj,
        )
    }

    private fun parseRules(arr: JsonArray?): List<OsRule> = arr.orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val os = o["os"] as? JsonObject
        val features = (o["features"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
            val b = v.jsonPrimitive.contentOrNull?.toBooleanStrictOrNull() ?: return@mapNotNull null
            k to b
        }?.toMap() ?: emptyMap()
        OsRule(
            action = o["action"]?.jsonPrimitive?.contentOrNull ?: "allow",
            osName = os?.get("name")?.jsonPrimitive?.contentOrNull,
            osArch = os?.get("arch")?.jsonPrimitive?.contentOrNull,
            osVersion = os?.get("version")?.jsonPrimitive?.contentOrNull,
            features = features,
        )
    }

    private fun parseArgumentList(arr: JsonArray?): List<String> = arr.orEmpty().flatMap { el ->
        when (el) {
            is JsonArray -> el.mapNotNull { it.jsonPrimitive.contentOrNull }
            is kotlinx.serialization.json.JsonPrimitive -> listOfNotNull(el.contentOrNull)
            else -> emptyList()
        }
    }

    fun mavenPath(name: String): String {
        val parts = name.split(":")
        if (parts.size < 3) return name
        val group = parts[0].replace('.', '/')
        val artifact = parts[1]
        val version = parts[2]
        val classifier = parts.getOrNull(3)?.let { "-$it" } ?: ""
        return "$group/$artifact/$version/$artifact-$version$classifier.jar"
    }

    private fun fallbackArtifactByName(name: String): Artifact? {
        val parts = name.split(":")
        if (parts.size < 3 || parts.getOrNull(3)?.startsWith("natives") == true) return null
        return Artifact(path = mavenPath(name), url = "https://libraries.minecraft.net/" + mavenPath(name))
    }

    /** 把子 profile（如 Fabric）合并到父 profile（Vanilla）：子覆盖主类/参数，库按 group:artifact 去重合并。 */
    fun mergeInherited(parent: VersionSpec, child: VersionSpec): VersionSpec {
        val mergedLibs = LinkedHashMap<String, LibrarySpec>()
        for (lib in parent.libraries) mergedLibs[lib.groupArtifact] = lib
        for (lib in child.libraries) mergedLibs[lib.groupArtifact] = lib
        val mergedJvm = (parent.jvmArguments + child.jvmArguments).distinct()
        return VersionSpec(
            id = child.id,
            type = child.type,
            inheritsFrom = child.inheritsFrom,
            mainClass = child.mainClass.ifBlank { parent.mainClass },
            minecraftVersion = parent.minecraftVersion,
            javaMajorVersion = if (child.javaMajorVersion > 0) child.javaMajorVersion else parent.javaMajorVersion,
            assetIndexId = child.assetIndexId.ifBlank { parent.assetIndexId },
            assetIndexUrl = child.assetIndexUrl.ifBlank { parent.assetIndexUrl },
            assetIndexSha1 = child.assetIndexSha1.ifBlank { parent.assetIndexSha1 },
            client = child.client ?: parent.client,
            libraries = mergedLibs.values.toList(),
            gameArguments = if (child.gameArguments.isNotEmpty()) child.gameArguments else parent.gameArguments,
            jvmArguments = mergedJvm,
            rawJson = JsonObject(parent.rawJson + child.rawJson),
        )
    }
}

private operator fun JsonObject.plus(override: JsonObject): JsonObject {
    val m = LinkedHashMap<String, JsonElement>(this)
    m.putAll(override)
    return JsonObject(m)
}
