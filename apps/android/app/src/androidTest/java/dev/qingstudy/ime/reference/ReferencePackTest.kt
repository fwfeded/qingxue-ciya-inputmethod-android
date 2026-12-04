//! 检验压缩词包替换失败可回滚，支持在真机上从发布原件验证五部完整词典。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.GZIPOutputStream

class ReferencePackTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun isolated(check: (ReferenceDatabase, File) -> Unit) {
        val name = "reference-pack-${UUID.randomUUID()}.db"
        val file = File.createTempFile("verified-reference-", ".json.gz", context.cacheDir)
        try {
            ReferenceDatabase(context, name).use { check(it, file) }
        } finally {
            context.deleteDatabase(name)
            file.delete()
        }
    }

    @Test fun corruptTruncatedOrInvalidReplacementKeepsInstalledBook() = isolated { db, file ->
        fun compress(text: String): ByteArray = ByteArrayOutputStream().use { bytes ->
            GZIPOutputStream(bytes).use { it.write(text.toByteArray()) }
            bytes.toByteArray()
        }
        val json = """[[["学","學","学"],"xue2",["learn","study"]]]"""
        val original = compress(json)
        fun pack(bytes: ByteArray, entries: Int = 1) = ReferencePack("cedict", "original", entries,
            bytes.size.toLong(), "${UpdateIndex.REPOSITORY}/releases/download/v1/cedict.json.gz",
            ReferenceInput.hex(MessageDigest.getInstance("SHA-256").digest(bytes)))
        fun install(p: ReferencePack, bytes: ByteArray): ReferenceInstalled {
            ReferenceBooks.stage(p, bytes.inputStream(), file)
            return ReferenceBooks.importPacked(db, p, file)
        }
        val first = install(pack(original), original)
        val expected = ReferenceHit("cedict", "CC-CEDICT 汉英词典", "xue2", listOf("learn", "study"))
        fun intact() {
            assertEquals(listOf(expected), db.lookup("学"))
            assertEquals(listOf(expected), db.lookup("學"))
            assertEquals(listOf(first), db.installed())
        }
        intact()
        for (bad in listOf(original.copyOf(original.size - 1), original + 1.toByte(),
            original.clone().apply { this[0] = 0 })) {
            assertTrue(runCatching { install(pack(original), bad) }.isFailure)
            intact()
        }
        for (bad in listOf("""[[["新"],"",["new"]],[[], "", []]]""", json.dropLast(1), json + " null", """[[[1],"",["bad"]]]""")) {
            val encoded = compress(bad)
            assertTrue(runCatching { install(pack(encoded, entries = 2), encoded) }.isFailure)
            intact()
        }
        assertTrue(runCatching { install(pack(original, entries = 2), original) }.isFailure)
        intact()
        db.setEnabled("cedict", false)
        assertTrue(!install(pack(original).copy(version = "updated"), original).enabled)
        assertTrue(db.lookup("學").isEmpty())
    }

    @Test fun allFiveDistributionPacksCanBeIndexedAndLookedUpOffline() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("referencePacks") == "true")
        val source = File(requireNotNull(context.getExternalFilesDir(null)), "reference-fixtures")
        val catalog = context.assets.open("reference/catalog.json").bufferedReader().use {
            ReferenceCatalog.parse(org.json.JSONArray(it.readText()), bundled = true)
        }
        isolated { db, staged ->
            for (pack in catalog) {
                File(source, "${pack.id}.json.gz").inputStream().use { ReferenceBooks.stage(pack, it, staged) }
                val installed = ReferenceBooks.importPacked(db, pack, staged)
                assertEquals(pack.entries, installed.entries)
                assertEquals(pack.sha256, installed.sha256)
            }
            assertEquals(5, db.installed().size)
            fun senses(id: String, word: String) = db.lookup(word).filter { it.bookId == id }.flatMap { it.senses }
            assertTrue(senses("cedict", "學習").any { "study" in it })
            assertEquals(senses("cedict", "學習"), senses("cedict", "学习"))
            assertTrue(senses("wordnet", "Study").size >= 10)
            assertTrue("灌溉" in senses("wikdict", "irrigation"))
            assertTrue(senses("cow", "water").isNotEmpty())
            assertEquals(listOf("R EH1 D", "R IY1 D"), senses("cmudict", "read"))
        }
    }

    @Test fun publishedSignedCatalogAndWikDictDownload() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("publishedReference") == "true")
        isolated { db, _ ->
            val packs = ReferenceBooks.checkUpdates(context, db)
            assertEquals(ReferencePack.names.keys, packs.map { it.id }.toSet())
            val pack = packs.single { it.id == "wikdict" }
            val installed = ReferenceBooks.install(context, pack, db)
            assertEquals(pack.sha256, installed.sha256)
            assertEquals(pack.entries, installed.entries)
            assertTrue(db.lookup("irrigation").any { it.bookId == "wikdict" && "灌溉" in it.senses })
        }
    }
}
