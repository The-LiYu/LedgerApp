package com.ledgerbook.data

import android.content.Context
import com.ledgerbook.BuildConfig

/** 同步方式：内置服务器（编译期写死）/ 自建服务器（同协议、地址与 Token 可改）/ WebDAV。 */
enum class SyncMode(val key: String, val label: String) {
    BUILTIN("builtin", "内置服务器"),
    REST("rest", "自建服务器"),
    WEBDAV("webdav", "WebDAV");

    companion object {
        fun of(key: String?): SyncMode = entries.firstOrNull { it.key == key } ?: BUILTIN
    }
}

/** 一份完整的同步配置；内置模式用编译期常量，其余用这里填的值。 */
data class SyncConfig(
    val mode: SyncMode = SyncMode.BUILTIN,
    val restBase: String = BuildConfig.API_BASE,
    val restToken: String = BuildConfig.API_TOKEN,
    val davUrl: String = "",
    val davUser: String = "",
    val davPass: String = "",
    val davDir: String = "LedgerApp",
    val davFile: String = "ledger.json",
    val insecure: Boolean = false
) {
    /** 换了目标（地址/目录/文件/账号）就该把增量水位作废，从头对一遍。 */
    fun signature(): String = listOf(
        mode.key, restBase.trim().trimEnd('/'), restToken.trim(),
        davUrl.trim(), davUser.trim(), davDir.trim(), davFile.trim()
    ).joinToString("|")

    /** 设置页里的一行摘要。 */
    fun summary(): String = when (mode) {
        SyncMode.BUILTIN, SyncMode.REST -> {
            val host = restBase.substringAfter("://").substringBefore("/")
            if (host.isBlank()) "${mode.label} · 还没填地址" else "${mode.label} · $host"
        }
        SyncMode.WEBDAV -> {
            val host = davUrl.substringAfter("://").substringBefore("/")
            if (host.isBlank()) "WebDAV · 还没填地址"
            else "WebDAV · $host/" + davDir.trim().trim('/')
        }
    }

    /** 自配置模式的地址是否填齐（内置模式永远算填齐）。 */
    fun configured(): Boolean = when (mode) {
        SyncMode.BUILTIN -> true
        SyncMode.REST -> restBase.trim().startsWith("http") && restToken.trim().isNotEmpty()
        SyncMode.WEBDAV -> davUrl.trim().startsWith("http") && davUser.trim().isNotEmpty()
    }
}

/** 同步配置存 SharedPreferences（自用单机，密码明文存本机私有目录）。 */
class SyncConfigStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("ledger_sync_config", Context.MODE_PRIVATE)

    fun load(): SyncConfig = SyncConfig(
        mode = SyncMode.of(prefs.getString(KEY_MODE, null)),
        restBase = prefs.getString(KEY_REST_BASE, null) ?: BuildConfig.API_BASE,
        restToken = prefs.getString(KEY_REST_TOKEN, null) ?: BuildConfig.API_TOKEN,
        davUrl = prefs.getString(KEY_DAV_URL, "") ?: "",
        davUser = prefs.getString(KEY_DAV_USER, "") ?: "",
        davPass = prefs.getString(KEY_DAV_PASS, "") ?: "",
        davDir = prefs.getString(KEY_DAV_DIR, null) ?: "LedgerApp",
        davFile = prefs.getString(KEY_DAV_FILE, null) ?: "ledger.json",
        insecure = prefs.getBoolean(KEY_INSECURE, false)
    )

    fun save(cfg: SyncConfig) {
        prefs.edit()
            .putString(KEY_MODE, cfg.mode.key)
            .putString(KEY_REST_BASE, cfg.restBase.trim())
            .putString(KEY_REST_TOKEN, cfg.restToken.trim())
            .putString(KEY_DAV_URL, cfg.davUrl.trim())
            .putString(KEY_DAV_USER, cfg.davUser.trim())
            .putString(KEY_DAV_PASS, cfg.davPass)
            .putString(KEY_DAV_DIR, cfg.davDir.trim())
            .putString(KEY_DAV_FILE, cfg.davFile.trim())
            .putBoolean(KEY_INSECURE, cfg.insecure)
            .apply()
    }

    /** 清空保存的配置，回到内置服务器。 */
    fun reset() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY_MODE = "mode"
        private const val KEY_REST_BASE = "rest_base"
        private const val KEY_REST_TOKEN = "rest_token"
        private const val KEY_DAV_URL = "dav_url"
        private const val KEY_DAV_USER = "dav_user"
        private const val KEY_DAV_PASS = "dav_pass"
        private const val KEY_DAV_DIR = "dav_dir"
        private const val KEY_DAV_FILE = "dav_file"
        private const val KEY_INSECURE = "insecure"
    }
}
