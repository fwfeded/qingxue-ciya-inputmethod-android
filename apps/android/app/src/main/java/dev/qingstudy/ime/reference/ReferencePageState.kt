//! 持有旋转期间的词典任务。文件选择器、下载与查词均在后台读取数据。
package dev.qingstudy.ime

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import java.text.Normalizer
import java.util.concurrent.Executors

internal class ReferencePageState(private val app: Context) {
    var packs = emptyList<ReferencePack>()
        private set
    var books = emptyList<ReferenceInstalled>()
        private set
    var busy = false
        private set
    var status = ""
    var replace: Pair<Uri, String>? = null
    var onLibrary: (() -> Unit)? = null
    var onLookup: (() -> Unit)? = null
    var word = "灌溉"
    var hits = emptyList<ReferenceHit>()
        private set
    var lookupStatus = ""
        private set
    var offset = 0
        private set
    var nextOffset: Int? = null
        private set
    @Volatile private var queryNumber = 0L

    private val main = Handler(Looper.getMainLooper())
    private data class Outcome(val message: String, val replacement: Pair<Uri, String>? = null)

    fun load(message: String = "") = perform("正在读取词典…") { Outcome(message) }

    fun install(pack: ReferencePack) = perform("正在下载并校验「${pack.name}」…") {
        val book = ReferenceBooks.install(app, pack)
        Outcome("「${book.name}」已安装。")
    }

    fun checkUpdates() = perform("正在检查词典更新…") {
        val current = ReferenceBooks.checkUpdates(app)
        val saved = ReferenceBooks.installed(app).associateBy { it.id }
        val count = current.count { pack -> saved[pack.id]?.let { it.sha256 != pack.sha256 } == true }
        Outcome(if (count > 0) "有 ${count} 部词典可更新。" else "已检查目录，所有已安装词典均为当前版本。")
    }

    fun toggle(book: ReferenceInstalled) = perform("正在更改词典状态…") {
        ReferenceBooks.setEnabled(app, book.id, !book.enabled)
        Outcome("已${if (book.enabled) "停用" else "启用"}「${book.name}」。")
    }

    fun remove(book: ReferenceInstalled) = perform("正在移除「${book.name}」…") {
        ReferenceBooks.remove(app, book.id)
        Outcome("已移除「${book.name}」。")
    }

    fun importFile(uri: Uri, confirmedName: String? = null) = perform("正在读取词表…") {
        val name = confirmedName ?: documentName(uri)
        require(name.endsWith(".tsv", ignoreCase = true)) { "请选择 .tsv 文件。" }
        if (confirmedName == null && ReferenceBooks.installed(app).any { it.id == "local/$name" }) {
            Outcome("", uri to name)
        } else {
            val book = requireNotNull(app.contentResolver.openInputStream(uri)) { "无法读取所选文件。" }.use {
                ReferenceBooks.importTsv(app, name, it, replace = confirmedName != null)
            }
            Outcome("已导入「${book.name}」，共 ${book.entries} 条。")
        }
    }

    private fun documentName(uri: Uri): String {
        val declaredName = if (uri.scheme == "content") {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } else null
        val name = declaredName?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/')
        require(!name.isNullOrBlank()) { "所选文件缺少文件名。" }
        return Normalizer.normalize(name, Normalizer.Form.NFC)
    }

    fun saveExample(uri: Uri) = perform("正在保存示例…") {
        app.assets.open("reference/example.tsv").use { sample ->
            requireNotNull(app.contentResolver.openOutputStream(uri, "wt")) { "无法写入所选位置。" }.use { sample.copyTo(it) }
        }
        Outcome("已保存 TSV 示例。")
    }

    private fun perform(progress: String, work: () -> Outcome) {
        if (busy) return
        busy = true
        status = progress
        onLibrary?.invoke()
        operations.execute {
            val result = runCatching(work)
            val catalog = runCatching { ReferenceBooks.catalog(app) }
            val installed = runCatching { ReferenceBooks.installed(app) }
            main.post {
                val messages = mutableListOf<String>()
                result.onSuccess {
                    messages.add(it.message)
                    if (it.replacement != null) replace = it.replacement
                }.onFailure { messages.add("操作失败：${it.localizedMessage ?: "无法完成操作"}") }
                catalog.onSuccess { packs = it }.onFailure { messages.add("无法读取下载目录：${it.localizedMessage}") }
                installed.onSuccess { books = it }.onFailure { messages.add("无法读取已安装词典：${it.localizedMessage}") }
                busy = false
                status = messages.filter(String::isNotEmpty).joinToString("\n")
                onLibrary?.invoke()
                lookup(word)
            }
        }
    }

    fun lookup(term: String, start: Int = 0) {
        word = term.trim()
        val search = word
        val sequence = ++queryNumber
        hits = emptyList()
        offset = start
        nextOffset = null
        lookupStatus = when {
            search.isEmpty() -> ""
            books.isEmpty() -> "下载或导入词典后即可试查。"
            books.none { it.enabled } -> "在「我的词典」启用一本词典即可试查。"
            else -> "正在查本地词典…"
        }
        onLookup?.invoke()
        if (search.isEmpty() || books.none { it.enabled }) return
        searches.execute {
            if (sequence != queryNumber) return@execute
            val found = runCatching { ReferenceBooks.lookupPage(app, search, start, PAGE_SIZE) }
            main.post {
                if (sequence != queryNumber) return@post
                val page = found.getOrNull()
                hits = page?.hits.orEmpty()
                nextOffset = page?.nextOffset
                lookupStatus = when {
                    found.isFailure -> "词典暂时无法读取。"
                    hits.isEmpty() -> "已启用的词典没有「$search」这个词头。"
                    else -> ""
                }
                onLookup?.invoke()
            }
        }
    }

    companion object {
        const val PAGE_SIZE = 30
        private val operations = Executors.newSingleThreadExecutor()
        private val searches = Executors.newSingleThreadExecutor()
    }
}
