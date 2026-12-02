//! 真电脑服务与外部聊天编辑器：双端配对、候选不被接收覆盖、明确粘贴与选区发送。
package dev.qingstudy.ime

import android.content.Intent
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File
import java.util.UUID

class TransferUiTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val fixture by lazy { JSONObject(File(context.getExternalFilesDir(null), "transfer-fixture.json").readText()) }
    private var previous = ""
    private fun shell(command: String) = device.executeShellCommand(command)
    private fun desc(value: String, timeout: Long = 12000) = device.wait(Until.findObject(By.desc(value)), timeout) ?: error("缺少 $value")
    private fun button(value: String) = device.wait(Until.findObject(By.text(value)), 12000) ?: error("缺少 $value")
    private fun admin(op: String, data: JSONObject = JSONObject()): JSONObject {
        val request = Request.Builder().url("http://10.0.2.2:8880/api/$op").header("Host", "127.0.0.1:8880")
            .header("Authorization", "Bearer ${fixture.getString("admin")}").post(data.toString().toRequestBody()).build()
        return OkHttpClient().newCall(request).execute().use { check(it.isSuccessful); JSONObject(it.body!!.string()) }
    }
    private fun edit(text: String, start: Int = text.length, end: Int = start, field: Int = 0) {
        val encoded = android.util.Base64.encodeToString(text.toByteArray(), android.util.Base64.NO_WRAP)
        shell("am broadcast -a dev.qingstudy.test.EDIT -p dev.qingstudy.ime.test --es source64 $encoded --ei start $start --ei end $end --ei field $field")
        SystemClock.sleep(500)
    }
    private fun editor() {
        shell("am start -W -n dev.qingstudy.ime.test/dev.qingstudy.ime.EditorFixtureActivity")
        desc("外部文本框一").click()
        val ready = device.wait(Until.hasObject(By.desc("按键 q").enabled(true)), 20000)
        if (!ready) {
            device.takeScreenshot(File(context.getExternalFilesDir(null), "transfer-editor-failure.png"))
            device.dumpWindowHierarchy(File(context.getExternalFilesDir(null), "transfer-editor-failure.xml"))
        }
        assertTrue(ready)
        SystemClock.sleep(600)
    }
    private fun pair() {
        val invite = admin("invite").getJSONArray("links").getString(0)
        context.startActivity(Intent(context, TransferActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        button("添加电脑").click(); desc("电脑连接码").text = invite; button("连接").click()
        val code = desc("互传配对码").text
        val pending = admin("status").getJSONArray("pending").getJSONObject(0)
        assertEquals(code, pending.getString("code"))
        button("号码一致，确认配对").click()
        assertTrue(device.wait(Until.hasObject(By.text("等待电脑确认相同号码…")), 5000))
        assertTrue(TransferStore.config(context).optString("token").isEmpty())
        admin("approve", JSONObject().put("id", pending.getString("id")))
        button("已关联电脑")
        device.takeScreenshot(File(context.getExternalFilesDir(null), "transfer-device.png"))
        device.pressBack(); editor()
    }
    private fun send(text: String) = admin("send", JSONObject().put("id", UUID.randomUUID().toString()).put("text", text))
    private fun menu() { desc("工具 menu").click(); button("手机电脑互传").click() }
    @Before fun before() {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or 64 or 2 }
        previous = shell("settings get secure default_input_method").trim()
        TransferStore.forget(context)
        admin("pause", JSONObject().put("paused", false)); admin("clear")
        val devices = admin("status").getJSONArray("devices")
        for (i in 0 until devices.length()) admin("revoke", JSONObject().put("id", devices.getJSONObject(i).getString("id")))
        val pending = admin("status").getJSONArray("pending")
        for (i in 0 until pending.length()) admin("reject", JSONObject().put("id", pending.getJSONObject(i).getString("id")))
        shell("ime enable dev.qingstudy.ime/.PrototypeIme"); shell("ime set dev.qingstudy.ime/.PrototypeIme")
        shell("am force-stop dev.qingstudy.ime.test")
        device.setOrientationNatural()
    }
    @After fun after() {
        device.pressHome(); shell("ime set $previous"); SystemClock.sleep(600)
        val config = TransferStore.config(context)
        if (config.optString("device").isNotEmpty()) admin("revoke", JSONObject().put("id", config.getString("device")))
        TransferStore.forget(context); device.setOrientationNatural(); device.unfreezeRotation()
    }
    @Test fun realPairThenReceiveWithoutOverwritingCandidatesAndSendSelectedText() {
        pair(); edit("前缀")
        for (letter in "nihao") desc("按键 $letter").click()
        val translated = By.desc(java.util.regex.Pattern.compile("候选 你好，.*hello.*"))
        assertTrue(device.wait(Until.hasObject(translated), 15000))
        send("电脑文字😀\n第二行")
        SystemClock.sleep(2800)
        assertTrue(device.hasObject(translated))
        assertFalse(device.hasObject(By.desc("来自电脑，点击粘贴")))
        desc("按键 空格").click()
        desc("来自电脑，点击粘贴").click()
        assertTrue(desc("外部文本框一").text.endsWith("电脑文字😀\n第二行"))
        SystemClock.sleep(3000)
        assertFalse("重复轮询不能重复提示", device.hasObject(By.desc("来自电脑，点击粘贴")))
        edit("保留前缀发送选区保留后缀", 4, 8)
        desc("工具 transfer").click()
        button("‹ 返回键盘")
        SystemClock.sleep(500)
        device.takeScreenshot(File(context.getExternalFilesDir(null), "transfer-panel.png"))
        if (!device.hasObject(By.text("复制并传到电脑")))
            UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().text("复制并传到电脑"))
        button("复制并传到电脑").click()
        SystemClock.sleep(2000)
        val messages = admin("status").getJSONArray("received")
        assertEquals("发送选区", messages.getJSONObject(messages.length() - 1).getString("text"))
        button("‹ 返回键盘").click()
        assertEquals("保留前缀发送选区保留后缀", desc("外部文本框一").text)
    }
    @Test fun sourceChangeBackPasswordPauseAndRecovery() {
        pair(); edit("原文")
        send("远端内容"); desc("来自电脑，点击粘贴")
        menu(); edit("用户已更改")
        device.findObject(By.text("粘贴到输入框"))?.click()
        assertEquals("用户已更改", desc("外部文本框一").text)
        if (device.hasObject(By.text("‹ 返回键盘"))) button("‹ 返回键盘").click()
        menu(); device.pressBack()
        assertEquals("用户已更改", desc("外部文本框一").text)
        assertTrue(device.hasObject(By.desc("按键 q")))
        edit("private", field = 2)
        assertFalse(device.hasObject(By.desc("来自电脑，点击粘贴")))
        desc("工具 menu").click(); button("手机电脑互传").click()
        assertFalse(device.hasObject(By.text("读取手机剪贴板")))
        editor(); edit("继续")
        context.startActivity(Intent(context, TransferActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        button("启用互传").click(); button("已暂停互传")
        assertFalse(TransferStore.config(context).getBoolean("enabled"))
        button("启用互传").click(); button("已恢复互传")
        assertTrue(TransferStore.config(context).getBoolean("enabled"))
        device.pressBack(); editor()
        admin("pause", JSONObject().put("paused", true)); SystemClock.sleep(3000)
        assertTrue(device.hasObject(By.desc("按键 q")))
        admin("pause", JSONObject().put("paused", false)); send("恢复连接")
        assertTrue(device.wait(Until.hasObject(By.textContains("恢复连接")), 35000))
        device.takeScreenshot(File(context.getExternalFilesDir(null), "transfer-notice.png"))
    }
    @Test fun cancelledPairNeverStoresTrust() {
        val link = admin("invite").getJSONArray("links").getString(0)
        context.startActivity(Intent(context, TransferActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        button("添加电脑").click(); desc("电脑连接码").text = link; button("连接").click()
        desc("互传配对码"); button("取消配对").click(); button("尚未关联电脑")
        assertTrue(TransferStore.config(context).optString("token").isEmpty())
        assertEquals(0, admin("status").getJSONArray("devices").length())
    }
}
