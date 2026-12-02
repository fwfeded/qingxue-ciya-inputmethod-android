//! 测试 APK 的图片宿主，实际申请 URI 权限并读取字节，产品不含此入口。
package dev.qingstudy.ime;

import android.app.Activity;
import android.os.Bundle;
import android.widget.EditText;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputContentInfo;

public class ImageFixtureActivity extends Activity {
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        EditText editor = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection base = super.onCreateInputConnection(info);
                info.contentMimeTypes = new String[]{"image/png", "image/jpeg"};
                return new InputConnectionWrapper(base, false) {
                    @Override public boolean commitContent(InputContentInfo content, int flags, Bundle opts) {
                        try {
                            content.requestPermission();
                            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
                            try (java.io.InputStream in = getContentResolver().openInputStream(content.getContentUri())) {
                                byte[] buffer = new byte[4096]; int count;
                                while ((count = in.read(buffer)) >= 0) digest.update(buffer, 0, count);
                            }
                            StringBuilder hash = new StringBuilder();
                            for (byte value : digest.digest()) hash.append(String.format("%02x", value));
                            setText("IMAGE_OK:" + hash);
                            content.releasePermission(); return true;
                        } catch (Exception error) { setText("IMAGE_ERROR:" + error.getClass().getSimpleName()); return false; }
                    }
                };
            }
        };
        editor.setContentDescription("支持图片的外部输入框"); editor.setHint("点击输入");
        editor.setPadding(24, 80, 24, 24); editor.setGravity(android.view.Gravity.TOP);
        setContentView(editor);
    }
}
