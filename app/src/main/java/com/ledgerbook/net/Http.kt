package com.ledgerbook.net

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** 服务端返回非 2xx 时抛出，带上状态码方便区分 401/404。 */
class ApiException(val code: Int, message: String) : Exception(message)

/**
 * 公共 HTTP 层：OkHttp + 超时 + 可选的「跳过证书校验」。
 *
 * 这里不用 HttpURLConnection：Android 自带的实现只允许
 * OPTIONS/GET/HEAD/POST/PUT/DELETE/TRACE/PATCH，WebDAV 的 MKCOL 会被它直接拒掉
 * （"Expected one of [...] but was MKCOL"）。OkHttp 允许任意方法。
 *
 * 全是阻塞调用（execute），必须在 IO 线程执行。
 */
internal object Http {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    private fun builder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)

    private val normal: OkHttpClient by lazy { builder().build() }

    /** 用户显式打开「允许自签名证书」时才用：跳过证书链与域名校验。 */
    private val lax: OkHttpClient by lazy {
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        builder()
            .sslSocketFactory(ctx.socketFactory as SSLSocketFactory, tm)
            .hostnameVerifier { _, _ -> true }
            .build()
    }

    fun client(insecure: Boolean): OkHttpClient = if (insecure) lax else normal

    fun jsonBody(text: String): RequestBody = text.toRequestBody(JSON)

    /** 执行请求并返回响应体；非 2xx 抛 ApiException（带状态码和一小段响应体）。 */
    fun call(client: OkHttpClient, request: Request): String =
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw ApiException(resp.code, "HTTP ${resp.code}: ${body.take(120)}")
            body
        }

    /** 只看状态码（MKCOL 这类不需要响应体的请求）。 */
    fun status(client: OkHttpClient, request: Request): Int =
        client.newCall(request).execute().use { it.code }

    /** 状态码 + 响应体，4xx/5xx 也正常返回，交给调用方自己判。 */
    fun codeAndBody(client: OkHttpClient, request: Request): Pair<Int, String> =
        client.newCall(request).execute().use { resp -> resp.code to (resp.body?.string().orEmpty()) }
}