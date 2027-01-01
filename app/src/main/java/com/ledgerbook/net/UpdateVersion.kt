package com.ledgerbook.net

/** 版本号只比较数字段，"v2.4.0" 与 "2.4.0" 等价；预发布后缀忽略。 */
fun versionParts(version: String): List<Int> =
    version.trim().removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

fun compareVersions(a: String, b: String): Int {
    val av = versionParts(a)
    val bv = versionParts(b)
    for (i in 0 until maxOf(av.size, bv.size)) {
        val x = av.getOrElse(i) { 0 }
        val y = bv.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

fun isNewerVersion(remote: String, current: String): Boolean =
    compareVersions(remote, current) > 0
