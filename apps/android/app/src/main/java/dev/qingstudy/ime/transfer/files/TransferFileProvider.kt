//! 只向明确授权的宿主提供已校验附件；不导出目录，不允许写入。
package dev.qingstudy.ime

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns

class TransferFileProvider : ContentProvider() {
    override fun onCreate() = true
    private fun id(uri: Uri): String {
        require(uri.authority == context!!.packageName + ".transfer" && uri.pathSegments.size == 1 && uri.query == null)
        return uri.lastPathSegment!!.also { TransferFiles.record(context!!, it) }
    }
    override fun getType(uri: Uri) = TransferFiles.record(context!!, id(uri)).getString("mime")
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(mode == "r"); return ParcelFileDescriptor.open(TransferFiles.data(context!!, id(uri)), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): android.database.Cursor {
        val item = TransferFiles.record(context!!, id(uri))
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columns).apply { addRow(columns.map<String, Any?> {
            when (it) { OpenableColumns.DISPLAY_NAME -> item.getString("name"); OpenableColumns.SIZE -> item.getLong("size"); else -> null }
        }.toTypedArray()) }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = throw UnsupportedOperationException()
}
