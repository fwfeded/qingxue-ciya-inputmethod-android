//! 本地附件测试服务接入；凭据只从临时私有测试文件读取。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

class AttachmentFixture {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val privateData = JSONObject(File(context.getExternalFilesDir(null), "transfer-fixture.json").readText())
    private val http = OkHttpClient()
    lateinit var endpoint: TransferEndpoint
    lateinit var paired: JSONObject
    val token get() = paired.getString("token")
    val device get() = paired.getString("device")
    fun request(op: String, bytes: ByteArray, id: String? = null): ByteArray {
        val req = Request.Builder().url("http://10.0.2.2:8880/api/$op").header("Host", "127.0.0.1:8880")
            .header("Authorization", "Bearer ${privateData.getString("admin")}").apply { if (id != null) header("X-Transfer-Id", id) }
            .post(bytes.toRequestBody()).build()
        return http.newCall(req).execute().use { check(it.isSuccessful) { "附件测试服务失败 ${it.code}" }; it.body!!.bytes() }
    }
    fun admin(op: String, data: JSONObject = JSONObject()) = JSONObject(request(op, data.toString().toByteArray()).toString(Charsets.UTF_8))
    fun client() = TransferNetwork(endpoint.origin, endpoint.pin)
    fun files(): org.json.JSONArray {
        val all = admin("file-list").getJSONArray("files")
        return org.json.JSONArray((0 until all.length()).map { all.getJSONObject(it) }.filter { it.optString("device") == device })
    }
    fun start() {
        admin("pause", JSONObject().put("paused", false))
        val devices = admin("status").getJSONArray("devices")
        for (i in 0 until devices.length()) admin("revoke", JSONObject().put("id", devices.getJSONObject(i).getString("id")))
        val link = admin("invite").getJSONArray("links").getString(0); endpoint = TransferEndpoint.parse(link)
        client().use { client ->
            val pending = client.call("pair", JSONObject().put("invite", endpoint.invite).put("name", "附件测试手机"))
            val req = JSONObject().put("id", pending.getString("id")); admin("approve", req)
            paired = client.call("confirm", req, pending.getString("secret"))
        }
        TransferStore.pair(context, endpoint, paired)
    }
    fun end() { runCatching { admin("revoke", JSONObject().put("id", device)) }; TransferStore.forget(context) }
    fun meta(name: String, bytes: ByteArray, mime: String = "application/octet-stream") = JSONObject().put("name", name).put("size", bytes.size)
        .put("sha256", sha(bytes)).put("mime", mime).put("device", device)
    fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
