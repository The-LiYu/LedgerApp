package com.ledgerbook.net

import com.ledgerbook.model.Tx
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内置/自建服务器的 REST 客户端（协议见 server/app/main.py）。
 * 基于 OkHttp，阻塞调用，必须在 IO 线程执行。
 */
class RestApi(
    private val base: String,
    private val token: String,
    private val insecure: Boolean = false
) {
    private val root = base.trim().trimEnd('/')
    private val client: OkHttpClient = Http.client(insecure)

    private fun get(path: String): Request = Request.Builder()
        .url(root + path)
        .header("Authorization", "Bearer $token")
        .header("Accept", "application/json")
        .build()

    /** 健康检查，用于判断「服务器在不在」。 */
    fun health(): Boolean = try {
        client.newCall(get("/health")).execute().use { it.isSuccessful }
    } catch (e: Exception) {
        false
    }

    /** 增量拉取：只拿 updated_at > since 的行（含墓碑）。 */
    fun pullSince(since: Long): List<Tx> {
        val text = Http.call(client, get("/sync?since=$since"))
        val arr = JSONArray(text)
        val out = ArrayList<Tx>(arr.length())
        for (i in 0 until arr.length()) out.add(arr.getJSONObject(i).toTx())
        return out
    }

    /** 上送一笔（按 uuid 幂等 upsert）。返回服务端最终版本。 */
    fun push(tx: Tx): Tx {
        val request = Request.Builder()
            .url("$root/tx")
            .header("Authorization", "Bearer $token")
            .post(Http.jsonBody(tx.toJson().toString()))
            .build()
        return JSONObject(Http.call(client, request)).toTx()
    }

    /** 软删除。服务端说 404（本来就没有这条）时视作已同步。 */
    fun delete(uuid: String): Tx? {
        val request = Request.Builder()
            .url("$root/tx/$uuid")
            .header("Authorization", "Bearer $token")
            .delete()
            .build()
        return try {
            JSONObject(Http.call(client, request)).toTx()
        } catch (e: ApiException) {
            if (e.code == 404) null else throw e
        }
    }
}