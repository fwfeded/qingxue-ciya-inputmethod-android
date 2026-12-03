//! 使用独立表单编辑名字和简码，系统输入连接始终指向正在编辑的字段。
package dev.qingstudy.ime

import android.app.Activity
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.Toast

class ClipboardShortcutActivity : Activity() {
    private lateinit var parts: ArrayList<String>
    private lateinit var titleField: EditText
    private lateinit var codeField: EditText
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val store = ClipboardStore.get(this)
        val ids = intent.getLongArrayExtra("ids") ?: longArrayOf()
        val recent = store.history().associateBy { it.id }
        parts = state?.getStringArrayList("parts") ?: ArrayList(ids.toList().mapNotNull { recent[it]?.text })
        if (ids.isEmpty() || parts.size != ids.size || parts.sumOf { it.length } + parts.size - 1 > ClipboardStore.MAX_GROUP) {
            Toast.makeText(this, "选中内容已变化或过长，请重新选择", Toast.LENGTH_SHORT).show()
            finish(); return
        }
        val ui = SettingsUi(this)
        fun field(label: String, initial: String): EditText {
            ui.label(label)
            return EditText(this).apply {
                contentDescription = label; setSingleLine(true)
                filters = arrayOf(InputFilter.LengthFilter(32)); setTextColor(ui.palette.ink)
                setText(initial); ui.box.addView(this)
            }
        }
        titleField = field("名称", state?.getString("title") ?: "")
        codeField = field("拼音简码", state?.getString("code") ?: "").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            privateImeOptions = "dev.qingstudy.ime.literal"
        }
        ui.label("粘贴内容")
        ui.label(parts.joinToString("\n"), 15f, false)
        ui.button("保存快捷输入", true) {
            val code = codeField.text.toString().trim().lowercase(java.util.Locale.ROOT)
            val title = titleField.text.toString().trim()
            val error = store.save(code, title, parts)
            if (error == null) {
                Toast.makeText(this, "已保存，输入 " + code + " 可粘贴", Toast.LENGTH_SHORT).show()
                finish()
            } else {
                val target = if (title.isBlank()) titleField else codeField
                target.requestFocus(); target.error = error
            }
        }
        ui.show("保存快捷输入") { finish() }
    }
    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putStringArrayList("parts", parts)
        out.putString("title", titleField.text.toString())
        out.putString("code", codeField.text.toString())
    }
}

