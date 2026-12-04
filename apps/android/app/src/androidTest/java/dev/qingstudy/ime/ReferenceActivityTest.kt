//! 验证原生词典目录、文件选择器结果、同名替换确认以及离线试查。
package dev.qingstudy.ime

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReferenceActivityTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private fun View.findText(value: String, description: Boolean = false): View? {
        if (description && contentDescription?.toString() == value) return this
        if (!description && this is TextView && text.toString() == value) return this
        if (this is ViewGroup) for (i in 0 until childCount) {
            getChildAt(i).findText(value, description)?.let { return it }
        }
        return null
    }

    private fun await(check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10000
        while (SystemClock.uptimeMillis() < deadline) {
            if (check()) return
            SystemClock.sleep(50)
        }
        assertTrue("页面未进入预期状态", check())
    }

    private fun ActivityScenario<ReferenceActivity>.waitText(value: String, description: Boolean = false) = await {
        var present = false
        onActivity { present = it.window.decorView.findText(value, description)?.isEnabled == true }
        present
    }

    private fun ActivityScenario<ReferenceActivity>.tap(value: String, description: Boolean = false) {
        waitText(value, description)
        onActivity { assertTrue(it.window.decorView.findText(value, description)!!.performClick()) }
    }

    @Test fun settingsSearchOpensLibraryAndRestoresQuery() {
        ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
            settings.onActivity { activity ->
                val search = activity.window.decorView.findText("搜索设置", true) as EditText
                search.setText("CC-CEDICT")
                var row = requireNotNull(activity.window.decorView.findText("释义词典"))
                while (!row.isClickable) row = row.parent as View
                assertTrue(row.performClick())
            }
            assertTrue(device.wait(Until.hasObject(By.text("下载目录")), 10000))
            device.pressBack()
            assertTrue(device.wait(Until.hasObject(By.desc("搜索设置").text("CC-CEDICT")), 10000))
        }
    }

    @Test fun catalogLicensesAndPublisherRoutesSurviveRecreation() {
        ActivityScenario.launch(ReferenceActivity::class.java).use { page ->
            for (name in ReferencePack.names.values) page.waitText(name)
            page.tap("CC-CEDICT 汉英词典 来源与许可", true)
            page.tap("许可声明")
            assertTrue(device.wait(Until.hasObject(By.text("CC-CEDICT 汉英词典 · 许可声明")), 10000))
            assertFalse(device.hasObject(By.textStartsWith("许可声明无法读取")))
            device.findObject(By.res("android", "button1")).click()
            page.tap("出版社词典")
            page.recreate()
            for (name in listOf("牛津 Oxford", "朗文 Longman", "柯林斯 Collins", "韦氏 Merriam-Webster", "剑桥 Cambridge")) {
                page.waitText("$name 官方授权说明", true)
            }
        }
    }

    private fun ActivityScenario<ReferenceActivity>.choose(action: String, label: String, source: File) {
        val response = Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(source)))
        val filter = IntentFilter(action).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            addDataType("*/*")
        }
        val monitor = instrumentation.addMonitor(filter, response, true)
        try {
            tap(label)
            assertEquals("应发出系统文档选择请求", 1, monitor.hits)
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test fun importLookupToggleAndConfirmedReplacement() {
        val source = File.createTempFile("reference-ui-", ".tsv", context.cacheDir)
        val sample = File.createTempFile("reference-sample-", ".tsv", context.cacheDir)
        val key = source.nameWithoutExtension
        val id = "local/${source.name}"
        try {
            source.writeText("$key\t首次导入\n")
            ActivityScenario.launch(ReferenceActivity::class.java).use { page ->
                page.tap("我的词典")
                page.choose(Intent.ACTION_CREATE_DOCUMENT, "保存 TSV 示例", sample)
                page.waitText("已保存 TSV 示例。")
                assertTrue(sample.readText().contains("irrigation\t灌溉"))
                page.choose(Intent.ACTION_OPEN_DOCUMENT, "导入本地词表", source)
                page.waitText("停用 ${source.name}", true)
                page.onActivity { activity ->
                    (activity.window.decorView.findText("中文或英文词头", true) as EditText).setText(key)
                }
                page.tap("查词")
                page.waitText("1. 首次导入")
                page.tap("停用 ${source.name}", true)
                page.waitText("启用 ${source.name}", true)
                assertTrue(ReferenceBooks.lookup(context, key).isEmpty())

                source.writeText(buildString {
                    appendLine("$key\t替换后的释义")
                    for (i in 2..30) appendLine("$key\t测试释义 $i")
                    appendLine("$key\t末条释义")
                })
                page.choose(Intent.ACTION_OPEN_DOCUMENT, "导入本地词表", source)
                assertTrue(device.wait(Until.hasObject(By.text("替换同名词表？")), 10000))
                device.findObject(By.res("android", "button2")).click()
                page.tap("启用 ${source.name}", true)
                page.waitText("1. 首次导入")
                page.choose(Intent.ACTION_OPEN_DOCUMENT, "导入本地词表", source)
                assertTrue(device.wait(Until.hasObject(By.text("替换同名词表？")), 10000))
                page.recreate()
                assertTrue(device.wait(Until.hasObject(By.text("替换同名词表？")), 10000))
                device.findObject(By.res("android", "button1")).click()
                page.waitText("1. 替换后的释义")
                page.tap("下一页")
                page.waitText("1. 末条释义")
                page.tap("上一页")
                page.waitText("1. 替换后的释义")
                page.tap("移除 ${source.name}", true)
                assertTrue(device.wait(Until.hasObject(By.text("移除「${source.name}」？")), 10000))
                device.findObject(By.res("android", "button1")).click()
                page.waitText("已移除「${source.name}」。")
                assertTrue(ReferenceBooks.lookup(context, key).isEmpty())
            }
        } finally {
            ReferenceBooks.remove(context, id)
            source.delete()
            sample.delete()
        }
    }
}
