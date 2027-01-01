#include "itsl3/InstanceShare.h"

#include <algorithm>
#include <cctype>
#include <cstring>
#include <stdexcept>

namespace itsl3 {
namespace {

constexpr const char* kAlphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
constexpr const char* kPrefix = "ITSL3-";

std::string jsonEscape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 2);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            default:
                if (c < 0x20) {
                    const char hex[] = "0123456789abcdef";
                    out += "\\u00";
                    out += hex[(c >> 4) & 0xF];
                    out += hex[c & 0xF];
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

std::string encodeBase32(const std::vector<uint8_t>& bytes) {
    std::string out;
    uint32_t buf = 0;
    int bits = 0;
    for (uint8_t b : bytes) {
        buf = (buf << 8) | b;
        bits += 8;
        while (bits >= 5) {
            bits -= 5;
            out += kAlphabet[(buf >> bits) & 0x1F];
        }
    }
    if (bits > 0) out += kAlphabet[(buf << (5 - bits)) & 0x1F];
    return out;
}

std::vector<uint8_t> decodeBase32(const std::string& text) {
    std::vector<uint8_t> out;
    uint32_t buf = 0;
    int bits = 0;
    for (char raw : text) {
        if (raw == '-' || std::isspace(static_cast<unsigned char>(raw))) continue;
        char ch = static_cast<char>(std::toupper(static_cast<unsigned char>(raw)));
        if (ch == 'O') ch = '0';
        else if (ch == 'I' || ch == 'L') ch = '1';
        const char* pos = std::strchr(kAlphabet, ch);
        if (!pos || ch == '\0') throw std::runtime_error("分享码包含非法字符");
        const int v = static_cast<int>(pos - kAlphabet);
        buf = (buf << 5) | static_cast<uint32_t>(v);
        bits += 5;
        if (bits >= 8) {
            bits -= 8;
            out.push_back(static_cast<uint8_t>((buf >> bits) & 0xFF));
        }
    }
    return out;
}

// 针对本格式的小规模 JSON 解析器（支持对象/数组/字符串/整数）
class JsonCursor {
public:
    explicit JsonCursor(const std::string& src) : s(src) {}

    void ws() { while (pos < s.size() && std::isspace(static_cast<unsigned char>(s[pos]))) ++pos; }
    char peek() { ws(); return pos < s.size() ? s[pos] : '\0'; }
    char get() { if (pos >= s.size()) throw std::runtime_error("JSON 提前结束"); return s[pos++]; }

    std::string str() {
        if (get() != '"') throw std::runtime_error("期望字符串");
        std::string out;
        while (true) {
            char c = get();
            if (c == '"') break;
            if (c != '\\') { out += c; continue; }
            char e = get();
            switch (e) {
                case '"': out += '"'; break;
                case '\\': out += '\\'; break;
                case '/': out += '/'; break;
                case 'n': out += '\n'; break;
                case 'r': out += '\r'; break;
                case 't': out += '\t'; break;
                case 'b': out += '\b'; break;
                case 'f': out += '\f'; break;
                case 'u': {
                    // 仅处理基本 ASCII 转义；其余 \uXXXX 用占位符避免错误截断
                    unsigned code = 0;
                    for (int i = 0; i < 4; ++i) {
                        char h = get();
                        code <<= 4;
                        if (h >= '0' && h <= '9') code |= (h - '0');
                        else if (h >= 'a' && h <= 'f') code |= (h - 'a' + 10);
                        else if (h >= 'A' && h <= 'F') code |= (h - 'A' + 10);
                        else throw std::runtime_error("非法 \\u 转义");
                    }
                    if (code < 0x80) out += static_cast<char>(code);
                    else if (code < 0x800) {
                        out += static_cast<char>(0xC0 | (code >> 6));
                        out += static_cast<char>(0x80 | (code & 0x3F));
                    } else {
                        out += static_cast<char>(0xE0 | (code >> 12));
                        out += static_cast<char>(0x80 | ((code >> 6) & 0x3F));
                        out += static_cast<char>(0x80 | (code & 0x3F));
                    }
                    break;
                }
                default: throw std::runtime_error("未知转义序列");
            }
        }
        return out;
    }

    int64_t number() {
        ws();
        std::string num;
        while (pos < s.size() && (s[pos] == '-' || (s[pos] >= '0' && s[pos] <= '9'))) num += s[pos++];
        if (num.empty() || num == "-") throw std::runtime_error("期望整数");
        return std::stoll(num);
    }

    void expect(char ch) {
        ws();
        if (get() != ch) throw std::runtime_error("JSON 分隔符不匹配");
    }

    bool consumeCommaOrEnd(char endCh) {
        char c = peek();
        if (c == endCh) { get(); return true; }
        expect(',');
        return false;
    }

private:
    const std::string& s;
    size_t pos = 0;
};

} // namespace

uint32_t InstanceShareCodec::crc32(const uint8_t* data, size_t len) {
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < len; ++i) {
        crc ^= data[i];
        for (int k = 0; k < 8; ++k) crc = (crc >> 1) ^ (0xEDB88320u & (0u - (crc & 1u)));
    }
    return crc ^ 0xFFFFFFFFu;
}

