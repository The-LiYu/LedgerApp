package com.ledgerbook.net

import com.ledgerbook.data.SyncConfig
import com.ledgerbook.data.SyncMode
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** No text, transaction, category selection, or custom category names enter this API. */
internal object AiCatalog {
    private val examples = setOf(
        "烘焙课", "水彩课", "编程课", "网课", "教材", "题库",
        "自习室", "轮渡", "轻轨", "城际列车", "充电桩", "骑行卡",
        "演唱会", "话剧", "密室逃脱", "游乐园", "滑雪", "桌游",
        "寿司", "拉面", "披萨", "汉堡", "果汁", "甜品",
        "鲜花", "洗衣液", "背包", "耳机", "家政", "保洁",
        "换锁", "房屋维修"
    )
    private val labels = setOf("餐饮", "交通", "购物", "居住", "娱乐", "学习", "其他")
    private val client by lazy {
        Http.client(false).newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun canUse(config: SyncConfig): Boolean {
        if (config.mode != SyncMode.REST || config.insecure || !config.configured()) return false
        val url = config.restBase.trim().toHttpUrlOrNull() ?: return false
        return url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
            url.query == null && url.fragment == null
    }

    internal fun request(config: SyncConfig): Request {
        require(canUse(config))
        val root = config.restBase.trim().trimEnd('/')
        return Request.Builder()
            .url("$root/ai/categories")
            .header("Authorization", "Bearer ${config.restToken.trim()}")
            .post(Http.jsonBody("""{"catalog":"v1","confirmed":true}"""))
            .build()
    }

    internal fun decode(text: String): Map<String, String> {
        val obj = JSONObject(text)
        require(obj.length() == examples.size)
        return examples.associateWith { example ->
            val label = obj.get(example)
            require(label is String && label in labels)
            label
        }
    }

    fun load(config: SyncConfig): Map<String, String> =
        client.newCall(request(config)).execute().use { response ->
            if (response.code != 200) throw ApiException(response.code, "AI unavailable")
            val source = checkNotNull(response.body).source()
            require(!source.request(4097))
            decode(source.readUtf8())
        }
}
