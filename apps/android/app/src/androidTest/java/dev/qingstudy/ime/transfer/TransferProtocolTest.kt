//! 实际 HTTPS 服务回归：证书绑定、双端确认、收发、暂停、撤销和跨进程文件状态。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class TransferProtocolTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixture by lazy { JSONObject(File(context.getExternalFilesDir(null), "transfer-fixture.json").readText()) }
    private val origin get() = fixture.getString("origin")
    private fun admin(op: String, data: JSONObject = JSONObject()): JSONObject {
        val request = Request.Builder().url("http://10.0.2.2:8880/api/$op").header("Host", "127.0.0.1:8880")
            .header("Authorization", "Bearer ${fixture.getString("admin")}").post(data.toString().toRequestBody()).build()
        return OkHttpClient().newCall(request).execute().use { check(it.isSuccessful); JSONObject(it.body!!.string()) }
    }
    @Test fun rejectsBadAddressesAndCertificate() {
        for (link in listOf("http://192.168.1.1/", "https://example.com/", "https://8.8.8.8/", "https://10.0.2.2/path"))
            assertTrue(runCatching { TransferEndpoint.parse(link) }.isFailure)
        TransferNetwork(origin, "0".repeat(64)).use { client -> assertTrue(runCatching { client.call("poll") }.isFailure) }
    }
    @Test fun actualEncryptedPairingTransferPauseAndRevoke() {
        val link = admin("invite").getJSONArray("links").getString(0)
        val endpoint = TransferEndpoint.parse(link)
        TransferNetwork(endpoint.origin, endpoint.pin).use { client ->
            val pending = client.call("pair", JSONObject().put("invite", endpoint.invite).put("name", "protocol-test"))
            val request = JSONObject().put("id", pending.getString("id"))
            val secret = pending.getString("secret")
            assertEquals("waiting", client.call("confirm", request, secret).getString("status"))
            assertTrue(runCatching { client.call("poll", token = secret) }.isFailure)
            admin("approve", request)
            val paired = client.call("confirm", request, secret)
            val token = paired.getString("token")
            val payload = JSONObject().put("id", java.util.UUID.randomUUID().toString()).put("text", "你好😀\nEnglish")
            admin("send", payload); admin("send", payload)
            val messages = client.call("poll", token = token).getJSONArray("messages")
            assertEquals(1, messages.length()); assertEquals(payload.getString("text"), messages.getJSONObject(0).getString("text"))
            client.call("send", payload, token)
            assertTrue(admin("status").getJSONArray("received").toString().contains("你好"))
            client.call("pause", JSONObject().put("paused", true), token)
            assertTrue(runCatching { client.call("send", payload, token) }.isFailure)
            client.call("pause", JSONObject().put("paused", false), token)
            client.call("revoke", token = token)
            assertTrue(runCatching { client.call("poll", token = token) }.isFailure)
        }
    }
}
