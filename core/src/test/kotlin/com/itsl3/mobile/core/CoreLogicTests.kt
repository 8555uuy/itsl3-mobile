package com.itsl3.mobile.core

import com.itsl3.mobile.core.account.Account
import com.itsl3.mobile.core.account.AccountRepository
import com.itsl3.mobile.core.account.AccountType
import com.itsl3.mobile.core.download.DownloadMirrors
import com.itsl3.mobile.core.account.MicrosoftAuth
import com.itsl3.mobile.core.crypto.Ed25519Verifier
import com.itsl3.mobile.core.diagnostic.CrashAnalyzer
import com.itsl3.mobile.core.download.DownloadSourceMode
import com.itsl3.mobile.core.download.MinecraftDownloader
import com.itsl3.mobile.core.instance.InstanceManager
import com.itsl3.mobile.core.instance.MrpackImporter
import com.itsl3.mobile.core.java.JavaRuntimeRule
import com.itsl3.mobile.core.launch.LaunchPlanBuilder
import com.itsl3.mobile.core.launch.RendererOption
import com.itsl3.mobile.core.mojang.VersionSpecParser
import com.itsl3.mobile.core.net.HttpRequest
import com.itsl3.mobile.core.net.HttpResponse
import com.itsl3.mobile.core.net.HttpTransport
import com.itsl3.mobile.core.plugin.PluginBridge
import com.itsl3.mobile.core.rules.OsRule
import com.itsl3.mobile.core.rules.RuleEvaluator
import com.itsl3.mobile.core.runtime.ComponentCatalog
import com.itsl3.mobile.core.runtime.ComponentException
import com.itsl3.mobile.core.runtime.ComponentFile
import com.itsl3.mobile.core.runtime.ComponentManager
import com.itsl3.mobile.core.runtime.RuntimeComponent
import com.itsl3.mobile.core.share.InstanceShareData
import com.itsl3.mobile.core.share.ShareCodeCodec
import com.itsl3.mobile.core.share.ShareMod
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class FakeTransport(
    val responder: suspend (HttpRequest) -> HttpResponse,
    val streams: MutableMap<String, ByteArray> = mutableMapOf(),
    val failUrls: MutableSet<String> = mutableSetOf(),
) : HttpTransport {
    val requests = mutableListOf<HttpRequest>()
    override suspend fun execute(request: HttpRequest): HttpResponse {
        requests.add(request)
        if (request.url in failUrls) throw RuntimeException("simulated network failure")
        return responder(request)
    }
    override suspend fun openStream(url: String, headers: Map<String, String>, timeoutMs: Int): InputStream {
        if (url in failUrls) throw RuntimeException("simulated stream failure")
        val bytes = streams[url] ?: throw RuntimeException("no stream for $url")
        return ByteArrayInputStream(bytes)
    }
}

private fun sha1(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }

private fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

class CoreLogicTests {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun javaRuntimeMatching() {
        assertEquals(8, JavaRuntimeRule.requiredJavaMajor("1.8.9"))
        assertEquals(8, JavaRuntimeRule.requiredJavaMajor("1.16.5"))
        assertEquals(17, JavaRuntimeRule.requiredJavaMajor("1.17.1"))
        assertEquals(17, JavaRuntimeRule.requiredJavaMajor("1.20.4"))
        assertEquals(21, JavaRuntimeRule.requiredJavaMajor("1.20.5"))
        assertEquals(21, JavaRuntimeRule.requiredJavaMajor("1.21.4"))
    }

    @Test
    fun ruleEvaluatorAndroidRules() {
        val rules = listOf(
            OsRule("allow"),
            OsRule("disallow", osName = "windows"),
            OsRule("allow", osName = "android"),
        )
        assertTrue(RuleEvaluator.isAllowed(rules, RuleEvaluator.Context(osName = "linux", arch = "arm64")))
        assertFalse(RuleEvaluator.isAllowed(listOf(OsRule("allow", osName = "windows")), RuleEvaluator.Context(osName = "linux")))
        val featureRule = listOf(OsRule("allow", features = mapOf("is_quick_play_singleplayer" to true)))
        assertFalse(RuleEvaluator.isAllowed(featureRule))
        assertTrue(RuleEvaluator.isAllowed(featureRule, RuleEvaluator.Context(features = mapOf("is_quick_play_singleplayer" to true))))
    }

