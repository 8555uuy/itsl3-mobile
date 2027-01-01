// itsl3 Android JNI bridge — 直接调用桌面端同一份 itsl3_core 源码（GPL-3.0 / MIT 同源）。
#include <jni.h>
#ifdef __ANDROID__
#include <android/log.h>
#define LOG_W(fmt, ...) __android_log_print(ANDROID_LOG_WARN, kTag, fmt, ##__VA_ARGS__)
#else
#include <cstdio>
#define LOG_W(fmt, ...) std::fprintf(stderr, "[ItsL3CoreJNI] " fmt "\n", ##__VA_ARGS__)
#endif

#include <cstdint>
#include <exception>
#include <sstream>
#include <string>
#include <utility>
#include <vector>

#include "itsl3/AppVersion.h"
#include "itsl3/CrashDoctor.h"
#include "itsl3/DownloadScheduler.h"
#include "itsl3/DownloadSource.h"
#include "itsl3/InstanceShare.h"
#include "itsl3/JavaRecommendation.h"
#include "itsl3/JavaRequirement.h"
#include "itsl3/JavaRuntime.h"
#include "itsl3/LevelDat.h"
#include "itsl3/NeoForgeCatalog.h"
#include "itsl3/OfflineProfile.h"
#include "itsl3/TarGzArchive.h"
#include "itsl3/UpdateSignature.h"
#include "itsl3/ZipArchive.h"

namespace {

constexpr const char* kTag = "ItsL3CoreJNI";

std::string toCppString(JNIEnv* env, jstring str) {
    if (!str) return {};
    const jchar* chars = env->GetStringChars(str, nullptr);
    const jsize len = env->GetStringLength(str);
    std::string out;
    out.reserve(static_cast<size_t>(len) * 2);
    for (jsize i = 0; i < len; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len && chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
            cp = 0x10000 + ((cp - 0xD800) << 10) + (chars[i + 1] - 0xDC00);
            ++i;
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(str, chars);
    return out;
}

jstring toJString(JNIEnv* env, const std::string& s) {
    std::vector<jchar> u16;
    u16.reserve(s.size());
    size_t i = 0;
    while (i < s.size()) {
        const uint8_t c = static_cast<uint8_t>(s[i]);
        uint32_t cp = 0xFFFD;
        size_t need = 1;
        if (c < 0x80) { cp = c; need = 1; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < s.size()) { cp = ((c & 0x1F) << 6) | (static_cast<uint8_t>(s[i + 1]) & 0x3F); need = 2; }
        else if ((c & 0xF0) == 0xE0 && i + 2 < s.size()) {
            cp = ((c & 0x0F) << 12) | ((static_cast<uint8_t>(s[i + 1]) & 0x3F) << 6) | (static_cast<uint8_t>(s[i + 2]) & 0x3F);
            need = 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < s.size()) {
            cp = ((c & 0x07) << 18) | ((static_cast<uint8_t>(s[i + 1]) & 0x3F) << 12)
                 | ((static_cast<uint8_t>(s[i + 2]) & 0x3F) << 6) | (static_cast<uint8_t>(s[i + 3]) & 0x3F);
            need = 4;
        }
        i += need;
        if (cp <= 0xFFFF) {
            u16.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            u16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            u16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(u16.empty() ? reinterpret_cast<const jchar*>("") : u16.data(), static_cast<jsize>(u16.size()));
}

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 16);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    const char* hex = "0123456789abcdef";
                    out += "\\u00";
                    out.push_back(hex[(c >> 4) & 0xF]);
                    out.push_back(hex[c & 0xF]);
                } else {
                    out.push_back(static_cast<char>(c));
                }
        }
    }
    return out;
}

std::vector<std::string> fromStringArray(JNIEnv* env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    for (jsize i = 0; i < n; ++i) {
        auto item = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.push_back(toCppString(env, item));
        if (item) env->DeleteLocalRef(item);
    }
    return out;
}

jobjectArray toStringArray(JNIEnv* env, const std::vector<std::string>& items) {
    jclass cls = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(items.size()), cls, nullptr);
    for (size_t i = 0; i < items.size(); ++i) {
        jstring s = toJString(env, items[i]);
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    env->DeleteLocalRef(cls);
    return arr;
}

std::string stringListJson(const std::vector<std::string>& items) {
    std::string out = "[";
    for (size_t i = 0; i < items.size(); ++i) {
        if (i) out += ',';
        out += "\"" + jsonEscape(items[i]) + "\"";
    }
    out += "]";
    return out;
}

