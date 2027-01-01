package com.ledgerbook.net

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.ledgerbook.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest

data class UpdateRelease(
    val tag: String,
    val version: String,
    val notes: String,
    val apkUrls: List<String>,
    val apkName: String
)

/** 更新状态：设置页与首页弹窗共用。 */
object UpdateState {
    var checking by mutableStateOf(false)
    var downloading by mutableStateOf(false)
    var progress by mutableStateOf(0f)
    var available by mutableStateOf<UpdateRelease?>(null)
    var apk by mutableStateOf<File?>(null)
    var error by mutableStateOf<String?>(null)
    var upToDate by mutableStateOf(false)
    var promptVisible by mutableStateOf(false)
}

/**
 * 版本检查与更新安装：
 * 通过多个 GitHub 加速源检查最新 Release -> 与当前 versionName 比较 -> 自动下载 APK ->
 * 弹窗引导安装（Android 8+ 需先授予「安装未知应用」权限）。
 */
object UpdateManager {
    private data class UpdateSource(val api: String, val accept: String? = null)

    private val SOURCES = UpdateSources.latestReleaseApiUrls().map {
        UpdateSource(it, "application/vnd.github+json")
    }
    private const val UPDATES_DIR = "updates"
    private const val PREFS = "ledger_update"
    private const val KEY_AUTO_CHECK = "auto_check"
    // 固定 release signing certificate 的 SHA-256，镜像只负责传输。
    private const val RELEASE_CERT_SHA256 =
        "0971a35039f440c0c86254081bbb73b8f5a362463e95e968a59795b57f05db1c"
    private val SAFE_NAME = Regex("""[A-Za-z0-9][A-Za-z0-9._-]*""")

    /** 默认开启：启动 App 时自动检查并下载新版本。 */
    fun autoCheckEnabled(context: Context): Boolean = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getBoolean(KEY_AUTO_CHECK, true)

