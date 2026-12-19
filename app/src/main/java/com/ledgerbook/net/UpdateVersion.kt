package com.ledgerbook.net

/** 版本号只比较数字段，"v2.4.0" 与 "2.4.0" 等价；预发布后缀忽略。 */
fun versionParts(version: String): List<Int> =
    version.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

fun isNewerVersion(remote: String, current: String): Boolean {
    val r = versionParts(remote)
    val c = versionParts(current)
    for (i in 0 until maxOf(r.size, c.size)) {
        val rv = r.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (rv != cv) return rv > cv
    }
    return false
}
