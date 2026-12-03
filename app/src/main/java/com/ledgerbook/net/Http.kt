package com.ledgerbook.net

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** 服务端返回非 2xx 时抛出，带上状态码方便区分 401/404。 */
class ApiException(val code: Int, message: String) : Exception(message)

/**
 * 极简 HTTP 公共层：HttpURLConnection + 超时 + 可选的「跳过证书校验」。
 * 全部是阻塞调用，必须在 IO 线程执行。
 */
internal object Http {
    const val CONNECT_TIMEOUT = 8000
    const val READ_TIMEOUT = 15000

    fun open(
        url: String,
        method: String,
        insecure: Boolean = false,
        connectTimeout: Int = CONNECT_TIMEOUT,
        readTimeout: Int = READ_TIMEOUT
    ): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = connectTimeout
        conn.readTimeout = readTimeout
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Accept", "application/json, */*")
        if (insecure) trustAll(conn)
        return conn
    }

    /**
     * 只在用户显式打开「允许自签名证书」时调用：这条连接跳过证书链与域名校验。
     * 只影响用户自配置的后端（内置服务器仍走固定证书，见 network_security_config.xml）。
     */
    private fun trustAll(conn: HttpURLConnection) {
        if (conn !is HttpsURLConnection) return
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(tm), SecureRandom())
        conn.sslSocketFactory = ctx.socketFactory
        conn.hostnameVerifier = HostnameVerifier { _, _ -> true }
    }

    /** 读响应体；非 2xx 抛 ApiException（带状态码和一小段响应体）。 */
    fun text(conn: HttpURLConnection): String {
        val code = conn.responseCode
        val stream: InputStream? = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) throw ApiException(code, "HTTP $code: ${body.take(120)}")
        return body
    }
}
