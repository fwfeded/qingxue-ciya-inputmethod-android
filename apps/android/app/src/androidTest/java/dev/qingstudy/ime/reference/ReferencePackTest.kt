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

    @Test fun inflectedEnglishUsesOnlyMatchingPartsOfSpeechAndKeepsExactEntries() = isolated { db, _ ->
        fun add(id: String, vararg rows: Triple<String, String, String>) {
            val book = ReferenceInstalled(id, id, "test", rows.size, 0, "", true, id.startsWith("local/"))
            db.replace(book, false) { writer ->
                for ((word, label, gloss) in rows) writer.add(listOf(word), label, listOf(gloss))
                book
            }
        }
        add("cow", Triple("microscope", "n · instrument", "显微镜"), Triple("microscope", "v · wrong", "错误词性"),
            Triple("axis", "n", "轴"), Triple("news", "n", "新闻"))
        add("wordnet", Triple("microscope", "n", "a scientific instrument"))
        add("cmudict", Triple("microscope", "美式发音", "SINGULAR ONLY"))
        add("wikdict", Triple("abbreviate", "verb · shorten", "缩写"),
            Triple("microscope", "noun", "不应覆盖"), Triple("microscopes", "noun", "精确复数"))
        add("local/test", Triple("microscope", "", "本地只查原词"))
        val hits = db.lookup(" MICROSCOPES ")
        assertEquals(listOf("精确复数", "显微镜", "a scientific instrument"), hits.flatMap { it.senses })
        assertTrue(hits.first().label == "noun")
        assertTrue(hits.last().label.contains("microscope"))
        assertEquals("精确复数", CandidateReferences.shortTranslation(hits, true))
        assertEquals(hits, (0..2).flatMap { db.lookupPage("microscopes", it, 1).hits })
        assertEquals(listOf("缩写"), db.lookup("abbreviates").flatMap { it.senses })
        assertTrue(db.lookup("axes").isEmpty())
        assertEquals(listOf("新闻"), db.lookup("news").flatMap { it.senses })
        db.setEnabled("wikdict", false)
        assertEquals("显微镜", CandidateReferences.shortTranslation(db.lookup("microscopes"), true))
        db.setEnabled("cow", false)
        assertEquals(listOf("wordnet"), db.lookup("microscopes").map { it.bookId })
        assertEquals(null, CandidateReferences.shortTranslation(db.lookup("microscopes"), true))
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
            assertTrue("加数" in senses("wikdict", "addends"))
            assertTrue(db.lookup("addends").any { it.bookId == "wikdict" && it.label.contains("原形 addend") })
            assertTrue(senses("wordnet", "abdomens").isNotEmpty())
            assertTrue(senses("cow", "water").isNotEmpty())
            assertEquals(listOf("R EH1 D", "R IY1 D"), senses("cmudict", "read"))
            if (InstrumentationRegistry.getArguments().getString("measureForms") == "true") {
                measureFormCoverage(db)
            }
        }
    }

    // 只回放随包公开词表。记录命中数和单次数据库查询耗时，不记录词条或输入历史。
    private fun measureFormCoverage(db: ReferenceDatabase) {
        val app = context
        val existing = app.assets.open("engine/glossary-zh.tsv").bufferedReader().useLines { lines ->
            lines.filterNot { it.startsWith("#") }.map { it.substringBefore('\t') }.toHashSet()
        }
        val forms = ReferenceForms(app)
        val durations = mutableListOf<Long>()
        var fromLemma = 0
        var previous = 0
        var added = 0
        app.assets.open("reference/inflections.tsv").bufferedReader().useLines { lines ->
            for (line in lines) {
                val (word, lemma, pos) = line.split('\t')
                assertEquals(word, ReferenceForm(lemma, pos), forms.find(word))
                val start = System.nanoTime()
                val hits = db.lookup(word)
                durations += System.nanoTime() - start
                if (hits.any { it.fromLemma }) fromLemma++
                val exact = hits.filterNot { it.fromLemma }
                if (word in existing || CandidateReferences.shortTranslation(exact, true) != null) {
                    previous++
                } else if (CandidateReferences.shortTranslation(hits, true) != null) added++
            }
        }
        durations.sort()
        assertTrue(durations.isNotEmpty() && fromLemma >= added && added > 0)
        val stats = org.json.JSONObject().put("forms", durations.size).put("withLemma", fromLemma)
            .put("existingShortOrBuiltin", previous).put("addedShort", added)
            .put("p50Us", durations[durations.size / 2] / 1000)
            .put("p95Us", durations[durations.size * 95 / 100] / 1000)
        File(app.getExternalFilesDir(null), "form-coverage.json").writeText(stats.toString())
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