std::vector<std::string> parseSimpleStringArray(const std::string& json) {
    // 解析 ["a","b"] 形式的 JSON 字符串数组
    std::vector<std::string> out;
    std::string cur;
    bool inStr = false, esc = false;
    for (size_t i = 0; i < json.size(); ++i) {
        char c = json[i];
        if (!inStr) {
            if (c == '"') { inStr = true; cur.clear(); }
            continue;
        }
        if (esc) {
            switch (c) {
                case 'n': cur.push_back('\n'); break;
                case 'r': cur.push_back('\r'); break;
                case 't': cur.push_back('\t'); break;
                case 'b': cur.push_back('\b'); break;
                case 'f': cur.push_back('\f'); break;
                default: cur.push_back(c); break;
            }
            esc = false;
        } else if (c == '\\') {
            esc = true;
        } else if (c == '"') {
            inStr = false;
            out.push_back(cur);
        } else {
            cur.push_back(c);
        }
    }
    return out;
}

itsl3::SourceMode parseSourceMode(const std::string& m) {
    if (m == "official" || m == "OfficialOnly") return itsl3::SourceMode::OfficialOnly;
    if (m == "mirror" || m == "MirrorOnly") return itsl3::SourceMode::MirrorOnly;
    return itsl3::SourceMode::Auto;
}

std::vector<uint8_t> fromByteArray(JNIEnv* env, jbyteArray arr) {
    if (!arr) return {};
    const jsize n = env->GetArrayLength(arr);
    std::vector<uint8_t> out(static_cast<size_t>(n));
    if (n > 0) env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

jbyteArray toByteArray(JNIEnv* env, const std::string& s) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(s.size()));
    if (!s.empty()) env->SetByteArrayRegion(arr, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte*>(s.data()));
    return arr;
}

template <typename F>
jstring safeJString(JNIEnv* env, const char* what, F&& fn, const std::string& fallback = std::string()) {
    try {
        return toJString(env, fn());
    } catch (const std::exception& e) {
        LOG_W("%s failed: %s", what, e.what());
        return toJString(env, fallback);
    } catch (...) {
        LOG_W("%s failed with unknown exception", what);
        return toJString(env, fallback);
    }
}

