package com.itsl3.mobile.corebridge

/**
 * 直接桥接电脑版桌面仓库的 `itsl3_core`（src/core 下全部 .cpp，纯 C++17）编译产物 libitsl3core_jni.so。
 * 手机端不重复实现：崩溃诊断、NeoForge 目录、Java 需求与版本规则、下载源镜像/分片策略、离线 UUID、
 * level.dat 解析、Zip/TarGz 安全压缩解压、Ed25519 验签、App 版本比较、ITSL3- 分享码。
 */
object ItsL3Core {
    init {
        val hostOverride = System.getProperty("itsl3.core.native.path")
        if (!hostOverride.isNullOrBlank()) System.load(hostOverride) else System.loadLibrary("itsl3core_jni")
    }

    // CrashDoctor
    external fun crashDoctorAnalyze(log: String): String

    // NeoForgeCatalog
    external fun neoForgeIsLegacy(gameVersion: String): Boolean
    external fun neoForgeMetadataUrl(gameVersion: String): String
    external fun neoForgeParseMetadata(xml: String): String
    external fun neoForgeSelectVersion(gameVersion: String, versionsJson: String, requested: String): String
    external fun neoForgeInstallerFileVersion(gameVersion: String, selected: String): String
    external fun neoForgeInstallerUrl(gameVersion: String, selected: String): String
    external fun neoForgeRequiredJavaMajor(gameVersion: String): Int

    // JavaRequirement / JavaRuntime / JavaRecommendation
    external fun javaRequirementCompute(
        gameVersion: String, releaseTime: String, jsonJavaMajor: Int, loader: String,
        loaderVersion: String, optiFine: Boolean, strictOfflineAuth: Boolean
    ): String
    external fun javaCompareVersion(a: String, b: String): Int
    external fun splitCommandLine(text: String): Array<String>
    external fun deduplicateArgs(args: Array<String>, isJvm: Boolean): Array<String>
    external fun javaFeatureForGameVersion(gameVersion: String): Int
    external fun javaParseVersionOutput(output: String): String
    external fun javaParseMajor(version: String): Int
    external fun javaSelectBestIndex(majors: IntArray, requiredMajor: Int): Int

    // DownloadSource / DownloadScheduler
    external fun downloadMirrorUrl(officialUrl: String): String
    external fun downloadCandidates(officialUrl: String, sourceMode: String): Array<String>
    external fun downloadManifestCandidates(sourceMode: String): Array<String>
    external fun cfFileCandidates(fileId: Int, filename: String): Array<String>
    external fun splitByteRanges(fileSize: Long, minPartSize: Long, maxParts: Int): LongArray
    external fun downloadRetryDelayMs(attempt: Int): Int
    external fun downloadFormatSpeed(bytesPerSecond: Long): String

    // OfflineProfile / LevelDat
    external fun offlineIsValidName(name: String): Boolean
    external fun offlineUuidFromMd5Hex(md5Hex: String): String
    external fun levelDatParse(path: String): String

    // ZipArchive / TarGzArchive
    external fun zipEntries(zipPath: String): Array<String>
    external fun zipExtractAll(zipPath: String, destDir: String): Int
    external fun zipExtractEntry(zipPath: String, entryName: String, destDir: String): Boolean
    external fun zipCompressDirectory(zipPath: String, sourceDir: String): Boolean
    external fun zipReadEntry(zipPath: String, entryName: String, maxBytes: Int): ByteArray?
    external fun zipWriteFiles(zipPath: String, entryNames: Array<String>, contents: Array<ByteArray>): Boolean
    external fun zipIsSafeEntryName(name: String): Boolean
    external fun tarGzExtractAll(archivePath: String, destDir: String): Int

    // UpdateSignature / AppVersion
    external fun verifyEd25519(message: ByteArray, signature: ByteArray, publicKeyHex: String): Boolean
    external fun appVersionIsValid(v: String): Boolean
    external fun appVersionCompare(a: String, b: String): Int
    external fun appVersionIsNewer(candidate: String, current: String): Boolean
    external fun appVersionIsNewerIgnoringPre(candidate: String, current: String): Boolean

    // InstanceShareCodec
    external fun shareEncode(
        name: String, mcVersion: String, loader: String, loaderVersion: String, ramMb: Int,
        jvmArgs: String, touch: String, modFiles: Array<String>, modNames: Array<String>, modVersions: Array<String>
    ): String
    external fun shareDecode(code: String): String
}
