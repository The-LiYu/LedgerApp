package com.ledgerbook.net

import android.net.Uri
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * WebDAV 客户端：整库（账目 + 设置）存成**一个** JSON 快照文件。
 *
 * 文件结构（顶层按用途分键，互不干扰）：
 * {
 *   "app": "ledgerbook", "version": 3, "saved_at": 1764...,
 *   "txs": [ ...账目，含墓碑... ],
 *   "settings": { ...分类自定义/排序/隐藏 + 月预算... }
 * }
 * 所以 WebDAV 只要填一个文件名（默认 ledger.json），不会再额外产生 settings.json。
 *
 * 协议层只用 GET / PUT / MKCOL + Basic 认证（走 OkHttp，因为 Android 自带的
 * HttpURLConnection 不允许 MKCOL 这类自定义方法）。
 */
class WebDavClient(
    url: String,
    private val user: String,
    private val pass: String,
    dir: String,
    file: String,
    insecure: Boolean
) {
    private val root: String = if (url.endsWith("/")) url else "$url/"
    private val dirSegments: List<String> = dir.trim().trim('/').split('/').filter { it.isNotBlank() }
    private val fileName: String = file.trim().ifEmpty { DEFAULT_FILE }
    private val client: OkHttpClient = Http.client(insecure)
    private val auth: String = Credentials.basic(user, pass, Charsets.UTF_8)

    private fun req(target: String): Request.Builder =
        Request.Builder().url(target).header("Authorization", auth)

    private fun dirUrl(): String = root + dirSegments.joinToString("") { Uri.encode(it) + "/" }

    private fun fileUrl(name: String = fileName): String = dirUrl() + Uri.encode(name)

    /** 逐层建目录；已存在（405）不算错。 */
    private fun ensureDir() {
        var acc = root
        for (segment in dirSegments) {
            acc += Uri.encode(segment) + "/"
            val code = Http.status(client, req(acc).method("MKCOL", null).build())
            when {
                code in 200..299 || code == 405 -> Unit // 201 新建 / 405 本来就有
                code == 401 || code == 403 -> throw ApiException(code, "账号或密码不正确")
                code == 409 -> throw ApiException(code, "上一级目录不存在，请先在 WebDAV 里建好")
                code in 300..399 -> throw ApiException(code, "地址被重定向（$code），请改成跳转后的地址")
                else -> throw ApiException(code, "建目录失败：HTTP $code")
            }
        }
    }

    /** 拉取云端整份快照；文件不存在（404）返回 null。 */
    fun downloadSnapshot(): JSONObject? {
        ensureDir()
        val (code, body) = Http.codeAndBody(client, req(fileUrl()).get().build())
        when {
            code == 404 -> return null
            code == 401 || code == 403 -> throw ApiException(code, "WebDAV 账号或密码不正确")
            code !in 200..299 -> throw ApiException(code, "读取失败：HTTP $code")
        }
        return parseSnapshot(body)
    }

    /** 整份覆盖写回（账目 + 设置一起写，避免两个文件各写一半）。 */
    fun uploadSnapshot(snapshot: JSONObject) {
        uploadText(fileName, snapshot.toString())
    }

    /** 覆盖写入同目录下的文本文件。 */
    private fun uploadText(name: String, text: String) {
        ensureDir()
        val code = Http.status(client, req(fileUrl(name)).put(Http.jsonBody(text)).build())
        when {
            code in 200..299 -> Unit
            code == 401 || code == 403 -> throw ApiException(code, "WebDAV 账号或密码不正确")
            code == 507 -> throw ApiException(code, "云端空间不足")
            else -> throw ApiException(code, "上传失败：HTTP $code")
        }
    }

    /** 测试连接：能建目录、能读文件就算通。 */
    fun probe(): String {
        ensureDir()
        val code = Http.status(client, req(fileUrl()).get().build())
        return when (code) {
            200 -> "连接成功，云端已有 $fileName"
            404 -> "连接成功，云端还没有账本文件"
            401, 403 -> throw ApiException(code, "账号或密码不正确")
            else -> throw ApiException(code, "HTTP $code")
        }
    }

    /** 兼容老格式：顶层直接是账目数组的文件也能读。 */
    private fun parseSnapshot(text: String): JSONObject {
        val body = text.trim()
        if (body.isEmpty()) return JSONObject()
        return try {
            if (body.startsWith("[")) {
                JSONObject().put("txs", JSONArray(body))
            } else {
                JSONObject(body)
            }
        } catch (e: Exception) {
            throw ApiException(-1, "云端文件不是记账本数据（可能是个网页或别的文件）")
        }
    }

    companion object {
        const val DEFAULT_FILE = "ledger.json"
    }
}