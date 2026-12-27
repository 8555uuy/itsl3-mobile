package com.itsl3.mobile.core.java

object JavaRuntimeRule {
    /** MC < 1.17 使用 Java 8，1.17 ~ 1.20.4 使用 Java 17，1.20.5+ 使用 Java 21。 */
    fun requiredJavaMajor(mcVersion: String): Int {
        val nums = mcVersion.substringBefore('-').split('.').mapNotNull { it.takeWhile { c -> c.isDigit() }.toIntOrNull() }
        val major = nums.getOrElse(0) { 1 }
        val minor = nums.getOrElse(1) { 0 }
        val patch = nums.getOrElse(2) { 0 }
        if (major < 1) return 8
        if (major > 1) return 21
        return when {
            minor < 17 -> 8
            minor < 20 || (minor == 20 && patch <= 4) -> 17
            else -> 21
        }
    }

    fun supportedJavaMajors(): List<Int> = listOf(8, 17, 21)
}
