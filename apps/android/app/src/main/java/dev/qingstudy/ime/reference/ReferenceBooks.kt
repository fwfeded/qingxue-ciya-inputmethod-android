//! 供设置页和输入法后台调用的释义词典入口。网络只用于用户指定的目录刷新和词包安装。
package dev.qingstudy.ime

import android.content.Context
import org.json.JSONArray
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

object ReferenceBooks {
    private var database: ReferenceDatabase? = null
    private val transport by lazy { UpdateTransport() }

    @Synchronized private fun db(context: Context): ReferenceDatabase =
        database ?: ReferenceDatabase(context.applicationContext).also { database = it }

    internal fun currentCatalog(context: Context, database: ReferenceDatabase, forInstall: Boolean): List<ReferencePack> {
        val cached = database.cachedCatalog()
        if (cached != null) {
            require(!forInstall || cached.expires > System.currentTimeMillis() / 1000) { "词典目录已过期，请先检查更新" }
            return ReferenceCatalog.parse(JSONArray(cached.json), bundled = false)
        }
        val json = context.assets.open("reference/catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        return ReferenceCatalog.parse(JSONArray(json), bundled = true)
    }

    fun catalog(context: Context): List<ReferencePack> = currentCatalog(context, db(context), forInstall = false)

    internal fun requireCurrent(context: Context, database: ReferenceDatabase, pack: ReferencePack) {
        require(pack in currentCatalog(context, database, forInstall = true)) { "词典目录已更新，请重新选择下载" }
    }

    fun checkUpdates(context: Context): List<ReferencePack> = checkUpdates(context, db(context))

    internal fun checkUpdates(context: Context, database: ReferenceDatabase): List<ReferencePack> {
        val key = context.assets.open("updates/public-key.txt").bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
        lateinit var signed: ReferenceCatalog.Signed
        transport.readReference(ReferenceCatalog.INDEX) { stream ->
            val bytes = ReferenceInput.Limited(stream, UpdateIndex.MAX_INDEX.toLong(), "词典目录过大").readBytes()
            signed = ReferenceCatalog.verified(bytes, key, System.currentTimeMillis() / 1000)
        }
        database.saveCatalog(signed.issued, signed.expires, signed.json)
        return signed.packs
    }

    fun installed(context: Context): List<ReferenceInstalled> = db(context).installed()

    fun hasEnabled(context: Context): Boolean = db(context).hasEnabled()

    fun install(context: Context, pack: ReferencePack): ReferenceInstalled = install(context, pack, db(context))

    internal fun install(context: Context, pack: ReferencePack, database: ReferenceDatabase): ReferenceInstalled {
        requireCurrent(context, database, pack)
        val file = File.createTempFile("reference-", ".json.gz", context.cacheDir)
        try {
            transport.readReference(pack.url) { stream -> stage(pack, stream, file) }
            return importPacked(database, pack, file) { requireCurrent(context, database, pack) }
        } finally {
            file.delete()
        }
    }

    /** 网络连接在建索引前已关闭，下载慢或校验失败时不会占用数据库写锁。 */
    internal fun stage(pack: ReferencePack, input: InputStream, file: File) {
        val digest = MessageDigest.getInstance("SHA-256")
        val source = ReferenceInput.Limited(input, pack.bytes, "词包超过目录声明的大小")
        file.outputStream().buffered().use { output -> DigestInputStream(source, digest).copyTo(output) }
        require(source.count == pack.bytes && ReferenceInput.hex(digest.digest()) == pack.sha256) { "词包大小或 SHA-256 校验失败" }
    }

    internal fun importPacked(db: ReferenceDatabase, pack: ReferencePack, verifiedFile: File,
        requireCurrent: () -> Unit = {}): ReferenceInstalled {
        val book = ReferenceInstalled(pack.id, pack.name, pack.version, pack.entries, pack.bytes, pack.sha256, enabled = true, local = false)
        return db.replace(book, allowReplacement = true) { writer ->
            requireCurrent()
            verifiedFile.inputStream().buffered().use { ReferenceInput.readPacked(it, writer, pack.entries) }
            book
        }
    }

    fun importTsv(context: Context, name: String, inputStream: InputStream, replace: Boolean = true): ReferenceInstalled =
        inputStream.use { input ->
            val filename = ReferenceInput.localName(name)
            val book = ReferenceInstalled("local/$filename", filename, "", 0, 0, "", enabled = true, local = true)
            db(context).replace(book, allowReplacement = replace) { writer -> ReferenceInput.readTsv(input, writer, book) }
        }

    fun setEnabled(context: Context, id: String, enabled: Boolean) = db(context).setEnabled(id, enabled)

    fun remove(context: Context, id: String) = db(context).remove(id)

    fun lookup(context: Context, word: String): List<ReferenceHit> = db(context).lookup(word)

    fun lookupPage(context: Context, word: String, offset: Int = 0, limit: Int = 40): ReferencePage =
        db(context).lookupPage(word, offset, limit)
}
