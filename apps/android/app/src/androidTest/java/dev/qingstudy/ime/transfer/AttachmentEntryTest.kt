//! 验证已批准的文件入口在真实设置页可达，旧版本应失败。
package dev.qingstudy.ime

import android.content.Intent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentEntryTest {
    @Test fun fileEntryReachableFromDevicePage() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(inst)
        inst.targetContext.startActivity(Intent(inst.targetContext, TransferActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        assertTrue("设备页应提供图片与文件收发入口", device.wait(Until.hasObject(By.text("图片与文件")), 5000))
        device.pressHome()
    }
}
