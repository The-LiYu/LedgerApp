package com.ledgerbook.net

import com.ledgerbook.model.Tx
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection

/**
 * 内置/自建服务器的 REST 客户端（协议见 server/app/main.py）。
 * 只用 HttpURLConnection + org.json，不额外引依赖；全是阻塞调用，必须在 IO 线程执行。
 */
class RestApi(
    private val base: String,
    private val token: String,
    private val insecure: Boolean = false
) {
    private val root = base.trim().trimEnd('/')

    private fun open(path: String, method: String): HttpURLConnection {
        val conn = Http.open(root + path, method, insecure)
        conn.setRequestProperty("Authorization", "Bearer $token")
        return conn
    }

    /** 健康检查，用于判断「服务器在不在」。 */
    fun health(): Boolean = try {
        val conn = open("/health", "GET")
        val ok = conn.responseCode == 200
        conn.disconnect()
        ok
    } catch (e: Exception) {
        false
    }

    /** 增量拉取：只拿 updated_at > since 的行（含墓碑）。 */
    fun pullSince(since: Long): List<Tx> {
        val conn = open("/sync?since=$since", "GET")
        val text = try {
            Http.text(conn)
        } finally {
            conn.disconnect()
        }
        val arr = JSONArray(text)
        val out = ArrayList<Tx>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).toTx())
        return out
    }

    /** 上送一笔（按 uuid 幂等 upsert）。返回服务端最终版本。 */
    fun push(tx: Tx): Tx {
        val conn = open("/tx", "POST")
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.outputStream.use { it.write(tx.toJson().toString().toByteArray(Charsets.UTF_8)) }
        val text = try {
            Http.text(conn)
        } finally {
            conn.disconnect()
        }
        return JSONObject(text).toTx()
    }

    /** 软删除。服务端说 404（本来就没有这条）时视作已同步。 */
    fun delete(uuid: String): Tx? {
        val conn = open("/tx/$uuid", "DELETE")
        return try {
            JSONObject(Http.text(conn)).toTx()
        } catch (e: ApiException) {
            if (e.code == 404) null else throw e
        } finally {
            conn.disconnect()
        }
    }
}
