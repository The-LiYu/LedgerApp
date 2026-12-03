package com.ledgerbook.net

import android.net.Uri
import android.util.Base64
import com.ledgerbook.model.Tx
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/**
 * WebDAV 客户端：把整库账目当成「一个 JSON 快照文件」存取。
 *
 * WebDAV 没有「按 updated_at 增量拉取」这种接口，逐笔存文件又要 PROPFIND + 一堆请求，
 * 所以这里用单文件快照：拉下来 → 按 uuid/updated_at 合并进本地 → 把合并后的整库 PUT 回去。
 * 账目量级（几千笔、几百 KB）下这比逐笔文件简单也更稳，任何标准 WebDAV 都能用。
 *
 * 协议层只用 GET / PUT / MKCOL + Basic 认证，坚果云、Nextcloud、Alist、群晖都能对上。
 */
class WebDavClient(
    url: String,
    private val user: String,
    private val pass: String,
    dir: String,
    file: String,
    private val insecure: Boolean
) {
    private val root: String = if (url.endsWith("/")) url else "$url/"
    private val dirSegments: List<String> = dir.trim().trim('/').split('/').filter { it.isNotBlank() }
    private val fileName: String = file.trim().ifEmpty { DEFAULT_FILE }

    private fun authHeader(): String =
        "Basic " + Base64.encodeToString("$user:$pass".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    private fun open(target: String, method: String, readTimeout: Int = Http.READ_TIMEOUT): HttpURLConnection {
        val conn = Http.open(target, method, insecure, readTimeout = readTimeout)
        conn.setRequestProperty("Authorization", authHeader())
        return conn
    }

    private fun dirUrl(): String = root + dirSegments.joinToString("") { Uri.encode(it) + "/" }

    private fun fileUrl(): String = dirUrl() + Uri.encode(fileName)

    /** 逐层建目录；已存在（405）不算错。 */
    private fun ensureDir() {
        var acc = root
        for (segment in dirSegments) {
            acc += Uri.encode(segment) + "/"
            val conn = open(acc, "MKCOL")
            val code = try {
                conn.responseCode
            } finally {
                conn.disconnect()
            }
            when {
                code in 200..299 || code == 405 -> Unit // 201 新建 / 405 本来就有
                code == 401 || code == 403 -> throw ApiException(code, "账号或密码不正确")
                code == 409 -> throw ApiException(code, "上一级目录不存在，请先在 WebDAV 里建好")
                code in 300..399 -> throw ApiException(code, "地址被重定向（$code），请改成跳转后的地址")
                else -> throw ApiException(code, "建目录失败：HTTP $code")
            }
        }
    }

    /** 拉取云端快照；文件不存在（404）当作空。 */
    fun download(): List<Tx> {
        ensureDir()
        val conn = open(fileUrl(), "GET")
        val code = conn.responseCode
        if (code == 404) {
            conn.disconnect()
            return emptyList()
        }
        if (code == 401 || code == 403) {
            conn.disconnect()
            throw ApiException(code, "WebDAV 账号或密码不正确")
        }
        val text = try {
            Http.text(conn)
        } finally {
            conn.disconnect()
        }
        return parse(text)
    }

    /** 把整库（含墓碑）覆盖写成云端快照。 */
    fun upload(rows: List<Tx>) {
        ensureDir()
        val payload = JSONObject().apply {
            put("app", "ledgerbook")
            put("version", 2)
            put("saved_at", System.currentTimeMillis())
            put("txs", JSONArray().apply { rows.forEach { put(it.toJson()) } })
        }.toString()
        val conn = open(fileUrl(), "PUT", readTimeout = 30000)
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val code = try {
            conn.responseCode
        } finally {
            conn.disconnect()
        }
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
        val conn = open(fileUrl(), "GET")
        val code = try {
            conn.responseCode
        } finally {
            conn.disconnect()
        }
        return when (code) {
            200 -> "连接成功，云端已有 $fileName"
            404 -> "连接成功，云端还没有账本文件"
            401, 403 -> throw ApiException(code, "账号或密码不正确")
            else -> throw ApiException(code, "HTTP $code")
        }
    }

    private fun parse(text: String): List<Tx> {
        val body = text.trim()
        if (body.isEmpty()) return emptyList()
        val arr: JSONArray = try {
            if (body.startsWith("[")) {
                JSONArray(body)
            } else {
                JSONObject(body).optJSONArray("txs") ?: JSONArray()
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(-1, "云端文件不是记账本数据（可能是个网页或别的文件）")
        }
        val out = ArrayList<Tx>(arr.length())
        for (i in 0 until arr.length()) {
            val tx = arr.optJSONObject(i)?.toTx() ?: continue
            if (tx.uuid.isNotEmpty()) out.add(tx)
        }
        return out
    }

    companion object {
        const val DEFAULT_FILE = "ledger.json"
    }
}
