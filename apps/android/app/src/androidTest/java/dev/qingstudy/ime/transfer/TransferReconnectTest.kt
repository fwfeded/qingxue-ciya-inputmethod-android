//! 主机重启实际 HTTPS 服务期间保持键盘可用；服务恢复后使用原配对接收文字。
package dev.qingstudy.ime

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import java.io.File

class TransferReconnectTest {
    @Test fun realServiceRestartKeepsTypingAndReconnects() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val device = UiDevice.getInstance(inst)
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or 64 or 2 }
        val fixture = JSONObject(File(context.getExternalFilesDir(null), "transfer-fixture.json").readText())
        fun admin(op: String, data: JSONObject = JSONObject()): JSONObject {
            val request = Request.Builder().url("http://10.0.2.2:8880/api/$op").header("Host", "127.0.0.1:8880")
                .header("Authorization", "Bearer ${fixture.getString("admin")}").post(data.toString().toRequestBody()).build()
            return OkHttpClient().newCall(request).execute().use { check(it.isSuccessful); JSONObject(it.body!!.string()) }
        }
        val previous = device.executeShellCommand("settings get secure default_input_method").trim()
        val marker = File(context.getExternalFilesDir(null), "transfer-restart.signal")
        val endpoint = TransferEndpoint.parse(admin("invite").getJSONArray("links").getString(0))
        TransferNetwork(endpoint.origin, endpoint.pin).use { client ->
            val pending = client.call("pair", JSONObject().put("invite", endpoint.invite).put("name", "reconnect-test"))
            val request = JSONObject().put("id", pending.getString("id"))
            admin("approve", request)
            TransferStore.pair(context, endpoint, client.call("confirm", request, pending.getString("secret")))
        }
        try {
            device.executeShellCommand("ime enable dev.qingstudy.ime/.PrototypeIme")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            device.executeShellCommand("am force-stop dev.qingstudy.ime.test")
            device.executeShellCommand("am start -W -n dev.qingstudy.ime.test/dev.qingstudy.ime.EditorFixtureActivity")
            device.wait(Until.findObject(By.desc("外部文本框一")), 10000)!!.click()
            val space = device.wait(Until.findObject(By.desc("按键 空格")), 20000)!!
            marker.writeText("ready")
            val deadline = SystemClock.elapsedRealtime() + 45000
            while (marker.readText().trim() != "stopped" && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(200)
            assertEquals("stopped", marker.readText().trim())
            space.click()
            assertTrue(device.wait(Until.hasObject(By.desc("外部文本框一").text(" ")), 3000))
            marker.writeText("typed")
            assertTrue("电脑服务重启后应自动恢复接收", device.wait(Until.hasObject(By.textContains("服务已重启")), 45000))
            device.findObject(By.desc("来自电脑，点击粘贴")).click()
            assertEquals(" 服务已重启", device.findObject(By.desc("外部文本框一")).text)
        } finally {
            marker.writeText("finished")
            device.pressHome(); device.executeShellCommand("ime set $previous"); TransferStore.forget(context)
        }
    }
}
