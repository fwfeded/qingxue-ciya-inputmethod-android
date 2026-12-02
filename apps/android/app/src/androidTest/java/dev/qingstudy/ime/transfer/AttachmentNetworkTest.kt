//! 真 TLS 大块传输及错误恢复；不以预置成功响应替代文件校验。
package dev.qingstudy.ime

import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class AttachmentNetworkTest {
    private val fixture = AttachmentFixture()
    private val scratch get() = File(fixture.context.cacheDir, "attachment-network-test.bin")
    @Before fun before() { fixture.start() }
    @After fun after() { scratch.delete(); fixture.end() }
    @Test fun twoMegabytesBothWaysHashProgressAndConsent() {
        val bytes = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }
        fixture.client().use { client ->
            val sent = client.call("file-offer", fixture.meta("同名文件.bin", bytes), fixture.token)
            scratch.writeBytes(bytes)
            assertTrue(runCatching { client.upload(sent, scratch, fixture.token) {} }.isFailure)
            fixture.admin("file-accept", JSONObject().put("id", sent.getString("id")))
            var progress = 0L
            client.upload(sent, scratch, fixture.token) { progress = it }
            assertEquals(bytes.size.toLong(), progress)
            val received = fixture.request("file-download", JSONObject().put("id", sent.getString("id")).toString().toByteArray())
            assertArrayEquals(bytes, received)
            val reply = fixture.admin("file-offer", fixture.meta("同名文件.bin", bytes))
            client.call("file-accept", JSONObject().put("id", reply.getString("id")), fixture.token)
            fixture.request("file-upload", bytes, reply.getString("id"))
            client.download(reply, scratch, fixture.token) { progress = it }
            assertEquals(bytes.size.toLong(), progress); assertEquals(fixture.sha(bytes), fixture.sha(scratch.readBytes()))
            val corrupt = JSONObject(reply.toString()).put("sha256", "0".repeat(64))
            assertTrue(runCatching { client.download(corrupt, scratch, fixture.token) {} }.isFailure)
            assertFalse(scratch.exists())
        }
    }
    @Test fun cancelledAndPausedTransfersCannotDeliver() {
        val bytes = "不能误存的内容😀".toByteArray()
        fixture.client().use { client ->
            val item = fixture.admin("file-offer", fixture.meta("取消.txt", bytes))
            client.call("file-reject", JSONObject().put("id", item.getString("id")), fixture.token)
            assertTrue(runCatching { fixture.request("file-upload", bytes, item.getString("id")) }.isFailure)
            val next = fixture.admin("file-offer", fixture.meta("暂停.txt", bytes))
            client.call("file-accept", JSONObject().put("id", next.getString("id")), fixture.token)
            client.call("pause", JSONObject().put("paused", true), fixture.token)
            assertTrue(runCatching { fixture.request("file-upload", bytes, next.getString("id")) }.isFailure)
            client.call("pause", JSONObject().put("paused", false), fixture.token)
            assertEquals("cancelled", client.call("file-list", token = fixture.token).getJSONArray("files").getJSONObject(1).getString("status"))
        }
    }
    @Test fun misleadingImageTypeAndProviderTraversalAreRejected() {
        val bytes = "this is not an image".toByteArray()
        val item = fixture.admin("file-offer", fixture.meta("假的.png", bytes, "image/png"))
        val id = item.getString("id")
        val part = TransferFiles.partial(fixture.context, id); part.writeBytes(bytes)
        try {
            TransferFiles.store(fixture.context, item, part)
            assertEquals("application/octet-stream", TransferFiles.record(fixture.context, id).getString("mime"))
            val uri = TransferFiles.uri(fixture.context, id)
            assertTrue(runCatching { fixture.context.contentResolver.openOutputStream(uri, "w") }.isFailure)
            assertTrue(runCatching { TransferFiles.data(fixture.context, "../../files/models") }.isFailure)
            fixture.context.contentResolver.openInputStream(uri)!!.use { assertArrayEquals(bytes, it.readBytes()) }
        } finally { TransferFiles.remove(fixture.context, id) }
    }
}
