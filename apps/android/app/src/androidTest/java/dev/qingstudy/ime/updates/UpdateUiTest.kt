//! 在模拟器检查真实设置入口、偏好持久化和公开签名索引。
package dev.qingstudy.ime

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.test.uiautomator.Direction
import org.junit.Assert.*
import org.junit.Test

class UpdateUiTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    @Test fun publishedCatalogOverHttps() {
        val key = context.assets.open("updates/public-key.txt").bufferedReader().use { it.readText().trim() }
        val releases = UpdateIndex.verified(UpdateTransport().index(java.util.concurrent.atomic.AtomicBoolean(false)), key)
        // 首次上线时索引为空。已有发行包后，验证手机和模拟器都能从旧版选到
        // 同一个新版本，不把测试版返回给稳定版用户，也不重复提示安装。
        val args = InstrumentationRegistry.getArguments()
        val expected = args.getString("published_beta_code")?.toLong()
        val current = expected ?: releases.maxOf { it.code }
        val from = args.getString("previous_beta_code")?.toLong() ?: current - 1
        assertTrue(from < current)
        for (abi in listOf("arm64-v8a", "x86_64")) {
            val supported = listOf(abi)
            val update = requireNotNull(UpdateIndex.choose(releases, "beta", from, supported, android.os.Build.VERSION.SDK_INT))
            assertEquals(current, update.code)
            assertEquals(abi, update.abi)
            if (expected != null) assertEquals("beta", update.channel)
            val stable = UpdateIndex.choose(releases, "stable", from, supported, android.os.Build.VERSION.SDK_INT)
            assertTrue(stable == null || stable.channel == "stable")
            assertNull(UpdateIndex.choose(releases, "beta", current, supported, android.os.Build.VERSION.SDK_INT))
        }
    }
    @Test fun settingsPreferencesAndRealSignedCatalog() {
        val prefs = UpdatePreferences.store(context)
        val saved = HashMap(prefs.all)
        try {
            prefs.edit().clear().commit()
            inst.runOnMainSync { UpdateManager.reset() }
            context.startActivity(Intent(context, SettingsActivity::class.java).putExtra("page", "about").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            device.wait(Until.findObject(By.text("检查更新")), 10000)!!.click()
            device.waitForIdle()
            assertNotNull(device.wait(Until.findObject(By.text("应用更新")), 5000))
            val auto = device.wait(Until.findObject(By.text("自动检查更新")), 5000)!!
            assertFalse(auto.isChecked); auto.click()
            assertTrue(device.wait(Until.hasObject(By.text("自动检查更新").checked(true)), 5000))
            assertTrue(prefs.getBoolean("auto", false))
            device.pressBack()
            assertTrue(device.wait(Until.hasObject(By.text("关于青学词芽")), 5000))
            device.waitForIdle()
            device.wait(Until.findObject(By.text("检查更新")), 5000)!!.click()
            device.waitForIdle()
            assertTrue(device.wait(Until.findObject(By.text("自动检查更新")), 5000)!!.isChecked)
            device.findObject(By.text("自动检查更新")).click()
            assertTrue(device.wait(Until.hasObject(By.text("自动检查更新").checked(false)), 5000))
            device.findObject(By.text("检查更新")).click()
            val result = java.util.regex.Pattern.compile("当前渠道暂无适合此设备的新版本|发现 .+")
            val connected = device.wait(Until.hasObject(By.text(result)), 45000)
            assertTrue("真实 GitHub HTTPS 索引状态：${UpdateManager.state}", connected)
            assertTrue(UpdateManager.state.phase in setOf("current", "new"))
            device.takeScreenshot(java.io.File(context.getExternalFilesDir(null), "update-connected.png"))
            device.findObject(By.clazz("android.widget.ScrollView")).scroll(Direction.DOWN, .8f)
            device.waitForIdle()
            device.wait(Until.findObject(By.text("更新渠道 · 测试版")), 5000)!!.click()
            device.wait(Until.findObject(By.text("稳定版")), 5000)!!.click()
            assertTrue(device.wait(Until.hasObject(By.text("更新渠道 · 稳定版")), 5000))
            assertEquals("stable", prefs.getString("channel", ""))
            val wifi = device.wait(Until.findObject(By.text("仅在 Wi-Fi 下下载")), 5000)!!
            assertTrue(wifi.isChecked); wifi.click()
            assertTrue(device.wait(Until.hasObject(By.text("仅在 Wi-Fi 下下载").checked(false)), 5000))
            assertFalse(prefs.getBoolean("wifi", true))
        } finally {
            inst.runOnMainSync { UpdateManager.reset() }
            val edit = prefs.edit().clear()
            saved.forEach { (k, v) -> when (v) { is Boolean -> edit.putBoolean(k,v); is Long -> edit.putLong(k,v); is String -> edit.putString(k,v) } }
            edit.commit()
        }
    }
}
