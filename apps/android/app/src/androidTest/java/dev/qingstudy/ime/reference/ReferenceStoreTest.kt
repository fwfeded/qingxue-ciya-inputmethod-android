//! 检验本地导入、坏文件回滚，以及另一数据库连接在替换期间看到的词条。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ReferenceStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun importsAndReplacesOnlyOneBookRetainingItsSwitch() {
        val unique = UUID.randomUUID().toString()
        val name = "Café-$unique.tsv"
        val id = "local/$name"
        val word = "café-$unique"
        fun hits() = ReferenceBooks.lookup(context, word.uppercase()).filter { it.bookId == id }
        try {
            val original = "\uFEFF$word\t第一义\r\n  \r\n$word\t第二义\r\n"
            val book = ReferenceBooks.importTsv(context, name, original.byteInputStream(), replace = false)
            assertEquals(original.toByteArray().size.toLong(), book.bytes)
            assertEquals(2, book.entries)
            assertTrue(book.enabled && book.local)
            assertEquals(listOf("第一义", "第二义"), hits().flatMap { it.senses })
            val page = ReferenceBooks.lookupPage(context, word, limit = 1)
            assertEquals(listOf("第一义"), page.hits.single().senses)
            assertEquals(1, page.nextOffset)
            val last = ReferenceBooks.lookupPage(context, word, requireNotNull(page.nextOffset), 1)
            assertEquals(listOf("第二义"), last.hits.single().senses)
            assertEquals(null, last.nextOffset)
            assertTrue(runCatching { ReferenceBooks.importTsv(context, name, "x\t重复".byteInputStream(), replace = false) }.isFailure)
            for (bad in listOf(
                "new\t新词\ninvalid".toByteArray(), "a\tb\tc".toByteArray(), " \tvalue".toByteArray(),
                "word\t ".toByteArray(), byteArrayOf(-61, 40), "  \n".toByteArray(),
                ByteArray(8 * 1024 * 1024 + 1) { 32 },
            )) {
                assertTrue(runCatching { ReferenceBooks.importTsv(context, name, bad.inputStream()) }.isFailure)
                assertEquals(book, ReferenceBooks.installed(context).single { it.id == id })
                assertEquals(2, hits().size)
            }
            ReferenceBooks.setEnabled(context, id, false)
            assertTrue(hits().isEmpty())
            val normalized = name.replace("é", "e\u0301")
            val newer = ReferenceBooks.importTsv(context, normalized, "$word\t新的释义".byteInputStream())
            assertEquals(id, newer.id)
            assertFalse(newer.enabled)
            ReferenceBooks.setEnabled(context, id, true)
            assertEquals(listOf("新的释义"), hits().single().senses)
            assertEquals(1, ReferenceBooks.lookup(context, word.replace("é", "e\u0301")).count { it.bookId == id })
            for (unsafe in listOf("../${name}", "dir\\$name", "x\u0000.tsv", "terms.txt")) {
                assertTrue(runCatching { ReferenceBooks.importTsv(context, unsafe, "a\tb".byteInputStream()) }.isFailure)
            }
        } finally { ReferenceBooks.remove(context, id) }
        assertTrue(hits().isEmpty())
        assertTrue(ReferenceBooks.installed(context).none { it.id == id })
    }

    @Test fun separateReadersSeeOldVersionUntilCommit() {
        val name = "reference-reader-${UUID.randomUUID()}.db"
        val book = ReferenceInstalled("local/test.tsv", "test.tsv", "", 1, 1, "", true, true)
        val worker = Executors.newSingleThreadExecutor()
        val uncommitted = CountDownLatch(1)
        val commit = CountDownLatch(1)
        try {
            ReferenceDatabase(context, name).use { first ->
                ReferenceDatabase(context, name).use { second ->
                    first.replace(book, true) { it.add(listOf("词"), "", listOf("旧义")); book }
                    assertEquals(listOf("旧义"), second.lookup("词").single().senses)
                    val future = worker.submit {
                        first.replace(book, true) {
                            it.add(listOf("词"), "", listOf("新义"))
                            uncommitted.countDown()
                            check(commit.await(15, TimeUnit.SECONDS))
                            book
                        }
                    }
                    try {
                        assertTrue(uncommitted.await(10, TimeUnit.SECONDS))
                        assertEquals(listOf("旧义"), second.lookup("词").single().senses)
                    } finally { commit.countDown() }
                    future.get(10, TimeUnit.SECONDS)
                    assertEquals(listOf("新义"), second.lookup("词").single().senses)
                    first.remove(book.id)
                    assertTrue(second.lookup("词").isEmpty())
                }
            }
        } finally {
            commit.countDown()
            worker.shutdownNow()
            context.deleteDatabase(name)
        }
    }
}