std::string InstanceShareCodec::encode(const InstanceShareData& data) {
    std::vector<ShareModEntry> sorted = data.mods;
    std::sort(sorted.begin(), sorted.end(), [](const ShareModEntry& a, const ShareModEntry& b) {
        if (a.file != b.file) return a.file < b.file;
        return a.name < b.name;
    });
    const int ram = std::max(512, std::min(32768, data.ramMb));

    std::string js = "{\"jvmArgs\":\"" + jsonEscape(data.jvmArgs) + "\"";
    js += ",\"loader\":\"" + jsonEscape(data.loader) + "\"";
    js += ",\"loaderVersion\":\"" + jsonEscape(data.loaderVersion) + "\"";
    js += ",\"mc\":\"" + jsonEscape(data.mcVersion) + "\"";
    js += ",\"mods\":[";
    for (size_t i = 0; i < sorted.size(); ++i) {
        if (i) js += ",";
        js += "{\"f\":\"" + jsonEscape(sorted[i].file) + "\",\"n\":\"" + jsonEscape(sorted[i].name)
            + "\",\"v\":\"" + jsonEscape(sorted[i].version) + "\"}";
    }
    js += "],\"name\":\"" + jsonEscape(data.name) + "\"";
    js += ",\"ramMb\":" + std::to_string(ram);
    js += ",\"touch\":\"" + jsonEscape(data.touch) + "\"";
    js += ",\"v\":1}";

    std::vector<uint8_t> full(js.begin(), js.end());
    const uint32_t crc = crc32(full.data(), full.size());
    full.push_back(static_cast<uint8_t>((crc >> 24) & 0xFF));
    full.push_back(static_cast<uint8_t>((crc >> 16) & 0xFF));
    full.push_back(static_cast<uint8_t>((crc >> 8) & 0xFF));
    full.push_back(static_cast<uint8_t>(crc & 0xFF));

    const std::string b32 = encodeBase32(full);
    std::string grouped = kPrefix;
    for (size_t i = 0; i < b32.size(); i += 4) {
        if (i) grouped += '-';
        grouped += b32.substr(i, std::min<size_t>(4, b32.size() - i));
    }
    return grouped;
}

InstanceShareData InstanceShareCodec::decode(const std::string& code) {
    std::string clean;
    std::string t = code;
    size_t a = t.find_first_not_of(" \t\r\n");
    size_t b = t.find_last_not_of(" \t\r\n");
    if (a != std::string::npos) t = t.substr(a, b - a + 1);
    std::transform(t.begin(), t.end(), t.begin(), [](unsigned char c) { return static_cast<char>(std::toupper(c)); });
    if (t.rfind(kPrefix, 0) == 0) t = t.substr(std::string(kPrefix).size());
    for (char c : t) if (c != '-' && !std::isspace(static_cast<unsigned char>(c))) clean += c;
    if (clean.size() < 8 || clean.size() > 8192) throw std::runtime_error("分享码长度不合法");

    const std::vector<uint8_t> bytes = decodeBase32(clean);
    if (bytes.size() <= 4) throw std::runtime_error("分享码内容不完整");
    const size_t payloadLen = bytes.size() - 4;
    const uint32_t expected = (static_cast<uint32_t>(bytes[payloadLen]) << 24)
        | (static_cast<uint32_t>(bytes[payloadLen + 1]) << 16)
        | (static_cast<uint32_t>(bytes[payloadLen + 2]) << 8)
        | static_cast<uint32_t>(bytes[payloadLen + 3]);
    if (crc32(bytes.data(), payloadLen) != expected) {
        throw std::runtime_error("分享码校验和不匹配，可能复制不完整或已损坏");
    }
    const std::string js(bytes.begin(), bytes.begin() + static_cast<std::ptrdiff_t>(payloadLen));
    JsonCursor cur(js);
    cur.expect('{');
    InstanceShareData out;
    out.ramMb = 3072;
    int version = 0;

    auto parseMod = [&]() {
        cur.expect('{');
        ShareModEntry m;
        if (cur.peek() != '}') {
            while (true) {
                const std::string k = cur.str();
                cur.expect(':');
                const std::string v = cur.str();
                if (k == "f") m.file = v;
                else if (k == "n") m.name = v;
                else if (k == "v") m.version = v;
                if (cur.consumeCommaOrEnd('}')) break;
            }
        } else cur.expect('}');
        return m;
    };

    if (cur.peek() != '}') {
        while (true) {
            const std::string key = cur.str();
            cur.expect(':');
            if (key == "mods") {
                cur.expect('[');
                if (cur.peek() != ']') {
                    while (true) {
                        out.mods.push_back(parseMod());
                        if (cur.consumeCommaOrEnd(']')) break;
                    }
                } else cur.expect(']');
            } else if (key == "ramMb") {
                out.ramMb = static_cast<int>(cur.number());
            } else if (key == "v") {
                version = static_cast<int>(cur.number());
            } else {
                const std::string val = cur.str();
                if (key == "name") out.name = val;
                else if (key == "mc") out.mcVersion = val;
                else if (key == "loader") out.loader = val;
                else if (key == "loaderVersion") out.loaderVersion = val;
                else if (key == "jvmArgs") out.jvmArgs = val;
                else if (key == "touch") out.touch = val;
            }
            if (cur.consumeCommaOrEnd('}')) break;
        }
    } else cur.expect('}');

    if (version != 1) throw std::runtime_error("不支持的分享码版本");
    if (out.mcVersion.empty()) throw std::runtime_error("分享码缺少游戏版本");
    if (out.name.empty()) out.name = "导入的实例";
    if (out.loader.empty()) out.loader = "vanilla";
    out.ramMb = std::max(512, std::min(32768, out.ramMb));
    return out;
}

} // namespace itsl3