    fun setAutoCheck(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_CHECK, enabled)
            .apply()
    }

    suspend fun checkAndDownload(context: Context) {
        if (UpdateState.checking || UpdateState.downloading) return
        val app = context.applicationContext
        UpdateState.checking = true
        UpdateState.error = null
        UpdateState.upToDate = false
        try {
            var lastError: Exception? = null
            val releases = mutableListOf<UpdateRelease>()
            for (source in SOURCES) {
                try {
                    val release = withContext(Dispatchers.IO) { fetchLatest(source) }
                    if (release == null) {
                        if (lastError == null) lastError = IOException("最新版本没有找到 APK 文件")
                        continue
                    }
                    releases += release
                } catch (e: Exception) {
                    lastError = e
                }
            }
            // 不信任任一镜像的「已是最新」，查询全部源后选最高版本，并按版本从高到低逐个校验。
            val candidates = releases
                .filter { isNewerVersion(it.version, BuildConfig.VERSION_NAME) }
                .distinctBy { Triple(it.version, it.tag, it.apkUrls) }
                .sortedWith { a, b -> compareVersions(b.version, a.version) }
            if (candidates.isEmpty()) {
                UpdateState.available = null
                UpdateState.apk = null
                if (releases.isNotEmpty()) {
                    UpdateState.upToDate = true
                } else {
                    UpdateState.error = lastError?.message ?: lastError?.javaClass?.simpleName
                }
                return
            }
            for (release in candidates) {
                try {
                    val cached = withContext(Dispatchers.IO) { cachedApk(app, release) }
                    if (cached != null) {
                        UpdateState.available = release
                        UpdateState.apk = cached
                        UpdateState.upToDate = false
                        UpdateState.promptVisible = true
                        return
                    }

                    UpdateState.downloading = true
                    UpdateState.progress = 0f
                    val handler = Handler(Looper.getMainLooper())
                    try {
                        val file = withContext(Dispatchers.IO) {
                            download(app, release) { percent ->
                                handler.post { UpdateState.progress = percent }
                            }
                        }
                        UpdateState.available = release
                        UpdateState.apk = file
                        UpdateState.upToDate = false
                        UpdateState.promptVisible = true
                        return
                    } finally {
                        UpdateState.downloading = false
                    }
                } catch (e: Exception) {
                    lastError = e
                    UpdateState.available = null
                    UpdateState.apk = null
                }
            }
            UpdateState.available = null
            UpdateState.apk = null
            UpdateState.error = lastError?.message ?: lastError?.javaClass?.simpleName
        } catch (e: Exception) {
            UpdateState.error = e.message ?: e.javaClass.simpleName
        } finally {
            UpdateState.checking = false
        }
    }

    fun dismissPrompt() {
        UpdateState.promptVisible = false
    }

    fun install(context: Context, file: File) {
        val app = context.applicationContext
        val release = UpdateState.available
        if (release == null || !file.exists() || !verifyApk(app, file, release)) {
            UpdateState.promptVisible = false
            Toast.makeText(app, "更新包校验失败，已取消安装", Toast.LENGTH_LONG).show()
            return
        }
        if (!app.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(app, "请允许「记账本」安装未知应用后返回重试", Toast.LENGTH_LONG).show()
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${app.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(settings) }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            UpdateState.promptVisible = false
            app.startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(app, "打开安装器失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun fetchLatest(source: UpdateSource): UpdateRelease? {
        val builder = Request.Builder()
            .url(source.api)
            .header("User-Agent", "LedgerApp/${BuildConfig.VERSION_NAME}")
        if (source.accept != null) builder.header("Accept", source.accept)
        val body = Http.call(Http.client(false), builder.build())
        val json = JSONObject(body)
        val tag = json.optString("tag_name", "").trim()
        if (tag.isEmpty() || tag.length > 64 || tag.contains("..") || !SAFE_NAME.matches(tag)) return null
        val version = tag.removePrefix("v")
        if (version.isEmpty() || version.length > 32 || !SAFE_NAME.matches(version)) return null
        val assets = json.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (!name.endsWith(".apk", ignoreCase = true) || name.contains('/') ||
                name.contains('\\') || name.contains("..")) continue
            val url = asset.optString("browser_download_url", "")
            if (url.startsWith("https://github.com/")) {
                return UpdateRelease(
                    tag = tag,
                    version = version,
                    notes = json.optString("body", "").trim(),
                    apkUrls = UpdateSources.releaseAssetUrls(url),
                    apkName = name
                )
            }
        }
        return null
    }

    private fun updatesDir(context: Context): File =
        File(context.filesDir, UPDATES_DIR).apply { mkdirs() }

    private fun targetFile(context: Context, release: UpdateRelease): File =
        File(updatesDir(context), "LedgerApp-${release.tag}.apk")

    private fun cachedApk(context: Context, release: UpdateRelease): File? {
        val file = targetFile(context, release)
        if (file.exists() && file.length() > 0L) {
            if (verifyApk(context, file, release)) return file
            file.delete()
        }
        return null
    }

    private fun download(
        context: Context,
        release: UpdateRelease,
        onProgress: (Float) -> Unit
    ): File {
        val target = targetFile(context, release)
        val part = File(target.parentFile, "${target.name}.part")
        var lastError: Exception? = null
        var downloaded = false
        for (url in release.apkUrls) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "LedgerApp/${BuildConfig.VERSION_NAME}")
                    .build()
                Http.client(false).newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) throw ApiException(resp.code, "下载失败：HTTP ${resp.code}")
                    val body = resp.body ?: throw IOException("下载响应为空")
                    val total = body.contentLength()
                    var done = 0L
                    var lastPercent = -1
                    body.byteStream().use { input ->
                        part.outputStream().use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0L) {
                                    val percent = ((done * 100) / total).toInt()
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        onProgress(percent / 100f)
                                    }
                                }
                            }
                        }
                    }
                }
                if (part.length() <= 0L) throw IOException("下载的 APK 为空")
                downloaded = true
                break
            } catch (e: Exception) {
                part.delete()
                onProgress(0f)
                lastError = e
            }
        }
        if (!downloaded) throw lastError ?: IOException("没有可用的下载地址")
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        if (!verifyApk(context, target, release)) {
            target.delete()
            throw IOException("更新包签名或版本校验失败")
        }
        updatesDir(context).listFiles()
            ?.filter { it.name != target.name && it.name.endsWith(".apk") }
            ?.forEach { it.delete() }
        return target
    }

    @Suppress("DEPRECATION")
    private fun archiveInfo(pm: PackageManager, file: File): PackageInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES)
        }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signing = info.signingInfo ?: return emptyList()
            val certs = if (signing.hasMultipleSigners()) {
                signing.apkContentsSigners
            } else {
                signing.signingCertificateHistory
            }
            return certs?.map { sha256Hex(it.toByteArray()) } ?: emptyList()
        }
        val sigs = info.signatures ?: return emptyList()
        return sigs.map { sha256Hex(it.toByteArray()) }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { b ->
            val v = b.toInt() and 0xFF
            if (v < 16) "0" + v.toString(16) else v.toString(16)
        }

    private fun verifyApk(context: Context, file: File, release: UpdateRelease): Boolean {
        val app = context.applicationContext
        val pm = app.packageManager
        val info = archiveInfo(pm, file) ?: return false
        if (info.packageName != app.packageName) return false
        if (info.versionName != release.version) return false
        val current = runCatching {
            PackageInfoCompat.getLongVersionCode(pm.getPackageInfo(app.packageName, 0))
        }.getOrNull() ?: return false
        if (PackageInfoCompat.getLongVersionCode(info) <= current) return false
        return signerDigests(info).any { it == RELEASE_CERT_SHA256 }
    }
}