template <typename F>
jint safeJInt(JNIEnv* env, const char* what, F&& fn, jint fallback = -1) {
    try {
        return static_cast<jint>(fn());
    } catch (const std::exception& e) {
        LOG_W("%s failed: %s", what, e.what());
        return fallback;
    } catch (...) {
        return fallback;
    }
}

} // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_crashDoctorAnalyze(JNIEnv* env, jobject, jstring log) {
    return safeJString(env, "crashDoctorAnalyze", [&] {
        const auto list = itsl3::CrashDoctor::analyze(toCppString(env, log));
        std::string out = "[";
        for (size_t i = 0; i < list.size(); ++i) {
            if (i) out += ',';
            out += "{\"ruleId\":\"" + jsonEscape(list[i].ruleId) + "\",\"summary\":\"" + jsonEscape(list[i].summary)
                   + "\",\"evidence\":\"" + jsonEscape(list[i].evidence) + "\",\"suggestions\":" + stringListJson(list[i].suggestions) + "}";
        }
        out += "]";
        return out;
    }, "[]");
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeIsLegacy(JNIEnv* env, jobject, jstring game) {
    return itsl3::NeoForgeCatalog::isLegacy(toCppString(env, game)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeMetadataUrl(JNIEnv* env, jobject, jstring game) {
    return toJString(env, itsl3::NeoForgeCatalog::metadataUrl(toCppString(env, game)));
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeParseMetadata(JNIEnv* env, jobject, jstring xml) {
    return safeJString(env, "neoForgeParseMetadata",
                       [&] { return stringListJson(itsl3::NeoForgeCatalog::parseMetadata(toCppString(env, xml))); }, "[]");
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeSelectVersion(JNIEnv* env, jobject, jstring game, jstring versionsJson, jstring requested) {
    return safeJString(env, "neoForgeSelectVersion", [&] {
        return itsl3::NeoForgeCatalog::selectVersion(toCppString(env, game),
                                                     parseSimpleStringArray(toCppString(env, versionsJson)),
                                                     toCppString(env, requested));
    }, "");
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeInstallerFileVersion(JNIEnv* env, jobject, jstring game, jstring selected) {
    return toJString(env, itsl3::NeoForgeCatalog::installerFileVersion(toCppString(env, game), toCppString(env, selected)));
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeInstallerUrl(JNIEnv* env, jobject, jstring game, jstring selected) {
    return toJString(env, itsl3::NeoForgeCatalog::installerUrl(toCppString(env, game), toCppString(env, selected)));
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_neoForgeRequiredJavaMajor(JNIEnv* env, jobject, jstring game) {
    return itsl3::NeoForgeCatalog::requiredJavaMajor(toCppString(env, game));
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaRequirementCompute(
    JNIEnv* env, jobject, jstring game, jstring releaseTime, jint jsonMajor, jstring loader,
    jstring loaderVersion, jboolean optiFine, jboolean strictOffline) {
    return safeJString(env, "javaRequirementCompute", [&] {
        itsl3::JavaRequirementInput in;
        in.gameVersion = toCppString(env, game);
        in.releaseTime = toCppString(env, releaseTime);
        in.jsonJavaMajor = jsonMajor;
        in.loader = toCppString(env, loader);
        in.loaderVersion = toCppString(env, loaderVersion);
        in.optiFine = optiFine == JNI_TRUE;
        in.strictOfflineAuth = strictOffline == JNI_TRUE;
        const auto r = itsl3::JavaRequirement::compute(in);
        return std::string("{\"minMajor\":") + std::to_string(r.minMajor)
               + ",\"maxMajor\":" + std::to_string(r.maxMajor)
               + ",\"preferredMajor\":" + std::to_string(r.preferredMajor)
               + ",\"description\":\"" + jsonEscape(r.description()) + "\"}";
    }, "{\"minMajor\":8,\"maxMajor\":999,\"preferredMajor\":17,\"description\":\"Java 17\"}");
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaCompareVersion(JNIEnv* env, jobject, jstring a, jstring b) {
    return itsl3::JavaRequirement::compareVersion(toCppString(env, a), toCppString(env, b));
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_splitCommandLine(JNIEnv* env, jobject, jstring text) {
    try {
        return toStringArray(env, itsl3::JavaRequirement::splitCommandLine(toCppString(env, text)));
    } catch (...) {
        return toStringArray(env, {});
    }
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_deduplicateArgs(JNIEnv* env, jobject, jobjectArray args, jboolean isJvm) {
    try {
        return toStringArray(env, itsl3::JavaRequirement::deduplicateArgs(fromStringArray(env, args), isJvm == JNI_TRUE));
    } catch (...) {
        return toStringArray(env, {});
    }
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaFeatureForGameVersion(JNIEnv* env, jobject, jstring game) {
    return itsl3::JavaRecommendation::featureForGameVersion(toCppString(env, game));
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaParseVersionOutput(JNIEnv* env, jobject, jstring output) {
    const auto info = itsl3::JavaRuntime::parseVersionOutput(toCppString(env, output));
    return toJString(env, std::string("{\"major\":") + std::to_string(info.major)
                          + ",\"version\":\"" + jsonEscape(info.version)
                          + "\",\"vendor\":\"" + jsonEscape(info.vendor) + "\"}");
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaParseMajor(JNIEnv* env, jobject, jstring v) {
    return itsl3::JavaRuntime::parseMajorFromVersion(toCppString(env, v));
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_javaSelectBestIndex(JNIEnv* env, jobject, jintArray majors, jint required) {
    std::vector<int> v;
    if (majors) {
        jsize n = env->GetArrayLength(majors);
        std::vector<jint> buf(n);
        env->GetIntArrayRegion(majors, 0, n, buf.data());
        v.assign(buf.begin(), buf.end());
    }
    return itsl3::JavaRuntime::selectBestIndex(v, required);
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_downloadMirrorUrl(JNIEnv* env, jobject, jstring url) {
    return toJString(env, itsl3::DownloadSource::mirrorUrl(toCppString(env, url)));
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_downloadCandidates(JNIEnv* env, jobject, jstring url, jstring mode) {
    const auto list = itsl3::DownloadSource::candidates(toCppString(env, url), parseSourceMode(toCppString(env, mode)));
    return toStringArray(env, list);
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_downloadManifestCandidates(JNIEnv* env, jobject, jstring mode) {
    return toStringArray(env, itsl3::DownloadSource::manifestCandidates(parseSourceMode(toCppString(env, mode))));
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_cfFileCandidates(JNIEnv* env, jobject, jint fileId, jstring filename) {
    return toStringArray(env, itsl3::DownloadSource::curseforgeFileCandidates(fileId, toCppString(env, filename)));
}

JNIEXPORT jlongArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_splitByteRanges(JNIEnv* env, jobject, jlong fileSize, jlong minPartSize, jint maxParts) {
    const auto ranges = itsl3::DownloadScheduler::splitRanges(fileSize, minPartSize, maxParts);
    std::vector<jlong> flat;
    for (const auto& r : ranges) { flat.push_back(r.start); flat.push_back(r.end); }
    jlongArray arr = env->NewLongArray(static_cast<jsize>(flat.size()));
    if (!flat.empty()) env->SetLongArrayRegion(arr, 0, static_cast<jsize>(flat.size()), flat.data());
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_downloadRetryDelayMs(JNIEnv* env, jobject, jint attempt) {
    return itsl3::DownloadScheduler::retryDelayMs(attempt);
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_downloadFormatSpeed(JNIEnv* env, jobject, jlong bps) {
    return toJString(env, itsl3::DownloadScheduler::formatSpeed(bps));
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_offlineIsValidName(JNIEnv* env, jobject, jstring name) {
    return itsl3::OfflineProfile::isValidName(toCppString(env, name)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_offlineUuidFromMd5Hex(JNIEnv* env, jobject, jstring md5Hex) {
    return toJString(env, itsl3::OfflineProfile::uuidFromMd5Hex(toCppString(env, md5Hex)));
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_levelDatParse(JNIEnv* env, jobject, jstring path) {
    const auto info = itsl3::LevelDat::parseFile(toCppString(env, path));
    return toJString(env, std::string("{\"valid\":") + (info.valid ? "true" : "false")
                          + ",\"levelName\":\"" + jsonEscape(info.levelName)
                          + "\",\"versionName\":\"" + jsonEscape(info.versionName)
                          + "\",\"lastTimePlayed\":" + std::to_string(info.lastTimePlayed) + "}");
}

JNIEXPORT jobjectArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipEntries(JNIEnv* env, jobject, jstring zipPath) {
    try {
        std::string err;
        auto list = itsl3::ZipArchive::entries(toCppString(env, zipPath), &err);
        return toStringArray(env, list);
    } catch (...) { return toStringArray(env, {}); }
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipExtractAll(JNIEnv* env, jobject, jstring zipPath, jstring destDir) {
    return safeJInt(env, "zipExtractAll", [&] {
        std::string err;
        return itsl3::ZipArchive::extractAll(toCppString(env, zipPath), toCppString(env, destDir), &err);
    });
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipExtractEntry(JNIEnv* env, jobject, jstring zipPath, jstring entry, jstring destDir) {
    return safeJInt(env, "zipExtractEntry", [&] {
        std::string err;
        return itsl3::ZipArchive::extractEntry(toCppString(env, zipPath), toCppString(env, entry),
                                               toCppString(env, destDir), &err) ? 1 : 0;
    }, 0) == 1 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipCompressDirectory(JNIEnv* env, jobject, jstring zipPath, jstring sourceDir) {
    return safeJInt(env, "zipCompressDirectory", [&] {
        std::string err;
        return itsl3::ZipArchive::compressDirectory(toCppString(env, zipPath), toCppString(env, sourceDir), &err) ? 1 : 0;
    }, 0) == 1 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipReadEntry(JNIEnv* env, jobject, jstring zipPath, jstring entry, jint maxBytes) {
    try {
        std::string out, err;
        if (!itsl3::ZipArchive::readEntry(toCppString(env, zipPath), toCppString(env, entry),
                                          &out, static_cast<size_t>(maxBytes), &err)) {
            return nullptr;
        }
        return toByteArray(env, out);
    } catch (...) {
        return nullptr;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipWriteFiles(JNIEnv* env, jobject, jstring zipPath,
                                                         jobjectArray entryNames, jobjectArray contents) {
    try {
        auto names = fromStringArray(env, entryNames);
        std::vector<std::pair<std::string, std::string>> files;
        for (size_t i = 0; i < names.size() && contents && i < static_cast<size_t>(env->GetArrayLength(contents)); ++i) {
            auto barr = static_cast<jbyteArray>(env->GetObjectArrayElement(contents, static_cast<jsize>(i)));
            auto bytes = fromByteArray(env, barr);
            if (barr) env->DeleteLocalRef(barr);
            files.emplace_back(names[i], std::string(reinterpret_cast<const char*>(bytes.data()), bytes.size()));
        }
        std::string err;
        return itsl3::ZipArchive::writeFiles(toCppString(env, zipPath), files, &err) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_zipIsSafeEntryName(JNIEnv* env, jobject, jstring name) {
    return itsl3::ZipArchive::isSafeEntryName(toCppString(env, name)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_tarGzExtractAll(JNIEnv* env, jobject, jstring path, jstring destDir) {
    return safeJInt(env, "tarGzExtractAll", [&] {
        std::string err;
        return itsl3::TarGzArchive::extractAll(toCppString(env, path), toCppString(env, destDir), &err);
    });
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_verifyEd25519(JNIEnv* env, jobject, jbyteArray msg, jbyteArray sig, jstring pubHex) {
    auto m = fromByteArray(env, msg);
    auto s = fromByteArray(env, sig);
    const std::string hex = toCppString(env, pubHex);
    if (s.size() != 64 || hex.size() != 64) return JNI_FALSE;
    std::vector<uint8_t> pk;
    for (size_t i = 0; i < 64; i += 2) {
        auto nib = [](char c) -> int {
            if (c >= '0' && c <= '9') return c - '0';
            if (c >= 'a' && c <= 'f') return c - 'a' + 10;
            if (c >= 'A' && c <= 'F') return c - 'A' + 10;
            return -1;
        };
        int hi = nib(hex[i]), lo = nib(hex[i + 1]);
        if (hi < 0 || lo < 0) return JNI_FALSE;
        pk.push_back(static_cast<uint8_t>((hi << 4) | lo));
    }
    const uint8_t* mptr = m.empty() ? reinterpret_cast<const uint8_t*>("itsl3") : m.data();
    return itsl3::verifyEd25519(mptr, m.size(), s.data(), pk.data()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_appVersionIsValid(JNIEnv* env, jobject, jstring v) {
    return itsl3::AppVersion::isValid(toCppString(env, v)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_appVersionCompare(JNIEnv* env, jobject, jstring a, jstring b) {
    return itsl3::AppVersion::compare(toCppString(env, a), toCppString(env, b));
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_appVersionIsNewer(JNIEnv* env, jobject, jstring candidate, jstring current) {
    return itsl3::AppVersion::isNewer(toCppString(env, candidate), toCppString(env, current)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_appVersionIsNewerIgnoringPre(JNIEnv* env, jobject, jstring candidate, jstring current) {
    return itsl3::AppVersion::isNewerIgnoringPre(toCppString(env, candidate), toCppString(env, current)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_shareEncode(
    JNIEnv* env, jobject, jstring name, jstring mc, jstring loader, jstring loaderVersion,
    jint ramMb, jstring jvmArgs, jstring touch, jobjectArray modFiles, jobjectArray modNames, jobjectArray modVersions) {
    return safeJString(env, "shareEncode", [&] {
        itsl3::InstanceShareData d;
        d.name = toCppString(env, name);
        d.mcVersion = toCppString(env, mc);
        d.loader = toCppString(env, loader);
        d.loaderVersion = toCppString(env, loaderVersion);
        d.ramMb = ramMb;
        d.jvmArgs = toCppString(env, jvmArgs);
        d.touch = toCppString(env, touch);
        auto fs = fromStringArray(env, modFiles);
        auto ns = fromStringArray(env, modNames);
        auto vs = fromStringArray(env, modVersions);
        for (size_t i = 0; i < fs.size(); ++i) {
            itsl3::ShareModEntry m;
            m.file = fs[i];
            m.name = i < ns.size() ? ns[i] : fs[i];
            m.version = i < vs.size() ? vs[i] : "";
            d.mods.push_back(m);
        }
        return itsl3::InstanceShareCodec::encode(d);
    }, "");
}

JNIEXPORT jstring JNICALL
Java_com_itsl3_mobile_corebridge_ItsL3Core_shareDecode(JNIEnv* env, jobject, jstring code) {
    try {
        const auto d = itsl3::InstanceShareCodec::decode(toCppString(env, code));
        std::string mods = "[";
        for (size_t i = 0; i < d.mods.size(); ++i) {
            if (i) mods += ',';
            mods += "{\"file\":\"" + jsonEscape(d.mods[i].file) + "\",\"name\":\"" + jsonEscape(d.mods[i].name)
                    + "\",\"version\":\"" + jsonEscape(d.mods[i].version) + "\"}";
        }
        mods += "]";
        return toJString(env, std::string("{\"ok\":true,\"name\":\"") + jsonEscape(d.name)
                              + "\",\"mc\":\"" + jsonEscape(d.mcVersion)
                              + "\",\"loader\":\"" + jsonEscape(d.loader)
                              + "\",\"loaderVersion\":\"" + jsonEscape(d.loaderVersion)
                              + "\",\"ramMb\":" + std::to_string(d.ramMb)
                              + ",\"jvmArgs\":\"" + jsonEscape(d.jvmArgs)
                              + "\",\"touch\":\"" + jsonEscape(d.touch)
                              + "\",\"mods\":" + mods + "}");
    } catch (const std::exception& e) {
        return toJString(env, std::string("{\"ok\":false,\"error\":\"") + jsonEscape(e.what()) + "\"}");
    } catch (...) {
        return toJString(env, "{\"ok\":false,\"error\":\"分享码格式错误\"}");
    }
}

} // extern "C"
