//! 通过独立测试应用写入真实系统剪贴板，再经过系统输入连接取回和粘贴。
package dev.qingstudy.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

@RunWith(AndroidJUnit4::class)
class ClipboardKeyboardTest {
    @Test fun historyGroupShortcutAndOrdinarySpace() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        val args = InstrumentationRegistry.getArguments()
        val code = args.getString("clipCode") ?: "sh"
        val suffix = args.getString("clipRun") ?: SystemClock.uptimeMillis().toString()
        val first = "alpha" + suffix
        val second = "beta" + suffix
        val secret = "private" + suffix
        fun shell(cmd: String) = device.executeShellCommand(cmd)
        fun field(label: String) = device.wait(Until.findObject(By.desc(label).enabled(true)), 12000) ?: run {
            val file = java.io.File(inst.targetContext.getExternalFilesDir(null), "clip53-fixture.xml")
            device.dumpWindowHierarchy(file)
            error("缺少控件 " + label)
        }
        fun click(label: String) = field(label).click()
        fun fixture(args: String) { shell("am broadcast -a dev.qingstudy.test.EDIT -p dev.qingstudy.ime.test " + args) }
        fun copy(text: String, sensitive: Boolean = false) {
            fixture("--es clipboardFixture " + text + " --ez sensitive " + sensitive)
            SystemClock.sleep(200)
        }
        fun openPanel() = click("工具 clipboard")
        fun backPanel() = click("返回键盘或上一步")
        fun input(text: String) { shell("input text " + text) }
        fun expect(text: String) = assertTrue("输入框应显示 " + text,
            device.wait(Until.hasObject(By.desc("外部文本框一").text(text)), 10000))
        fun button(text: String) = device.wait(Until.findObject(By.text(text).clickable(true)), 10000)
            ?: error("缺少按钮 " + text)
        shell("ime enable dev.qingstudy.ime/.PrototypeIme")
        shell("ime set com.android.inputmethod.latin/.LatinIME")
        shell("ime set dev.qingstudy.ime/.PrototypeIme")
        inst.targetContext.startActivity(Intent().setComponent(ComponentName("dev.qingstudy.ime.test",
            "dev.qingstudy.ime.EditorFixtureActivity")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        click("外部文本框一")
        fixture("--ez showIme true")
        device.waitForKeyboardGeometry()
        openPanel()
        if (args.getString("clipPhase") == "verify") {
            field(first)
            val row = field(first).parent
            row.findObject(By.desc("移除这条历史")).click()
            assertFalse(device.hasObject(By.desc(first)))
            backPanel()
            input("cphf")
            click("粘贴 · 单段测试")
            expect(first)
            openPanel()
            click("快捷输入"); click("移除简码 cphf")
            backPanel()
            return
        }
        val prior = field("记录剪贴历史").isChecked
        if (prior) click("记录剪贴历史")
        backPanel()
        copy("off" + suffix)
        openPanel()
        assertFalse(device.hasObject(By.desc("off" + suffix)))
        click("记录剪贴历史")
        backPanel()
        copy(first); copy(second); copy(secret, true); copy(first)
        openPanel()
        assertEquals(1, device.findObjects(By.desc(first)).size)
        assertTrue(device.hasObject(By.desc(second)))
        assertFalse(device.hasObject(By.desc(secret)))
        assertFalse(device.hasObject(By.desc("off" + suffix)))
        click("多选"); click(second); click(first); click("设简码 · 2 条")
        field("名称").text = "测试资料"
        field("拼音简码").text = code
        if (!device.hasObject(By.text("保存快捷输入").clickable(true))) device.pressBack()
        button("保存快捷输入").click()
        field("外部文本框一").click()
        input(code)
        val quick = "粘贴 · 测试资料（2 条）"
        field(quick)
        val normal = device.findObjects(By.desc(Pattern.compile("候选 .+"))).first().contentDescription
            .removePrefix("候选 ").substringBefore("，")
        device.pressKeyCode(KeyEvent.KEYCODE_SPACE)
        expect(normal)
        fixture("--es source xyz --ei start 0 --ei end 3")
        field("整理选中内容")
        // 从选区栏直接粘贴，确认一次 commitText 替换原选区且不触发宿主回车。
        openPanel()
        click("快捷输入"); click("粘贴快捷输入 测试资料")
        expect(second + "\n" + first)
        fixture("--es source X --ei start 1 --ei end 1")
        input(code)
        click(quick)
        expect("X" + second + "\n" + first)
        input("jtb"); click("打开剪贴栏")
        click(first)
        expect("X" + second + "\n" + first + first)
        input("jiantieban"); click("打开剪贴栏")
        click("快捷输入"); click("移除简码 " + code)
        if (!prior) click("记录剪贴历史")
        if (args.getString("clipPhase") == "seed") {
            click("最近复制")
            field(first).parent.findObject(By.desc("为这条设简码")).click()
            field("名称").text = "单段测试"
            field("拼音简码").text = "cphf"
            if (!device.hasObject(By.text("保存快捷输入").clickable(true))) device.pressBack()
            button("保存快捷输入").click()
            field("外部文本框一")
            return
        }
        backPanel()
    }
}

