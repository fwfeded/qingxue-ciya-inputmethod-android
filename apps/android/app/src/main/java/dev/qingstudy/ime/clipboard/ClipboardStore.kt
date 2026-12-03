//! 本机剪贴历史和显式保存的简码。历史淘汰和快捷内容相互独立。
package dev.qingstudy.ime

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal data class ClipEntry(val id: Long, val text: String)
internal data class ClipShortcut(val code: String, val title: String, val count: Int)

internal class ClipboardStore private constructor(context: Context) :
    SQLiteOpenHelper(context, "local-clipboard.db", null, 1) {
    companion object {
        private var instance: ClipboardStore? = null
        @Synchronized fun get(context: Context): ClipboardStore =
            instance ?: ClipboardStore(context.applicationContext).also { instance = it }
        fun opensHistory(code: String) = code == "jtb" || code == "jiantieban"
        const val MAX_TEXT = 8192
        const val MAX_GROUP = 32768
    }
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE recent(id INTEGER PRIMARY KEY AUTOINCREMENT, body TEXT NOT NULL UNIQUE)")
        db.execSQL("CREATE TABLE shortcut(code TEXT PRIMARY KEY, title TEXT NOT NULL, parts INTEGER NOT NULL, body TEXT NOT NULL)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    private var cached: Map<String, ClipShortcut>? = null
    fun shortcuts(): Map<String, ClipShortcut> = cached ?: readableDatabase.rawQuery(
        "SELECT code,title,parts FROM shortcut ORDER BY rowid DESC", null).use { cursor ->
        buildMap { while (cursor.moveToNext()) put(cursor.getString(0), ClipShortcut(cursor.getString(0), cursor.getString(1), cursor.getInt(2))) }
    }.also { cached = it }
    fun history(): List<ClipEntry> = readableDatabase.rawQuery("SELECT id,body FROM recent ORDER BY id DESC", null).use { c ->
        buildList { while (c.moveToNext()) add(ClipEntry(c.getLong(0), c.getString(1))) }
    }
    fun record(text: String) {
        if (text.length !in 1..MAX_TEXT || text.isBlank()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR REPLACE INTO recent(body) VALUES(?)", arrayOf(text))
            db.execSQL("DELETE FROM recent WHERE id NOT IN (SELECT id FROM recent ORDER BY id DESC LIMIT 20)")
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
    fun remove(id: Long) { writableDatabase.delete("recent", "id=?", arrayOf(id.toString())) }
    fun remove(code: String) { writableDatabase.delete("shortcut", "code=?", arrayOf(code)); cached = null }
    fun body(code: String): String? = readableDatabase.rawQuery("SELECT body FROM shortcut WHERE code=?", arrayOf(code)).use {
        if (it.moveToFirst()) it.getString(0) else null
    }
    fun save(code: String, title: String, parts: List<String>): String? {
        if (!code.matches(Regex("[a-z]{1,32}")) || opensHistory(code)) return "请使用 1 至 32 个小写字母，并避开剪贴栏入口"
        if (title.isBlank() || title.length > 32) return "名称须为 1 至 32 个字符"
        val joined = parts.joinToString("\n")
        if (parts.isEmpty() || joined.isBlank() || joined.length > MAX_GROUP) return "内容为空或超出 32768 个字符"
        if (shortcuts().containsKey(code)) return "这个简码已在使用，请换一个"
        if (shortcuts().size >= 128) return "已保存 128 个简码，请先移除不用的项目"
        val values = ContentValues().apply { put("code", code); put("title", title); put("parts", parts.size); put("body", joined) }
        if (writableDatabase.insertWithOnConflict("shortcut", null, values, SQLiteDatabase.CONFLICT_IGNORE) < 0) return "简码未保存，请换一个后重试"
        cached = null
        return null
    }
}