    @Test
    fun ed25519PureKotlinMatchesNodeVectorsAndJdk() {
        val pub = "8a88e3dd7409f195fd52db2d3cba5d72ca6709bf1d94121bf3748801b40f6f5c"
        assertTrue(Ed25519Verifier.verify(ByteArray(0), hexToBytes("778cda0634c021fae8b1a9fa655ba13230f6fcfc5c5d519afb0872ec9bf1d64241cc3eed8ad47270d86d30e762ad17677c6fb1797e35bca7eba30388257e020f"), pub))
        val msg = "itsl3-runtime-manifest-v1".toByteArray()
        val sig = hexToBytes("e3b90bbd093bb463792d842b37aae6eeeeb286f739235c28c10f5ef6056aa9a0cabc118f20870ba211509a38843bac17366bb4fb008bfbba5cd05f082766310b")
        assertTrue(Ed25519Verifier.verify(msg, sig, pub))
        assertFalse(Ed25519Verifier.verify(msg + byteArrayOf(0), sig, pub))

        // 与 JDK 17 原生 Ed25519 随机密钥交叉验证
        val kpg = java.security.KeyPairGenerator.getInstance("Ed25519")
        repeat(5) {
            val kp = kpg.generateKeyPair()
            val m = ("random message $it".repeat(100)).toByteArray()
            val s = Signature.getInstance("Ed25519").apply { initSign(kp.private); update(m) }.sign()
            val x509 = kp.public.encoded
            val rawPub = x509.takeLast(32).joinToString("") { b -> "%02x".format(b) }
            assertTrue(Ed25519Verifier.verify(m, s, rawPub))
        }
    }

