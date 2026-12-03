//! 仅在用户开启后监听系统剪贴板。持久化访问等待凭据存储解锁。
package dev.qingstudy.ime

import android.app.KeyguardManager
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.UserManager

internal class ClipboardHistory(private val context: Context, private val privateEditor: () -> Boolean,
                                private val changed: () -> Unit) {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private val prefs by lazy { context.getSharedPreferences("clipboard-history", Context.MODE_PRIVATE) }
    private var credentialReady = false
    val unlocked get() = credentialReady || context.getSystemService(UserManager::class.java).isUserUnlocked.also { credentialReady = it }
    val enabled get() = unlocked && prefs.getBoolean("enabled", false)
    private var listening = false
    private val listener = ClipboardManager.OnPrimaryClipChangedListener { readNew() }

    fun enable(value: Boolean) {
        if (!unlocked) return
        prefs.edit().putBoolean("enabled", value).putLong("after", System.currentTimeMillis()).apply()
        sync()
    }
    fun sync() {
        if (enabled && !listening) {
            manager.addPrimaryClipChangedListener(listener)
            listening = true
            readNew()
        } else if (!enabled && listening) close()
    }
    fun close() {
        if (listening) manager.removePrimaryClipChangedListener(listener)
        listening = false
    }
    private fun readNew() {
        if (!enabled) return
        try {
            val current = android.provider.Settings.Secure.getString(context.contentResolver,
                android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
            if (current?.substringBefore('/') != context.packageName) return
            val description = manager.primaryClipDescription ?: return
            val time = description.timestamp
            if (time <= prefs.getLong("after", Long.MAX_VALUE)) return
            // 分类结果更新也会再次回调。记下已观察的时间，避免删除过或敏感的条目重新出现。
            if (privateEditor() || context.getSystemService(KeyguardManager::class.java).isDeviceLocked || sensitive(description)) {
                prefs.edit().putLong("after", time).apply()
                return
            }
            val clip = manager.primaryClip ?: return
            if (clip.description.timestamp != time) return
            prefs.edit().putLong("after", time).apply()
            if (sensitive(clip.description)) return
            val store = ClipboardStore.get(context)
            for (index in minOf(clip.itemCount, 20) - 1 downTo 0) {
                val item = clip.getItemAt(index)
                val text = item.text ?: continue
                if (item.uri == null && item.intent == null && text.length <= ClipboardStore.MAX_TEXT) store.record(text.toString())
            }
            changed()
        } catch (_: SecurityException) {
            // 系统可能在读取途中切换默认输入法或收回剪贴板访问权。
        }
    }
    private fun sensitive(description: ClipDescription) =
        description.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true
}

