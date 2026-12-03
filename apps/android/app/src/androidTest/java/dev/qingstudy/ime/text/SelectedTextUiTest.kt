//! 真宿主与真实 Qwen 服务回归：选区采用、撤回、取消和外部编辑不会互相覆盖。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import java.io.File

class SelectedTextUiTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(inst)
    private val context = inst.targetContext
    private val source = "嗯我我明天下午三点到东门你不用来接我等我到了再给你打电话"
    private val prefix = "😀补充："
    private val suffix = "\n另外带伞"
    private val full get() = prefix + source + suffix
    private var originalIme = ""
    private fun shell(command: String) = device.executeShellCommand(command)
    private fun edit(text: String? = null, first: Int? = null, last: Int? = first, field: Int = 0) {
        // 测试包接收器只控制它自己的 EditText，不存在于产品 APK。
        shell("am broadcast -a dev.qingstudy.test.EDIT -p dev.qingstudy.ime.test --ei field $field" +
            (text?.let { " --es source64 " + android.util.Base64.encodeToString(it.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP) } ?: "") +
            (first?.let { " --ei start $it --ei end $last" } ?: ""))
        SystemClock.sleep(500)
    }
    private fun waitDesc(desc: String, timeout: Long = 10000) = device.wait(Until.findObject(By.desc(desc)), timeout)
        ?: run {
            device.takeScreenshot(File(context.getExternalFilesDir(null), "selected-text-missing.png"))
            device.dumpWindowHierarchy(File(context.getExternalFilesDir(null), "selected-text-missing.xml"))
            throw AssertionError("缺少 $desc")
        }
    private fun text() = waitDesc("外部文本框一").text
    private fun select() {
        edit(full, prefix.length, prefix.length + source.length)
        waitDesc("整理选中内容")
    }
    private fun runReview() {
        select(); waitDesc("整理选中内容").click()
        waitDesc("选区整理状态")
        assertEquals(full, text())
        assertTrue("真实模型结果应可采用", device.wait(Until.hasObject(By.text("采用结果").enabled(true)), 125000))
    }
    @Before fun setup() {
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        originalIme = shell("settings get secure default_input_method").trim()
        shell("ime enable dev.qingstudy.ime/.PrototypeIme"); shell("ime set dev.qingstudy.ime/.PrototypeIme")
        device.setOrientationNatural()
        // 集中回归的上一组可能保留外部夹具任务，重新建立本组宿主进程。
        shell("am force-stop dev.qingstudy.ime.test")
        shell("am start -W -n dev.qingstudy.ime.test/dev.qingstudy.ime.EditorFixtureActivity")
        waitDesc("外部文本框一").click(); SystemClock.sleep(1500)
    }
    @After fun finish() {
        device.pressBack(); shell("am force-stop dev.qingstudy.ime.test")
        if (originalIme.isNotEmpty() && originalIme != "null") shell("ime set $originalIme")
        device.setOrientationNatural(); device.unfreezeRotation()
    }
    @Test fun selectionEntryExists() { select() }
    @Test fun consecutiveSelectionsInSameEditorCanBeReviewedAdoptedAndUndone() {
        val sources = listOf(source, "这笔钱不是八千是一万八千元不要今天转账等合同签完再转", "明天下午三点在东门开会不要迟到")
        val draft = prefix + sources.joinToString("\n") + suffix
        device.waitForKeyboardGeometry()
        val rows = JSONArray()
        fun textPid() = shell("pidof dev.qingstudy.ime:text").trim()
        assertEquals("冷启动前文字进程应已退出", "", textPid())
        var lastReview = 0L
        for ((index, selected) in sources.withIndex()) {
            val start = draft.indexOf(selected)
            val end = start + selected.length
            edit(if (index == 0) draft else null, start, end)
            val entry = waitDesc("整理选中内容")
            val clicked = SystemClock.elapsedRealtime()
            entry.click()
            val action = requireNotNull(device.wait(Until.findObject(By.text("采用结果")), 125000)) { "未返回整理结果" }
            val reviewed = SystemClock.elapsedRealtime()
            assertTrue(waitDesc("选区整理状态").text, action.isEnabled)
            val result = waitDesc("选区整理结果").text
            assertTrue(result.isNotBlank())
            assertEquals(draft, text())
            val afterReviewPid = textPid()
            action.click()
            val undo = waitDesc("撤回本次整理")
            assertEquals(draft.replaceRange(start, end, result), text())
            undo.click()
            assertTrue(device.wait(Until.hasObject(By.desc("外部文本框一").text(draft)), 5000))
            // 输入框先改文字，输入法随后异步确认选区和光标；等上一笔确认完再选择下一句。
            assertTrue(device.wait(Until.gone(By.desc("撤回本次整理")), 5000))
            rows.put(JSONObject().put("source", selected).put("result", result).put("accepted", true)
                .put("adoptAndUndo", true).put("clickedElapsedMs", clicked).put("clickToReviewMs", reviewed - clicked)
                .put("afterReviewPid", afterReviewPid))
            lastReview = reviewed
        }
        val afterUndoPid = textPid()
        while (textPid().isNotEmpty() && SystemClock.elapsedRealtime() - lastReview < 22000) SystemClock.sleep(200)
        val evidence = JSONObject().put("cases", rows).put("afterLastUndoPid", afterUndoPid)
            .put("releaseObservedAfterLastReviewMs", SystemClock.elapsedRealtime() - lastReview)
            .put("finalPid", textPid())
        File(context.getExternalFilesDir(null), "selected-consecutive.json").writeText(evidence.toString(2))
        assertEquals("空闲后应回收文字进程", "", textPid())
        if (InstrumentationRegistry.getArguments().getString("expectWarm") == "true") {
            val workers = (0 until rows.length()).map { rows.getJSONObject(it).getString("afterReviewPid") }
            assertTrue("同一编辑器三次整理应复用一个文字进程：$workers", workers.first().isNotEmpty() && workers.distinct().size == 1)
            assertEquals(workers.last(), afterUndoPid)
        }
    }
    @Test fun typingAndDeletingInSameEditorReuseTheWorkerOnNextSelection() {
        device.waitForKeyboardGeometry()
        runReview()
        fun textPid() = shell("pidof dev.qingstudy.ime:text").trim()
        val firstPid = textPid()
        assertTrue("须保留当前整理进程", firstPid.isNotEmpty())
        device.findObject(By.text("采用结果")).click()
        waitDesc("撤回本次整理").click()
        assertTrue(device.wait(Until.gone(By.desc("撤回本次整理")), 5000))
        assertEquals(full, text())
        val at = full.indexOf("你不用")
        edit(first = at)
        waitDesc("按键 ，").click()
        val punctuated = java.util.regex.Pattern.compile(java.util.regex.Pattern.quote(full.substring(0, at)) +
            "[，,]" + java.util.regex.Pattern.quote(full.substring(at)))
        val editor = By.desc("外部文本框一").text(punctuated)
        assertTrue("普通标点须进入原输入框", device.wait(Until.hasObject(editor), 5000))
        waitDesc("按键 ⌫").click()
        assertTrue(device.wait(Until.hasObject(By.desc("外部文本框一").text(full)), 5000))
        waitDesc("按键 ，").click()
        val modified = requireNotNull(device.wait(Until.findObject(editor), 5000)).text
        edit(first = prefix.length, last = prefix.length + source.length + 1)
        waitDesc("整理选中内容").click()
        assertTrue(device.wait(Until.hasObject(By.text("采用结果").enabled(true)), 125000))
        assertEquals("普通编辑后应沿用同一文字进程", firstPid, textPid())
        assertEquals(modified.substring(prefix.length, prefix.length + source.length + 1), waitDesc("选区整理原文").text)
        assertEquals(modified, text())
        device.findObject(By.text("保留原文")).click()
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (textPid().isNotEmpty() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertEquals("显式取消后应立即释放", "", textPid())
        assertEquals(modified, text())
    }
    @Test fun actualModelAdoptsOnlySelectionAndUndoRestoresOriginal() {
        runReview()
        val output = waitDesc("选区整理结果").text
        assertTrue(output.isNotEmpty()); assertFalse(output == source)
        device.takeScreenshot(File(context.getExternalFilesDir(null), "selected-text-review.png"))
        device.findObject(By.text("采用结果")).click()
        waitDesc("撤回本次整理")
        assertEquals(prefix + output + suffix, text())
        waitDesc("撤回本次整理").click()
        SystemClock.sleep(700); assertEquals(full, text())
        assertFalse(device.hasObject(By.desc("撤回本次整理")))
        assertFalse(device.hasObject(By.desc("选区整理状态")))
    }
    @Test fun cancelAndBackReturnToSameChatWithoutLateWrites() {
        for (back in listOf(false, true)) {
            select(); waitDesc("整理选中内容").click(); waitDesc("选区整理状态")
            if (back) device.pressBack() else device.findObject(By.text("取消整理")).click()
            assertTrue(device.wait(Until.gone(By.desc("选区整理状态")), 3000))
            SystemClock.sleep(1500); assertEquals(full, text())
            assertTrue(device.wait(Until.hasObject(By.desc("整理选中内容")), 5000))
        }
    }
    @Test fun sameLengthExternalEditAndFocusChangeDiscardPendingResults() {
        select(); waitDesc("整理选中内容").click(); waitDesc("选区整理状态")
        val changed = full.replace("带伞", "带包")
        edit(changed, prefix.length, prefix.length + source.length)
        assertTrue(device.wait(Until.gone(By.desc("选区整理状态")), 5000))
        assertEquals(changed, text())
        select(); waitDesc("整理选中内容").click(); waitDesc("选区整理状态")
        waitDesc("外部文本框二").click()
        assertTrue(device.wait(Until.gone(By.desc("选区整理状态")), 5000))
        assertEquals(full, text())
    }
    @Test fun completedResultCannotOverwriteChangedOriginalOrLaterTyping() {
        runReview(); val changed = full.replace("带伞", "带包")
        edit(changed, prefix.length, prefix.length + source.length)
        assertTrue(device.wait(Until.gone(By.text("采用结果")), 5000)); assertEquals(changed, text())
        runReview(); val output = waitDesc("选区整理结果").text
        device.findObject(By.text("采用结果")).click(); waitDesc("撤回本次整理")
        val later = prefix + output + suffix + "新文字"
        edit(later, later.length)
        assertTrue(device.wait(Until.gone(By.desc("撤回本次整理")), 5000)); assertEquals(later, text())
    }
    @Test fun movingSelectionCancelsAndPasswordNeverOffersTool() {
        select(); waitDesc("整理选中内容").click(); waitDesc("选区整理状态")
        edit(first = 0, last = 1)
        assertTrue(device.wait(Until.gone(By.desc("选区整理状态")), 5000)); assertEquals(full, text())
        edit(source, 0, source.length, 2)
        assertFalse(device.hasObject(By.desc("整理选中内容")))
        waitDesc("外部文本框一").click(); edit(first = full.length)
        assertFalse(device.hasObject(By.desc("整理选中内容")))
    }
    @Test fun missingModelReturnsToSameChatAndLandscapeActionsRemainVisible() {
        val marker = File(TextModels.directory(context), "verified")
        val saved = marker.readBytes()
        try {
            marker.writeText("test-only-unverified")
            select(); waitDesc("整理选中内容").click()
            assertTrue(device.wait(Until.hasObject(By.text("管理文字包")), 10000))
            device.findObject(By.text("管理文字包")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("文字包状态")), 10000))
            device.pressBack(); assertEquals(full, text())
            assertFalse(device.hasObject(By.desc("选区整理状态")))
            device.setOrientationLeft(); SystemClock.sleep(1000)
            waitDesc("外部文本框一").click(); SystemClock.sleep(700)
            device.waitForKeyboardGeometry()
            select(); waitDesc("整理选中内容").click()
            assertTrue(device.wait(Until.hasObject(By.text("保留原文")), 10000))
            val bounds = device.findObject(By.text("保留原文")).visibleBounds
            assertTrue(bounds.height() > 32); assertTrue(bounds.bottom <= device.displayHeight)
            device.takeScreenshot(File(context.getExternalFilesDir(null), "selected-text-landscape.png"))
            device.findObject(By.text("保留原文")).click(); assertEquals(full, text())
        } finally { marker.writeBytes(saved) }
    }
}
