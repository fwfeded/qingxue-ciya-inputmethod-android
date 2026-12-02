//! 私有 CA 的单证书绑定客户端：网络只在工作线程调用，不回退明文或系统信任。
package dev.qingstudy.ime

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.JSONObject
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

class TransferNetwork(private val origin: String, pin: String) : AutoCloseable {
    private val trust = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkClientTrusted(chain: Array<X509Certificate>, auth: String) { throw java.security.cert.CertificateException("Client certificate unsupported") }
        override fun checkServerTrusted(chain: Array<X509Certificate>, auth: String) {
            val cert = chain.firstOrNull() ?: throw java.security.cert.CertificateException("Missing certificate")
            cert.checkValidity()
            val actual = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString("") { "%02x".format(it) }
            if (actual != pin) throw java.security.cert.CertificateException("电脑证书已变化，请重新配对")
        }
    }
    private val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
    private val client = OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust)
        // Trust is scoped to the exact out-of-band certificate, not a wildcard/system CA.
        .hostnameVerifier { _, _ -> true }.followRedirects(false).followSslRedirects(false)
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS).build()
    fun call(operation: String, data: JSONObject = JSONObject(), token: String = ""): JSONObject {
        val request = Request.Builder().url("$origin/api/$operation")
            .header("Authorization", "Bearer $token")
            .post(data.toString().toRequestBody("application/json; charset=utf-8".toMediaType())).build()
        client.newCall(request).execute().use { response ->
            val stream = response.body?.byteStream() ?: error("电脑未返回内容")
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (output.size() <= 768 * 1024) {
                val count = stream.read(buffer)
                if (count == -1) break
                output.write(buffer, 0, count)
            }
            val bytes = output.toByteArray()
            check(bytes.size <= 768 * 1024) { "电脑返回内容过大" }
            val result = JSONObject(bytes.toString(Charsets.UTF_8))
            check(response.isSuccessful) { result.optString("error", "连接失败，请检查电脑服务") }
            return result
        }
    }
    fun upload(item: JSONObject, file: java.io.File, token: String, progress: (Long) -> Unit) {
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = file.length()
            override fun writeTo(sink: okio.BufferedSink) {
                file.inputStream().use { source ->
                    val buffer = ByteArray(65536); var sent = 0L
                    while (true) {
                        val count = source.read(buffer); if (count < 0) break
                        sink.write(buffer, 0, count); sent += count; progress(sent)
                    }
                }
            }
        }
        val request = Request.Builder().url("$origin/api/file-upload").header("Authorization", "Bearer $token")
            .header("X-Transfer-Id", item.getString("id")).post(body).build()
        client.newBuilder().callTimeout(5, TimeUnit.MINUTES).readTimeout(20, TimeUnit.SECONDS).build().newCall(request).execute().use {
            check(it.isSuccessful) { "文件未传完或被取消，请重新发送" }
            it.body?.close()
        }
    }
    fun download(item: JSONObject, output: java.io.File, token: String, progress: (Long) -> Unit) {
        val request = Request.Builder().url("$origin/api/file-download").header("Authorization", "Bearer $token")
            .post(JSONObject().put("id", item.getString("id")).toString().toRequestBody("application/json".toMediaType())).build()
        val expected = item.getLong("size")
        check(expected in 0..TransferFiles.LIMIT && output.parentFile!!.usableSpace > expected + 1024 * 1024) { "文件过大或手机存储空间不足" }
        try {
            client.newBuilder().callTimeout(5, TimeUnit.MINUTES).readTimeout(20, TimeUnit.SECONDS).build().newCall(request).execute().use { response ->
                check(response.isSuccessful && response.body?.contentLength() == expected) { "附件尚未准备好或长度不符" }
                val digest = MessageDigest.getInstance("SHA-256"); var total = 0L
                response.body!!.byteStream().use { input -> output.outputStream().use { target ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = input.read(buffer); if (count < 0) break
                        total += count; check(total <= expected) { "文件长度不符" }
                        target.write(buffer, 0, count); digest.update(buffer, 0, count); progress(total)
                    }
                } }
                check(total == expected && digest.digest().joinToString("") { "%02x".format(it) } == item.getString("sha256")) { "文件未传完整或校验失败，请重新接收" }
            }
        } catch (error: Exception) { output.delete(); throw error }
    }
    private fun dispose() { client.dispatcher.cancelAll(); client.connectionPool.evictAll(); client.dispatcher.executorService.shutdown() }
    override fun close() {
        // TLS close_notify can write to the socket; Activity/IME teardown must not do this on main.
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) cleanup.execute { dispose() }
        else dispose()
    }
    companion object {
        private val cleanup = java.util.concurrent.Executors.newSingleThreadExecutor { task -> Thread(task, "transfer-close").apply { isDaemon = true } }
    }
}
