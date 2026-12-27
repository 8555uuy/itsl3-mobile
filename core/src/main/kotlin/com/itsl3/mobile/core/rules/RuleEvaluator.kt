package com.itsl3.mobile.core.rules

data class OsRule(
    val action: String = "allow",
    val osName: String? = null,
    val osArch: String? = null,
    val osVersion: String? = null,
    val features: Map<String, Boolean> = emptyMap(),
)

object RuleEvaluator {
    data class Context(
        val osName: String = "linux",
        val arch: String = "arm64",
        val features: Map<String, Boolean> = emptyMap(),
    )

    /**
     * Mojang 规则默认语义；手机端库规则以 linux/arm64 求值（Android 本身是 Linux 内核，使用 Linux Java 库），
     * 同时若规则显式写了 os.name == "android" 也视为匹配，兼容手机端定制 version JSON。
     */
    fun isAllowed(rules: List<OsRule>, ctx: Context = Context()): Boolean {
        if (rules.isEmpty()) return true
        var allowed = false
        for (rule in rules) {
            val matches = matches(rule, ctx)
            if (matches) allowed = rule.action.equals("allow", ignoreCase = true)
        }
        return allowed
    }

    private fun matches(rule: OsRule, ctx: Context): Boolean {
        rule.osName?.let { expected ->
            val normalized = expected.lowercase()
            val matched = normalized == ctx.osName.lowercase() ||
                (normalized == "android" && ctx.osName == "linux")
            if (!matched) return false
        }
        rule.osArch?.let { arch ->
            val ctxArch = when (ctx.arch) {
                "arm64-v8a", "aarch64" -> "arm64"
                else -> ctx.arch
            }
            val normalized = when (arch) {
                "arm64-v8a", "aarch64" -> "arm64"
                "x86_64", "amd64" -> "x86_64"
                else -> arch
            }
            if (ctxArch != normalized) return false
        }
        rule.osVersion?.let { regex ->
            if (!Regex(regex).containsMatchIn("5.10-android")) return false
        }
        for ((k, expected) in rule.features) {
            if (ctx.features[k] != expected) return false
        }
        return true
    }
}