    @Test
    fun shareCodeGoldenVectorAndTamperRejection() {
        val data = InstanceShareData(
            name = "我的生存",
            mcVersion = "1.20.1",
            loader = "fabric",
            loaderVersion = "0.16.5",
            ramMb = 3072,
            jvmArgs = "-XX:+UseG1GC -XX:MaxGCPauseMillis=50",
            touch = "default",
            mods = listOf(
                ShareMod("sodium.jar", "Sodium", "0.5.8"),
                ShareMod("lithium.jar", "Lithium", "0.11.2"),
            ),
        )
        val expected = "ITSL3-FCH6-MXKD-85S6-EWS2-78H2-TP2R-78NN-AWV5-8WRM-EGS0-5NC5-GEJD-C5W4-EGTG-C5TQ-6SAD-D5P6-RTBK-7MTK-08HC-49P6-YRB4-CNS2-4EH2-CSGP-4WK9-CCH2-R8KC-DXGP-8SBJ-ASJQ-4WV9-DXQ2-4EH2-60Q3-2DHE-6MH2-R8KD-CCH3-M8HH-5RS3-0BHH-48P2-4VBF-CHSJ-4EJV-FCH6-C8HT-49P6-JX38-D5TP-TBKA-C5S2-4B12-DRH3-M8JC-D5T6-GTBN-DMH2-R8KP-48X2-4C1E-64RJ-WCH2-FMP7-P8K6-48X2-4WVF-CHMQ-AV9E-D9GQ-48HC-49Q2-4EH2-ADQP-8TBN-DMH2-R8KP-48X2-4C1E-6MQ3-G8KX-BMP2-4VK1-DNJJ-4EH2-WT49-3SWT-GKKS-97Z5-NPC2-4B12-E9GP-TKB2-48X3-6C1Q-68P2-4X3F-ENHP-G8HT-49J6-ASK1-ENP7-88HC-49V2-4EHH-FQZJ-XADB"
        assertEquals(expected, ShareCodeCodec.encode(data))

        val decoded = ShareCodeCodec.decode(expected.lowercase())
        assertEquals("我的生存", decoded.name)
        assertEquals("1.20.1", decoded.mcVersion)
        assertEquals("fabric", decoded.loader)
        assertEquals(2, decoded.mods.size)
        assertEquals("lithium.jar", decoded.mods.first().file)

        val chars = expected.toCharArray()
        chars[expected.length - 3] = if (chars[expected.length - 3] != 'A') 'A' else 'B'
        var rejected = false
        try {
            ShareCodeCodec.decode(String(chars))
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("CRC 篡改必须被拒绝", rejected)
    }

    @Test
    fun offlineAccountUuidAndValidation() {
        val acc = AccountRepository.createOffline("Steve_123")
        assertEquals(acc.uuid, AccountRepository.offlineUuid("Steve_123"))
        assertTrue(acc.uuid.matches(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")))
        assertEquals(java.util.UUID.nameUUIDFromBytes("OfflinePlayer:Notch".toByteArray()).toString(), AccountRepository.offlineUuid("Notch"))
        assertTrue(runCatching { AccountRepository.createOffline("非法昵称") }.isFailure)
    }

    @Test
    fun microsoftDeviceCodeFullFlowWithMock() = runBlocking {
        var tokenCalls = 0
        val fake = FakeTransport(responder = { req ->
            when {
                req.url.endsWith("/devicecode") -> okJson("""{"device_code":"DEV123","user_code":"ABCD-EFGH","verification_uri":"https://www.microsoft.com/link","expires_in":900,"interval":1}""")
                req.url.endsWith("/token") -> {
                    tokenCalls++
                    if (tokenCalls == 1) HttpResponse(400, """{"error":"authorization_pending"}""".toByteArray())
                    else okJson("""{"access_token":"ms-access","refresh_token":"ms-refresh"}""")
                }
                req.url.contains("xboxlive.com") -> okJson("""{"Token":"XBL_TOKEN","DisplayClaims":{"xui":[{"uhs":"123456789"}]}}""")
                req.url.contains("xsts") -> okJson("""{"Token":"XSTS_TOKEN"}""")
                req.url.contains("login_with_xbox") -> okJson("""{"access_token":"mc-access-token"}""")
                req.url.endsWith("/minecraft/profile") -> {
                    assertEquals("Bearer mc-access-token", req.headers["Authorization"])
                    okJson("""{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}""")
                }
                else -> HttpResponse(404, ByteArray(0))
            }
        })
        var shownCode: String? = null
        val sleeps = mutableListOf<Long>()
        val auth = MicrosoftAuth(fake, "test-client-id", sleeper = { sleeps.add(it) })
        val account = auth.loginWithDeviceCode { shownCode = it.userCode }
        assertEquals("ABCD-EFGH", shownCode)
        assertEquals("Notch", account.username)
        assertEquals("069a79f4-44e9-4726-a5be-fca90e38aaf5", account.uuid)
        assertEquals(AccountType.MICROSOFT, account.type)
        assertEquals(2, tokenCalls)
        assertTrue(sleeps.isNotEmpty())
    }

    @Test
    fun versionInheritanceFabricAndMirrorFallback() = runBlocking {
        val clientBytes = "FAKE_CLIENT_JAR".toByteArray()
        val libBytes = "FAKE_LIBRARY_JAR".toByteArray()
        val assetBytes = "FAKE_ASSET".toByteArray()
        val vanillaJson = buildJsonObject {
            put("id", "1.20.1")
            put("type", "release")
            put("mainClass", "net.minecraft.client.main.Main")
            put("minecraftVersion", "1.20.1")
            put("assetIndex", buildJsonObject {
                put("id", "5"); put("url", "https://piston-meta.mojang.com/indexes/5.json"); put("sha1", "")
            })
            put("downloads", buildJsonObject {
                put("client", buildJsonObject {
                    put("url", "https://piston-data.mojang.com/client.jar")
                    put("sha1", sha1(clientBytes))
                })
            })
            put("libraries", kotlinx.serialization.json.JsonArray(listOf(
                kotlinx.serialization.json.JsonObject(mapOf(
                    "name" to kotlinx.serialization.json.JsonPrimitive("com.example:common:1.0"),
                    "rules" to kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonObject(mapOf("action" to kotlinx.serialization.json.JsonPrimitive("allow"))))),
                    "downloads" to buildJsonObject {
                        put("artifact", buildJsonObject {
                            put("path", "com/example/common/1.0/common-1.0.jar")
                            put("url", "https://libraries.minecraft.net/com/example/common/1.0/common-1.0.jar")
                            put("sha1", sha1(libBytes))
                        })
                    },
                )),
                kotlinx.serialization.json.JsonObject(mapOf(
                    "name" to kotlinx.serialization.json.JsonPrimitive("com.example:winonly:1.0"),
                    "rules" to kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonObject(mapOf(
                        "action" to kotlinx.serialization.json.JsonPrimitive("allow"),
                        "os" to kotlinx.serialization.json.JsonObject(mapOf("name" to kotlinx.serialization.json.JsonPrimitive("windows"))),
                    )))),
                )),
            )))
            put("arguments", buildJsonObject {
                put("game", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("--username"), kotlinx.serialization.json.JsonPrimitive("\${auth_player_name}"))))
                put("jvm", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("-Dos.name=Windows 10"), kotlinx.serialization.json.JsonPrimitive("-Xmx2G"))))
            })
        }.toString()
        val fabricProfile = buildJsonObject {
            put("id", "fabric-test")
            put("inheritsFrom", "1.20.1")
            put("mainClass", "net.fabricmc.loader.impl.launch.knot.KnotClient")
            put("libraries", kotlinx.serialization.json.JsonArray(listOf(
                kotlinx.serialization.json.JsonObject(mapOf(
                    "name" to kotlinx.serialization.json.JsonPrimitive("net.fabricmc:fabric-loader:0.16.5"),
                    "url" to kotlinx.serialization.json.JsonPrimitive("https://maven.fabricmc.net/"),
                )),
            )))
        }

        val assetIdxBytes = """{"objects":{"minecraft/sounds/test.ogg":{"hash":"${sha1(assetBytes)}","size":${assetBytes.size}}}}""".toByteArray()
        val fake = FakeTransport(
            responder = { req ->
                when (req.url) {
                    "https://bmclapi2.bangbang93.com/mc/game/version_manifest_v2.json" ->
                        okJson("""{"latest":{"release":"1.20.1","snapshot":"1.20.1"},"versions":[{"id":"1.20.1","type":"release","url":"https://piston-meta.mojang.com/v/1.20.1.json","sha1":""}]}""")
                    "https://piston-meta.mojang.com/v/1.20.1.json" -> okJson(vanillaJson)
                    "https://piston-meta.mojang.com/indexes/5.json" -> HttpResponse(200, assetIdxBytes)
                    else -> HttpResponse(404, ByteArray(0))
                }
            },
            streams = mutableMapOf(
                "https://piston-data.mojang.com/client.jar" to clientBytes,
                "https://libraries.minecraft.net/com/example/common/1.0/common-1.0.jar" to libBytes,
                "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.16.5/fabric-loader-0.16.5.jar" to libBytes,
                "https://resources.download.minecraft.net/${sha1(assetBytes).substring(0, 2)}/${sha1(assetBytes)}" to assetBytes,
            ),
        )
        // 模拟 BMCLAPI 下载镜像不可用 -> 自动回退官方地址
        fake.failUrls.add(DownloadMirrors.rewrite("https://piston-data.mojang.com/client.jar"))
        fake.failUrls.add(DownloadMirrors.rewrite("https://libraries.minecraft.net/com/example/common/1.0/common-1.0.jar"))

        val root = tmp.newFolder("mcroot")
        val dl = MinecraftDownloader(root, fake, DownloadSourceMode.BMCLAPI)
        val manifest = dl.fetchManifest()
        val entry = manifest.versions.first()
        val spec = dl.installVersion("fabric-1.20.1", fabricProfile, entry)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", spec.mainClass)
        assertEquals("1.20.1", spec.minecraftVersion)
        assertTrue(spec.libraries.none { it.isAllowed(RuleEvaluator.Context(osName = "linux", arch = "arm64")) && it.name.contains("winonly") })
        assertTrue(File(root, "versions/1.20.1/1.20.1.jar").isFile)
        assertTrue(File(root, "libraries/com/example/common/1.0/common-1.0.jar").isFile)
        assertFalse(File(root, "libraries/com/example/winonly/1.0/winonly-1.0.jar").exists())
        val idxObj = Json.parseToJsonElement(File(root, "assets/indexes/5.json").readText()).jsonObject
        val assetHash = idxObj["objects"]!!.jsonObject.values.first().jsonObject["hash"]!!.jsonPrimitive.content
        assertTrue(File(root, "assets/objects/${assetHash.substring(0, 2)}/$assetHash").isFile)
    }

    @Test
    fun mrpackOverridesAndZipSlipProtection() = runBlocking {
        val mrpack = File(tmp.root, "pack.mrpack")
        val cfgBytes = "option=1".toByteArray()
        ZipOutputStream(mrpack.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("modrinth.index.json"))
            z.write("""{"formatVersion":1,"game":"minecraft","name":"测试整合包","versionId":"1.0","dependencies":{"minecraft":"1.20.1","fabric-loader":"0.16.5"},"files":[{"path":"mods/sodium.jar","hashes":{"sha1":"abc"},"downloads":["https://example.com/sodium.jar"],"fileSize":10}]}""".toByteArray())
            z.closeEntry()
            z.putNextEntry(ZipEntry("overrides/config/options.txt"))
            z.write(cfgBytes)
            z.closeEntry()
            z.putNextEntry(ZipEntry("overrides/../evil.txt"))
            z.write("bad".toByteArray())
            z.closeEntry()
        }
        val fake = FakeTransport({ okJson("{}") })
        val importer = MrpackImporter(fake)
        val plan = importer.inspect(mrpack)
        assertEquals("1.20.1", plan.gameVersion)
        assertEquals("0.16.5", plan.fabricLoaderVersion)
        assertEquals(1, plan.files.size)
        assertEquals(2, plan.overrideCount)

        val target = File(tmp.root, "target")
        importer.extractOverrides(mrpack, target)
        assertTrue(File(target, "config/options.txt").isFile)
        assertFalse(File(target.parentFile, "evil.txt").exists())
    }

    @Test
    fun componentTarXzInstallAndSignedEnvelope() = runBlocking {
        // 构造 jre tar.xz（含 lib/server/libjvm.so）
        val soBytes = ByteArray(1024) { it.toByte() }
        fun buildTar(withEvil: Boolean): ByteArray {
            val b = ByteArrayOutputStream()
            XZCompressorOutputStream(b).use { xzOut ->
                TarArchiveOutputStream(xzOut).use { tar ->
                    val e = TarArchiveEntry("lib/server/libjvm.so")
                    e.size = soBytes.size.toLong()
                    tar.putArchiveEntry(e)
                    tar.write(soBytes)
                    tar.closeArchiveEntry()
                    if (withEvil) {
                        val evil = TarArchiveEntry("../escape.so")
                        evil.size = 3
                        tar.putArchiveEntry(evil)
                        tar.write("bad".toByteArray())
                        tar.closeArchiveEntry()
                    }
                }
            }
            return b.toByteArray()
        }
        val tarBytes = buildTar(false)
        val evilTarBytes = buildTar(true)
        val url = "https://runtime.example.com/jre17-arm64.tar.xz"

        // 用 JDK Ed25519 签名清单，验证纯 Kotlin 验签
        // 用 JDK 随机密钥对签名测试信封（交叉验证纯 Kotlin 验签器）
        val kpg = java.security.KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val pubHex = kpg.public.encoded.takeLast(32).joinToString("") { "%02x".format(it) }

        val catalog = ComponentCatalog(listOf(RuntimeComponent(
            id = "jre-17-arm64-v8a", kind = "jre", javaVersion = 17, abi = "arm64-v8a", version = "17.0.21",
            files = listOf(ComponentFile("jre.tar.xz", url, sha256(tarBytes), tarBytes.size.toLong())),
        )))
        val payload = ComponentManager.canonicalEnvelopePayload(catalog)
        val sig = Signature.getInstance("Ed25519").apply { initSign(kpg.private); update(payload) }.sign()
        val envelope = """{"version":1,"payload":"${Base64.getEncoder().encodeToString(payload)}","signature":"${Base64.getEncoder().encodeToString(sig)}"}"""

        val root = tmp.newFolder("rtroot")
        val mgr = ComponentManager(root, FakeTransport({ okJson("{}") }, mutableMapOf(url to tarBytes)), pubHex)
        val parsed = mgr.parseSignedCatalog(envelope)
        assertEquals(1, parsed.components.size)
        // 篡改签名内容必须失败
        val badEnv = envelope.replace("\"version\":1", "\"version\":2").replace("\"payload\":\"", "\"payload\":\"A")
        assertTrue(runCatching { mgr.parseSignedCatalog(badEnv) }.isFailure)

        val comp = parsed.components.first()
        mgr.install(comp)
        assertTrue(mgr.isInstalled("jre-17-arm64-v8a"))
        assertNotNull(mgr.findInstalledJre(17, "arm64-v8a"))
        assertTrue(File(root, "components/jre-17-arm64-v8a/lib/server/libjvm.so").isFile)
        assertFalse(File(root, "escape.so").exists())

        // 纯解压器直接喂越界包也必须抛异常
        assertTrue(runCatching { mgr.extractTarXz(ByteArrayInputStream(evilTarBytes), tmp.newFolder("single")) }.isFailure)
    }

    @Test
    fun crashAnalyzerRules() {
        val log = """
            [12:00:01] [main/INFO]: Loading
            java.lang.OutOfMemoryError: Metaspace
            java.lang.OutOfMemoryError: Java heap space
            Caused by: org.lwjgl.LWJGLException: Failed to create OpenGL context (EGL_BAD_MATCH)
            dlopen failed: cannot locate symbol "eglSwapBuffers"
        """.trimIndent()
        val result = CrashAnalyzer.analyze(log)
        val ids = result.map { it.ruleId }.toSet()
        assertTrue("MEM-001" in ids && "GPU-101" in ids && "RT-001" in ids)
        assertTrue(result.first { it.ruleId == "MEM-001" }.evidence.contains("Java heap space"))
    }

    @Test
    fun pluginBridgePermissionsAndItslpackParsing() {
        val pack = File(tmp.root, "plugin-workbench-1.0.0.itslpack")
        ZipOutputStream(pack.outputStream()).use { z ->
            z.putNextEntry(ZipEntry("plugin.json"))
            z.write("""{"id":"plugin-workbench","name":"插件开发工作台","version":"1.0.0","minAppVersion":"1.3.0","permissions":["ui.declare","files.fullAccess","network.listen","process.manage"]}""".toByteArray())
            z.closeEntry()
        }
        val info = PluginBridge.readFromItslpack(pack)
        assertEquals("plugin-workbench", info.id)
        val review = PluginBridge.reviewPermissions(info.permissions + "mods.read")
        assertTrue("ui.declare" in review.granted)
        assertTrue("mods.read" in review.granted)
        assertTrue("files.fullAccess" in review.rejected.keys)
        assertTrue("network.listen" in review.rejected.keys)
        assertTrue("process.manage" in review.rejected.keys)
    }

    @Test
    fun launchPlanBuilderArgsAndEnv() {
        val jsonObj = Json.parseToJsonElement("""{"id":"1.20.1","mainClass":"net.minecraft.client.main.Main","minecraftVersion":"1.20.1","javaVersion":{"majorVersion":17},"assetIndex":{"id":"5","url":"https://x","sha1":""},"arguments":{"game":["--username","${'$'}{auth_player_name}","--uuid","${'$'}{auth_uuid}"]}}""").jsonObject
        val spec = VersionSpecParser.parse(jsonObj)
        val inst = com.itsl3.mobile.core.instance.InstanceConfig(id = "i1", name = "测试", versionId = "1.20.1", ramMb = 4096)
        val acc = Account("offline:s", "Steve", "uuid-1234", com.itsl3.mobile.core.account.AccountType.OFFLINE)
        val plan = LaunchPlanBuilder.build(spec, inst, acc, "/data/mc", "/data/jre17", RendererOption.MOBILE_GLUES)
        assertTrue("-Xmx4096M" in plan.jvmArgs)
        assertEquals("net.minecraft.client.main.Main", plan.mainClass)
        assertEquals(listOf("--username", "Steve", "--uuid", "uuid1234", "--width", "1280", "--height", "720"), plan.programArgs)
        assertEquals("opengles3_mobileglues", plan.env["POJAV_RENDERER"])

        val gl4es = LaunchPlanBuilder.build(spec, inst, acc, "/data/mc", "/data/jre17", RendererOption.GL4ES)
        assertEquals("opengles2", gl4es.env["POJAV_RENDERER"])
        assertEquals("2", gl4es.env["LIBGL_ES"])
    }

    private fun okJson(s: String) = HttpResponse(200, s.toByteArray(Charsets.UTF_8))

    private fun hexToBytes(s: String): ByteArray = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()


    @Test
    fun officialSignedRuntimeCatalogCrossLanguageVerification() {
        val text = javaClass.classLoader!!.getResourceAsStream("runtime-catalog.json")!!.bufferedReader().readText()
        val mgr = ComponentManager(tmp.newFolder("catroot"), FakeTransport({ okJson("{}") }, mutableMapOf()), "b0b845445b126efdb6e13e6f1736dec7422096bc8f4dab764c3de89a076e9fdf")
        val cat = mgr.parseSignedCatalog(text)
        assertEquals(3, cat.components.size)
        assertEquals(listOf(8, 17, 21), cat.components.map { it.javaVersion })
        assertTrue(cat.components.all { it.files.size == 2 })
    }

    @Test
    fun fullJniArgsAssembleAndLwjglClasspathReplacement() = runBlocking {
        val root = tmp.newFolder("mcjni")
        val lwjglDir = File(root, "components/lwjgl/3.3.3").apply { mkdirs() }
        File(lwjglDir, "lwjgl.jar").writeText("a")
        File(lwjglDir, "lwjgl-3.3.3-merged-modules.jar").writeText("b")
        File(lwjglDir, "lwjgl-openal.jar").writeText("c")
        File(lwjglDir, "lwjgl-lwjglx.jar").writeText("d")
        val javaHome = File(root, "jre17").apply { File(this, "lib/server").mkdirs(); File(this, "lib/server/libjvm.so").writeText("so") }
        val profile = buildJsonObject {
            put("id", "1.20.1"); put("mainClass", "net.minecraft.client.main.Main")
            put("arguments", buildJsonObject {
                put("game", kotlinx.serialization.json.JsonArray(listOf("-username_placeholder".let { kotlinx.serialization.json.JsonPrimitive("--username") }, kotlinx.serialization.json.JsonPrimitive("\${auth_player_name}"), kotlinx.serialization.json.JsonPrimitive("--uuid"), kotlinx.serialization.json.JsonPrimitive("\${auth_uuid}"))))
                put("jvm", kotlinx.serialization.json.JsonArray(listOf(kotlinx.serialization.json.JsonPrimitive("-cp"), kotlinx.serialization.json.JsonPrimitive("\${classpath}"), kotlinx.serialization.json.JsonPrimitive("-XstartOnFirstThread"))))
            })
        }
        val spec = VersionSpecParser.parse(profile)
        val inst = com.itsl3.mobile.core.instance.InstanceConfig(id = "t1", name = "T", versionId = "1.20.1", ramMb = 4096, isolation = true)
        val acc = Account("a", "Steve", "1234567890abcdef1234567890abcdef", com.itsl3.mobile.core.account.AccountType.OFFLINE)
        val plan = LaunchPlanBuilder.build(spec, inst, acc, root.absolutePath, javaHome.absolutePath, RendererOption.MOBILE_GLUES, nativeLibDir = "/nativelib", cacio17Dir = root.absolutePath)
        assertEquals(javaHome.absolutePath + "/bin/java", plan.jniArgs.first())
        val cpIdx = plan.jniArgs.indexOf("-cp")
        assertTrue(cpIdx >= 0)
        val cp = plan.jniArgs[cpIdx + 1]
        assertFalse("lwjgl-lwjglx.jar" in cp) // LWJGL3 不加载 lwjglx 桥
        assertTrue("cp=$cp | jni=${plan.jniArgs}", cp.indexOf("lwjgl.jar") >= 0 && cp.indexOf("lwjgl.jar") < cp.indexOf("lwjgl-3.3.3-merged-modules.jar"))
        assertFalse("-XstartOnFirstThread" in plan.jniArgs)
        assertTrue("1234567890abcdef1234567890abcdef" in plan.programArgs)
        assertEquals("libmobileglues.so", plan.env["POJAVEXEC_EGL"])
        LaunchPlanBuilder.applyOptionsTxtOverrides(File(root, "inst"), 1920, 1080)
        val opt = File(root, "inst/options.txt").readText()
        assertTrue("overrideWidth:1920" in opt && "fullscreen:false" in opt)
    }
}
