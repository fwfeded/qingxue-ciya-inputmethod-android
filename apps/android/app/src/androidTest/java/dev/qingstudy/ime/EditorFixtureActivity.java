package dev.qingstudy.ime;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

/** 独立测试包中的原生输入框；不依赖目标 APK 中的 Kotlin 运行库。 */
public class EditorFixtureActivity extends Activity {
    private LinearLayout panel;
    private final android.content.BroadcastReceiver edits = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, android.content.Intent intent) {
            EditText editor = (EditText) panel.getChildAt(intent.getIntExtra("field", 0));
            if (!editor.hasFocus()) editor.requestFocus();
            if (intent.hasExtra("source")) editor.setText(intent.getStringExtra("source"));
            if (intent.hasExtra("source64")) editor.setText(new String(android.util.Base64.decode(
                intent.getStringExtra("source64"), android.util.Base64.DEFAULT), java.nio.charset.StandardCharsets.UTF_8));
            if (intent.hasExtra("start")) editor.setSelection(intent.getIntExtra("start", 0), intent.getIntExtra("end", 0));
            if (intent.getBooleanExtra("showIme", false)) editor.post(() ->
                getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(editor, 0));
            if (intent.hasExtra("clipboardFixture")) {
                android.content.ClipData clip = android.content.ClipData.newPlainText("QA", intent.getStringExtra("clipboardFixture"));
                if (intent.getBooleanExtra("sensitive", false)) {
                    android.os.PersistableBundle flags = new android.os.PersistableBundle();
                    flags.putBoolean("android.content.extra.IS_SENSITIVE", true);
                    clip.getDescription().setExtras(flags);
                }
                getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
            }
        }
    };
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(24, 60, 24, 0);
        for (String label : new String[]{"外部文本框一", "外部文本框二", "外部密码框"}) {
            EditText editor = new EditText(this);
            editor.setContentDescription(label);
            editor.setHint(label);
            editor.setInputType(InputType.TYPE_CLASS_TEXT | (label.equals("外部密码框")
                ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
            panel.addView(editor, new LinearLayout.LayoutParams(-1, 100));
        }
        setContentView(panel);
        android.content.IntentFilter filter = new android.content.IntentFilter("dev.qingstudy.test.EDIT");
        // 跨进程操作来自 UiDevice 的 shell 广播；仅允许持有 DUMP 权限的发送者。
        int flags = android.os.Build.VERSION.SDK_INT >= 33 ? RECEIVER_EXPORTED : 0;
        registerReceiver(edits, filter, android.Manifest.permission.DUMP, null, flags);
    }
    @Override public void onDestroy() { unregisterReceiver(edits); super.onDestroy(); }
}
