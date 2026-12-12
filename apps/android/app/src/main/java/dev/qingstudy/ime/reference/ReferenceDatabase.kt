//! 设置进程与输入法进程共享的本机词典。写入整部词典后一次提交，读者始终可查询完整版本。
package dev.qingstudy.ime

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import org.json.JSONArray
import java.text.Normalizer
import java.util.Locale

internal class ReferenceDatabase(context: Context, name: String = "reference-books.db") :
    SQLiteOpenHelper(context, name, null, 1) {
    init { setWriteAheadLoggingEnabled(true) }

    private val forms by lazy { ReferenceForms(context.applicationContext) }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS books (
            id TEXT PRIMARY KEY NOT NULL, name TEXT NOT NULL, version TEXT NOT NULL, entries INTEGER NOT NULL,
            bytes INTEGER NOT NULL, sha256 TEXT NOT NULL, enabled INTEGER NOT NULL, local INTEGER NOT NULL)""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS entries (
            book TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE, ordinal INTEGER NOT NULL,
            label TEXT NOT NULL, senses TEXT NOT NULL, PRIMARY KEY(book,ordinal)) WITHOUT ROWID""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS aliases (
            book TEXT NOT NULL REFERENCES books(id) ON DELETE CASCADE, word TEXT NOT NULL, ordinal INTEGER NOT NULL,
            PRIMARY KEY(book,word,ordinal)) WITHOUT ROWID""")
        db.execSQL("""CREATE TABLE IF NOT EXISTS catalog (id INTEGER PRIMARY KEY CHECK (id=1),
            issued INTEGER NOT NULL, expires INTEGER NOT NULL, packs TEXT NOT NULL)""")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
        error("无法升级本地词典数据库（$oldVersion → $newVersion）")

    private fun Cursor.book() = ReferenceInstalled(
        getString(0), getString(1), getString(2), getInt(3), getLong(4), getString(5), getInt(6) != 0, getInt(7) != 0,
    )

    fun installed(): List<ReferenceInstalled> = readableDatabase.rawQuery(
        "SELECT id,name,version,entries,bytes,sha256,enabled,local FROM books ORDER BY rowid", null,
    ).use { c -> buildList { while (c.moveToNext()) add(c.book()) } }

    fun hasEnabled(): Boolean = readableDatabase.rawQuery("SELECT 1 FROM books WHERE enabled=1 LIMIT 1", null)
        .use { it.moveToFirst() }

    fun lookup(word: String): List<ReferenceHit> = lookupPage(word, 0, 40).hits

    fun lookupPage(word: String, offset: Int, limit: Int): ReferencePage {
        require(offset >= 0 && limit in 1..100)
        val key = referenceKey(word)
        if (key.isEmpty()) return ReferencePage(emptyList(), null)
        val form = if (key.length in 2..64 && key.all { it in 'a'..'z' }) forms.find(key) else null
        // 仍以 (book,word) 定位。每部书优先查原词，无精确命中时才补回同词性的原形。
        // 发音和本地词表只认原词。精确命中排在所有回查结果之前，一起分页。
        val exact = """SELECT b.id,b.name,e.label,e.senses,0 AS derived,b.rowid AS source,e.ordinal AS seq FROM books b
            CROSS JOIN aliases a ON a.book=b.id AND a.word=?
            CROSS JOIN entries e ON e.book=a.book AND e.ordinal=a.ordinal WHERE b.enabled=1"""
        val args = mutableListOf(key)
        val fallback = if (form == null) "" else {
            args.addAll(listOf(form.lemma, key, form.part, if (form.part == "n") "noun" else "verb"))
            """ UNION ALL SELECT b.id,b.name,e.label,e.senses,1,b.rowid,e.ordinal FROM books b
                CROSS JOIN aliases a ON a.book=b.id AND a.word=?
                CROSS JOIN entries e ON e.book=a.book AND e.ordinal=a.ordinal
                WHERE b.enabled=1 AND b.local=0 AND b.id IN ('wikdict','cow','wordnet')
                AND NOT EXISTS (SELECT 1 FROM aliases own WHERE own.book=b.id AND own.word=?)
                AND substr(e.label,1,instr(e.label||' ',' ')-1) IN (?,?)"""
        }
        args.addAll(listOf((limit + 1).toString(), offset.toString()))
        return readableDatabase.rawQuery(exact + fallback + " ORDER BY derived,source,seq LIMIT ? OFFSET ?",
            args.toTypedArray()).use { c ->
            val hits = buildList {
                while (size < limit && c.moveToNext()) {
                    val senses = JSONArray(c.getString(3))
                    val derived = c.getInt(4) != 0
                    val label = if (derived) "原形 ${requireNotNull(form).lemma} · ${c.getString(2)}" else c.getString(2)
                    add(ReferenceHit(c.getString(0), c.getString(1), label,
                        List(senses.length()) { senses.getString(it) }, derived))
                }
            }
            ReferencePage(hits, if (c.moveToNext()) Math.addExact(offset, limit) else null)
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        writableDatabase.update("books", ContentValues().apply { put("enabled", if (enabled) 1 else 0) }, "id=?", arrayOf(id))
    }

    fun remove(id: String) {
        writableDatabase.delete("books", "id=?", arrayOf(id))
    }

    data class CachedCatalog(val json: String, val expires: Long)

    fun cachedCatalog(): CachedCatalog? = readableDatabase.rawQuery(
        "SELECT packs,expires FROM catalog WHERE id=1", null,
    ).use { if (it.moveToFirst()) CachedCatalog(it.getString(0), it.getLong(1)) else null }

    fun saveCatalog(issued: Long, expires: Long, packs: String) {
        write { db ->
            db.rawQuery("SELECT issued,packs FROM catalog WHERE id=1", null).use { c ->
                if (c.moveToFirst()) {
                    require(issued > c.getLong(0) || (issued == c.getLong(0) && packs == c.getString(1))) { "词典目录早于已保存版本" }
                }
            }
            db.execSQL("INSERT OR REPLACE INTO catalog(id,issued,expires,packs) VALUES(1,?,?,?)", arrayOf(issued, expires, packs))
        }
    }

    /** 行数据边解析边写入；末尾的校验或数据库错误也会一起回滚已写的行。 */
    fun replace(
        initial: ReferenceInstalled,
        allowReplacement: Boolean,
        ingest: (Writer) -> ReferenceInstalled,
    ): ReferenceInstalled = write { db ->
        val enabled = db.rawQuery("SELECT enabled FROM books WHERE id=?", arrayOf(initial.id)).use {
            if (it.moveToFirst()) {
                require(allowReplacement) { "同名词表已存在，请确认替换后重试" }
                it.getInt(0) != 0
            } else true
        }
        db.execSQL("""INSERT OR IGNORE INTO books(id,name,version,entries,bytes,sha256,enabled,local)
            VALUES(?,?,?,0,0,'',1,?)""", arrayOf(initial.id, initial.name, initial.version, if (initial.local) 1 else 0))
        db.delete("aliases", "book=?", arrayOf(initial.id))
        db.delete("entries", "book=?", arrayOf(initial.id))
        db.compileStatement("INSERT INTO entries VALUES(?,?,?,?)").use { entry ->
            db.compileStatement("INSERT INTO aliases VALUES(?,?,?)").use { alias ->
                val writer = Writer(initial.id, entry, alias)
                val result = ingest(writer).copy(enabled = enabled)
                require(writer.count > 0 && writer.count == result.entries) { "词条数量与文件不符" }
                db.execSQL("UPDATE books SET version=?,entries=?,bytes=?,sha256=? WHERE id=?",
                    arrayOf(result.version, result.entries, result.bytes, result.sha256, result.id))
                result
            }
        }
    }

    private inline fun <T> write(action: (SQLiteDatabase) -> T): T {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val result = action(db)
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    class Writer(book: String, private val entry: SQLiteStatement, private val alias: SQLiteStatement) {
        var count = 0
            private set

        init { entry.bindString(1, book); alias.bindString(1, book) }

        fun add(words: List<String>, label: String, senses: List<String>) {
            val ordinal = count.toLong()
            entry.bindLong(2, ordinal)
            entry.bindString(3, label)
            entry.bindString(4, JSONArray(senses).toString())
            entry.execute()
            alias.bindLong(3, ordinal)
            for (word in words.map(::referenceKey).distinct()) {
                require(word.isNotEmpty()) { "词头不能为空" }
                alias.bindString(2, word)
                alias.execute()
            }
            count++
        }
    }
}

internal fun referenceKey(word: String): String = Normalizer.normalize(word.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)
