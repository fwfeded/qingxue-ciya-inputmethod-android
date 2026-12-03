//! 文字服务连接、超时与取消；同一编辑会话可短暂保留绑定，旧请求不能关闭新的绑定。
package dev.qingstudy.ime

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.SystemClock
import org.json.JSONObject

internal class TextClient(context: Context, private val keepWarm: Boolean,
    private val result: (JSONObject) -> Unit) : AutoCloseable {
    constructor(context: Context, result: (JSONObject) -> Unit) : this(context, false, result)

    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var connection: ServiceConnection? = null
    private var remote: Messenger? = null
    private var pending: Message? = null
    private var current = 0L
    private var lastRequest = 0L
    private val timeout = Runnable { fail("整理超时，原文已保留") }
    private val idle = Runnable { close() }
    private val receiver = Messenger(Handler(Looper.getMainLooper()) { msg ->
        val id = msg.data.getLong("id")
        if (msg.what == TextService.RELEASED && id == lastRequest && current == 0L) close()
        if (msg.what == TextService.RESULT && current != 0L && current == id) {
            val answer = runCatching { JSONObject(msg.data.getString("result").orEmpty()) }
                .getOrElse { JSONObject().put("error", "结果格式错误") }
            current = 0L
            main.removeCallbacks(timeout)
            if (keepWarm && !answer.has("error")) main.postDelayed(idle, TextService.IDLE_MS) else close()
            result(answer)
        }
        true
    })

    fun run(source: String) {
        main.removeCallbacks(idle)
        main.removeCallbacks(timeout)
        current = SystemClock.elapsedRealtimeNanos()
        lastRequest = current
        pending = Message.obtain(null, TextService.RUN).apply {
            replyTo = receiver
            data = Bundle().apply { putLong("id", current); putString("source", source); putBoolean("keepWarm", keepWarm) }
        }
        main.postDelayed(timeout, 125000)
        if (connection == null) bind() else sendPending()
    }

    private fun bind() {
        val binding = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (connection !== this) return
                remote = Messenger(service)
                sendPending()
            }
            override fun onServiceDisconnected(name: ComponentName) { if (connection === this) fail("文字服务已释放，原文已保留，请重试") }
            override fun onBindingDied(name: ComponentName) { if (connection === this) fail("文字服务中断，原文已保留") }
            override fun onNullBinding(name: ComponentName) { if (connection === this) fail("无法连接文字服务") }
        }
        connection = binding
        if (!runCatching { context.bindService(Intent(context, TextService::class.java), binding, Context.BIND_AUTO_CREATE) }.getOrDefault(false)) {
            fail("无法启动文字服务")
        }
    }

    private fun sendPending() {
        val target = remote ?: return
        val message = pending ?: return
        pending = null
        try { target.send(message) } catch (_: Exception) { fail("文字服务连接中断") }
    }
    private fun fail(reason: String) {
        val report = current != 0L
        close()
        if (report) result(JSONObject().put("error", reason))
    }
    fun cancelRunning() { if (current != 0L) close() }
    override fun close() {
        val id = lastRequest
        current = 0L
        lastRequest = 0L
        pending = null
        main.removeCallbacks(timeout)
        main.removeCallbacks(idle)
        runCatching { remote?.send(Message.obtain(null, TextService.CLOSE).apply {
            replyTo = receiver
            data = Bundle().apply { putLong("id", id) }
        }) }
        remote = null
        val binding = connection
        connection = null
        if (binding != null) runCatching { context.unbindService(binding) }
    }
}
