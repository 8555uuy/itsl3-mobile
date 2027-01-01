#pragma once
#include <cstdint>
#include <string>
#include <vector>

namespace itsl3 {

struct ShareModEntry {
    std::string file;
    std::string name;
    std::string version;
};

struct InstanceShareData {
    std::string name;
    std::string mcVersion;
    std::string loader = "vanilla";
    std::string loaderVersion;
    int ramMb = 3072;
    std::string jvmArgs;
    std::string touch;
    std::vector<ShareModEntry> mods;
};

// itsl3 跨端实例分享码（ITSL3- 前缀 + 4 字符分组 Crockford Base32 + 4 字节大端 CRC32）
// 与手机版 core/share/ShareCodeCodec.kt 的 v1 格式逐字节兼容。
class InstanceShareCodec {
public:
    static std::string encode(const InstanceShareData& data);
    static InstanceShareData decode(const std::string& code);
    static uint32_t crc32(const uint8_t* data, size_t len);
};

} // namespace itsl3
