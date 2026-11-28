package com.ledgerbook.net

import com.ledgerbook.BuildConfig
import com.ledgerbook.model.Tx
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** 服务端返回非 2xx 时抛出，带上状态码方便区分 401/404。 */
class ApiException(val code: Int, message: String) : Exception(message)

/**
 * 极简 REST 客户端：只用 HttpURLConnection + org.json，不额外引依赖。
 * 全部是阻塞调用，必须在 IO 线程执行（见 SyncEngine）。
 */
object Api {

    private const val CONNECT_TIMEOUT = 8000
    private const val READ_TIMEOUT = 12000

    private fun open(path: String, method: String): HttpURLConnection {
        val conn = URL(BuildConfig.API_BASE + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = CONNECT_TIMEOUT
        conn.readTimeout = READ_TIMEOUT
        conn.setRequestProperty("Authorization", "Bearer ${BuildConfig.API_TOKEN}")
        conn.setRequestProperty("Accept", "application/json")
        return conn
    }

    private fun body(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream: InputStream = if (code in 200..299) conn.inputStream else conn.errorStream ?: conn.inputStream
        val text = stream.bufferedReader().use { it.readText() }
        if (code !in 200..299) throw ApiException(code, "HTTP $code: ${text.take(120)}")
        return text
    }

    /** 健康检查，无需 token，用于判断「服务器在不在」。 */
    fun health(): Boolean = try {
        val conn = open("/health", "GET")
        // health 不带 token 也能访问，这里多带一个无副作用
        val ok = conn.responseCode == 200
        conn.disconnect()
        ok
    } catch (e: Exception) {
        false
    }

    /** 增量拉取：只拿 updated_at > since 的行（含墓碑）。 */
    fun pullSince(since: Long): List<Tx> {
        val conn = open("/sync?since=$since", "GET")
        val text = body(conn)
        conn.disconnect()
        val arr = JSONArray(text)
        val out = ArrayList<Tx>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).toTx())
        return out
    }

    /** 上送一笔（按 uuid 幂等 upsert）。返回服务端最终版本。 */
    fun push(tx: Tx): Tx {
        val conn = open("/tx", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json")
        val payload = JSONObject().apply {
            put("uuid", tx.uuid)
            put("type", tx.type)
            put("amount", tx.amountCents)
            put("category", tx.category)
            put("note", tx.note)
            put("day", tx.day)
            put("created_at", tx.createdAt)
            put("updated_at", tx.updatedAt)
        }.toString()
        conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
        val text = body(conn)
        conn.disconnect()
        return JSONObject(text).toTx()
    }

    /** 软删除。服务端说 404（本来就没有这条）时视作已同步。 */
    fun delete(uuid: String): Tx? {
        val conn = open("/tx/$uuid", "DELETE")
        return try {
            val text = body(conn)
            JSONObject(text).toTx()
        } catch (e: ApiException) {
            if (e.code == 404) null else throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun JSONObject.toTx(): Tx = Tx(
        uuid = optString("uuid", ""),
        type = optInt("type", 0),
        amountCents = optLong("amount", 0),
        category = optString("category", ""),
        note = optString("note", ""),
        day = optString("day", ""),
        createdAt = optLong("created_at", 0),
        updatedAt = optLong("updated_at", 0),
        deleted = optInt("deleted", 0),
        dirty = 0
    )
}
