//! 现有版本上的红灯检查：从真实外部编辑器键盘进入互传，不增加测试专用产品入口。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import org.junit.Test
import org.junit.Assert.*

class TransferEntryTest {
    @Test fun keyboardHasTransferEntry() {
        val inst = InstrumentationRegistry.getInstrumentation()
        inst.uiAutomation.serviceInfo = inst.uiAutomation.serviceInfo.apply { flags = flags or 64 or 2 }
        val device = UiDevice.getInstance(inst)
        val previous = device.executeShellCommand("settings get secure default_input_method").trim()
        try {
            device.executeShellCommand("ime enable dev.qingstudy.ime/.PrototypeIme")
            device.executeShellCommand("ime set dev.qingstudy.ime/.PrototypeIme")
            device.executeShellCommand("am force-stop dev.qingstudy.ime.test")
            device.executeShellCommand("am start -W -n dev.qingstudy.ime.test/dev.qingstudy.ime.EditorFixtureActivity")
            device.wait(Until.findObject(By.desc("外部文本框一")), 10000)!!.click()
            val ready = device.wait(Until.hasObject(By.desc("按键 q").enabled(true)), 20000)
            if (!ready) {
                device.takeScreenshot(java.io.File(inst.targetContext.getExternalFilesDir(null), "transfer-entry-failure.png"))
                device.dumpWindowHierarchy(java.io.File(inst.targetContext.getExternalFilesDir(null), "transfer-entry-failure.xml"))
            }
            assertTrue(ready)
            device.wait(Until.findObject(By.desc("工具 menu")), 15000)!!.click()
            assertTrue("键盘应提供手机电脑互传入口", device.wait(Until.hasObject(By.text("手机电脑互传")), 3000))
        } finally { device.pressBack(); device.executeShellCommand("ime set $previous") }
    }
}
