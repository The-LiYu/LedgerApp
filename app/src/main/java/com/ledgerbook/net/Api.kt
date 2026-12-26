package com.ledgerbook.net

import com.ledgerbook.model.Tx
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * 自建服务器的 REST 客户端（协议见 server/app/main.py）。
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
        val response = JSONObject(Http.call(client, request))
        check(!tx.refunded || response.has("refunded")) { "服务端不支持退款标记，请先升级服务端" }
        check(!tx.budgetExcluded || response.has("budget_excluded")) { "服务端不支持排除预算，请先升级服务端" }
        return response.toTx()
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

    /**
     * 云端整份设置（分类 / 月预算）；null 表示服务端还没存过。
     * 老版本服务器没有这个接口，会抛 ApiException(404)，调用方据此提示「服务器要更新」。
     */
    fun getSettings(): JSONObject? {
        val (code, body) = Http.codeAndBody(client, get("/settings"))
        if (code == 404) throw ApiException(404, "服务器没有设置同步接口")
        if (code !in 200..299) throw ApiException(code, "读取设置失败：HTTP $code")
        return parseSettingsEnvelope(body)
    }

    /** 上传整份设置；返回服务端最终那份（服务端更新时回传它自己的，交给调用方覆盖本地）。 */
    fun putSettings(settings: JSONObject): JSONObject? {
        val payload = JSONObject().apply {
            put("settings", settings.toString())
            put("updated_at", settings.optLong("updated_at", 0L))
        }.toString()
        val request = Request.Builder()
            .url("$root/settings")
            .header("Authorization", "Bearer $token")
            .put(Http.jsonBody(payload))
            .build()
        val (code, body) = Http.codeAndBody(client, request)
        if (code == 404) throw ApiException(404, "服务器没有设置同步接口")
        if (code !in 200..299) throw ApiException(code, "保存设置失败：HTTP $code")
        return parseSettingsEnvelope(body)
    }

    /**
     * 解析 /settings 的信封 {"settings": "<json 字符串>", "updated_at": N}。
     *
     * 服务端没存过设置时返回 {"settings": null}，JSON null 在 Android 的 org.json 里是
     * JSONObject.NULL，optString 会把它转成字符串 "null"，再丢进 JSONObject() 就会抛
     * 「Value null of type org.json.JSONObject$1 cannot be converted to JSONObject」。
     * 所以这里按原始类型判断，不走 optString。
     */
    private fun parseSettingsEnvelope(body: String): JSONObject? {
        val envelope = try {
            JSONObject(body)
        } catch (e: Exception) {
            throw ApiException(-1, "服务器返回的不是合法 JSON")
        }
        val raw = envelope.opt("settings")
        val text: String? = when (raw) {
            null -> null
            is JSONObject -> return raw
            is String -> raw
            else -> null // JSONObject.NULL：服务端还没存过设置
        }
        if (text.isNullOrBlank()) return null
        return try {
            JSONObject(text)
        } catch (e: Exception) {
            throw ApiException(-1, "云端设置不是合法 JSON")
        }
    }
}