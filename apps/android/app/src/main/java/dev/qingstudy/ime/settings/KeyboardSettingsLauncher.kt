//! 键盘打开设置使用独立临时页面任务，返回原输入应用，不复用后台的设置栈。
package dev.qingstudy.ime

import android.content.Context
import android.content.Intent

object KeyboardSettingsLauncher {
    fun open(context: Context, intent: Intent) {
        // NEW_TASK 满足 Service 启动要求；独立 document 避免合入应用首页任务。
        // 不清除用户后台页面；临时任务不占最近任务列表，返回后由系统移除。
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or
            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
    }
}
