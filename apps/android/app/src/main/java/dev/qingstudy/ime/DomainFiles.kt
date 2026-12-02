// 公开领域数据放在 Direct Boot 可读目录；并发复制使用唯一临时文件。
package dev.qingstudy.ime

import android.content.Context
import java.io.File

object DomainFiles {
    fun prepare(context: Context): File {
        val app = context.createDeviceProtectedStorageContext()
        return File(EngineAssets.prepare(app), "domains")
    }
}
