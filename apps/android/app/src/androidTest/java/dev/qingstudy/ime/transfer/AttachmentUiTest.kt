//! 真附件页面、系统选择器及跨应用图片插入；保留输入内容与英文释义。
package dev.qingstudy.ime

import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.io.File

class AttachmentUiTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val fixture = AttachmentFixture()
    private var oldIme = ""
    private lateinit var originalFiles: Set<String>
    private fun desc(text: String) = device.wait(Until.findObject(By.desc(text)), 15000) ?: error("缺少 $text")
    private fun button(text: String, timeout: Long = 15000): UiObject2 {
        device.wait(Until.findObject(By.text(text)), 1500)?.let { return it }
        repeat(8) {
            val scroll = device.findObject(By.scrollable(true)) ?: return@repeat
            scroll.scroll(Direction.DOWN, .7f); SystemClock.sleep(200)
            device.findObject(By.text(text))?.let { return it }
        }
        return device.wait(Until.findObject(By.text(text)), timeout) ?: run {
            device.dumpWindowHierarchy(File(context.getExternalFilesDir(null), "attachment-failure.xml"))
            device.takeScreenshot(File(context.getExternalFilesDir(null), "attachment-failure.png")); error("缺少 $text")
        }
    }
    private fun waitUntil(test: () -> Boolean) { repeat(60) { if (test()) return; SystemClock.sleep(300) }; assertTrue(test()) }
    private fun shell(command: String) = device.executeShellCommand(command)
    @Before fun before() {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or 64 or 2 }
        oldIme = shell("settings get secure default_input_method").trim()
        originalFiles = TransferFiles.records(context).map { it.getString("id") }.toSet()
        shell("am force-stop com.android.documentsui")
        fixture.start(); shell("ime enable dev.qingstudy.ime/.PrototypeIme"); shell("ime set dev.qingstudy.ime/.PrototypeIme")
        device.setOrientationNatural()
    }
    @After fun after() {
        device.pressHome(); SystemClock.sleep(500)
        TransferFiles.records(context).filter { it.getString("id") !in originalFiles }.forEach { TransferFiles.remove(context, it.getString("id")) }
        fixture.end(); shell("ime set $oldIme"); device.unfreezeRotation()
    }
    private fun files() {
        shell("am start -W -n dev.qingstudy.ime/.MainActivity")
        context.startActivity(Intent(context, TransferFilesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        button("选择图片或文件")
    }
    private fun editor(image: Boolean = false) {
        shell("am force-stop dev.qingstudy.ime.test")
        shell("am start -W -n dev.qingstudy.ime.test/dev.qingstudy.ime.${if (image) "ImageFixtureActivity" else "EditorFixtureActivity"}")
        desc(if (image) "支持图片的外部输入框" else "外部文本框一").click()
        assertTrue(device.wait(Until.hasObject(By.desc("按键 q").enabled(true)), 20000))
    }
    private fun tapDesc(value: String) {
        repeat(3) {
            device.waitForIdle()
            try { desc(value).click(); return } catch (_: StaleObjectException) { }
        }
        error("节点持续失效：$value")
    }
    private fun panel() { tapDesc("工具 menu"); tapDesc("工具 transfer"); button("‹ 返回键盘") }
    private fun downloads() {
        tapDesc("Show roots"); device.waitForIdle()
        // 原生文件抽屉会在动画后替换节点；UiObject 在注入点击前重新解析选择器。
        val entry = device.findObject(UiSelector().resourceId("android:id/title").text("Downloads"))
        assertTrue(entry.waitForExists(10000)); entry.click()
        device.waitForIdle()
    }
    @Test fun receiveRejectPickerCancelAndReturnKeepEditor() {
        val bytes = "青学集中测试😀\n完整文件".toByteArray()
        val offered = fixture.admin("file-offer", fixture.meta("集中测试.txt", bytes, "text/plain"))
        editor()
        shell("am broadcast -a dev.qingstudy.test.EDIT -p dev.qingstudy.ime.test --es source64 5L+d55WZ5Y6f5paH --ei start 4 --ei end 4")
        assertTrue(device.wait(Until.hasObject(By.desc("外部文本框一").text("保留原文")), 5000)); SystemClock.sleep(600)
        val before = desc("外部文本框一").text
        panel(); button("图片与文件").click()
        assertEquals("offered", fixture.files().getJSONObject(0).getString("status"))
        button("接收 集中测试.txt").click()
        waitUntil { fixture.files().getJSONObject(0).getString("status") == "accepted" }
        fixture.request("file-upload", bytes, offered.getString("id"))
        waitUntil { TransferFiles.data(context, offered.getString("id")).isFile }
        assertArrayEquals(bytes, TransferFiles.data(context, offered.getString("id")).readBytes())
        button("保存 集中测试.txt").click()
        assertTrue(device.wait(Until.hasObject(By.pkg("com.google.android.documentsui")), 5000) || device.hasObject(By.pkg("com.android.documentsui")))
        device.pressBack(); button("选择图片或文件").click()
        SystemClock.sleep(600); device.pressBack()
        device.takeScreenshot(File(context.getExternalFilesDir(null), "attachment-received.png"))
        val rejected = fixture.admin("file-offer", fixture.meta("拒绝.txt", bytes))
        button("拒绝 拒绝.txt").click()
        waitUntil { fixture.files().getJSONObject(1).getString("status") == "rejected" }
        assertFalse(TransferFiles.data(context, rejected.getString("id")).exists())
        device.pressBack(); desc("外部文本框一")
        assertEquals(before, desc("外部文本框一").text)
        for (letter in "nihao") desc("按键 $letter").click()
        assertTrue(device.wait(Until.hasObject(By.desc(java.util.regex.Pattern.compile("候选 你好，.*hello.*"))), 15000))
    }
    @Test fun imagePreviewSupportsRealPermissionAndHidesUnsupportedInsert() {
        val bitmap = Bitmap.createBitmap(32, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(22, 126, 100)) }
        val bytes = ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }.toByteArray(); bitmap.recycle()
        val offered = fixture.admin("file-offer", fixture.meta("测试图片.png", bytes, "image/png")); val id = offered.getString("id")
        fixture.client().use { client ->
            client.call("file-accept", JSONObject().put("id", id), fixture.token); fixture.request("file-upload", bytes, id)
            val part = TransferFiles.partial(context, id); client.download(offered, part, fixture.token) {}; TransferFiles.store(context, offered, part)
        }
        editor(); panel(); button("查看图片").click(); button("复制图片")
        assertFalse(device.hasObject(By.text("插入图片")))
        device.takeScreenshot(File(context.getExternalFilesDir(null), "attachment-image-unsupported.png"))
        editor(true); panel(); button("查看图片").click()
        SystemClock.sleep(400); device.takeScreenshot(File(context.getExternalFilesDir(null), "attachment-image.png"))
        button("插入图片").click()
        assertTrue(device.wait(Until.hasObject(By.desc("支持图片的外部输入框").text("IMAGE_OK:" + fixture.sha(bytes))), 7000))
    }
    @Test fun phoneFileIsHeldUntilComputerAccepts() {
        val file = File(context.cacheDir, "phone-send-test.txt").apply { writeText("手机发送😀\n完整内容") }
        val messages = java.util.concurrent.CopyOnWriteArrayList<String>()
        lateinit var session: TransferFileSession
        inst.runOnMainSync { session = TransferFileSession(context) { _, message -> messages.add(message) }; session.start(); session.offer(android.net.Uri.fromFile(file)) }
        try {
            waitUntil { fixture.files().length() == 1 }
            val item = fixture.files().getJSONObject(0)
            assertEquals("offered", item.getString("status"))
            assertTrue(runCatching { fixture.request("file-download", JSONObject().put("id", item.getString("id")).toString().toByteArray()) }.isFailure)
            fixture.admin("file-accept", JSONObject().put("id", item.getString("id")))
            waitUntil { fixture.files().getJSONObject(0).getString("status") == "ready" }
            assertArrayEquals(file.readBytes(), fixture.request("file-download", JSONObject().put("id", item.getString("id")).toString().toByteArray()))
        } finally { inst.runOnMainSync { session.close() }; file.delete() }
    }
    @Test fun repeatedFreshEditorTransferEntry() {
        repeat(6) {
            editor(); panel(); button("‹ 返回键盘").click()
            assertTrue(device.hasObject(By.desc("按键 q")))
        }
    }
    @Test fun saveThenReselectThroughSystemDocuments() {
        val name = "qingxue-batch-save-${System.currentTimeMillis()}.txt"
        val bytes = "集中验收原文😀\n第二行".toByteArray()
        val item = fixture.admin("file-offer", fixture.meta(name, bytes, "text/plain")); val id = item.getString("id")
        fixture.client().use { client ->
            client.call("file-accept", JSONObject().put("id", id), fixture.token); fixture.request("file-upload", bytes, id)
            val part = TransferFiles.partial(context, id); client.download(item, part, fixture.token) {}; TransferFiles.store(context, item, part)
        }
        files(); button("保存 $name").click()
        downloads()
        button("SAVE").click()
        assertTrue(device.wait(Until.hasObject(By.desc("附件传输状态").text("已保存到所选位置")), 10000))
        assertEquals(String(bytes), shell("cat /sdcard/Download/$name"))
        button("选择图片或文件").click(); downloads(); button(name).click(); button("发送").click()
        waitUntil { fixture.files().length() == 2 }
        val sent = fixture.files().getJSONObject(1)
        fixture.admin("file-accept", JSONObject().put("id", sent.getString("id")))
        waitUntil { fixture.files().getJSONObject(1).getString("status") == "ready" }
        assertArrayEquals(bytes, fixture.request("file-download", JSONObject().put("id", sent.getString("id")).toString().toByteArray()))
        shell("rm -f /sdcard/Download/$name")
    }
}
