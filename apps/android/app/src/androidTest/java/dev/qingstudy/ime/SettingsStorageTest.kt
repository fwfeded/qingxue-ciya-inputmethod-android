//! 在独立目录重现设置写入未完成时的读取，并验证外观与反馈并发保存互不覆盖。
package dev.qingstudy.ime

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SettingsStorageTest {
    private val target = InstrumentationRegistry.getInstrumentation().targetContext
    private val directory = Files.createTempDirectory(target.cacheDir.toPath(), "preferences").toFile()
    private val context = object : ContextWrapper(target) {
        override fun getFilesDir(): File = directory
    }
    private val pool = Executors.newFixedThreadPool(2)
    @After fun clean() {
        pool.shutdownNow()
        assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS))
        directory.listFiles()?.forEach { check(it.isFile && it.delete()) }
        check(directory.delete())
    }

    @Test fun readingWhileResetIsInFlightCannotDiscardTheNewSettings() {
        FeedbackSettings.save(context, FeedbackSettings(sound = true, volume = 100))
        val writing = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val pending = object : JSONObject() {
            override fun toString(): String {
                writing.countDown()
                check(resume.await(5, TimeUnit.SECONDS))
                return super.toString()
            }
        }.put("feedback", FeedbackSettings().toJson())
        val writer = pool.submit { Preferences.save(context, pending) }
        try {
            assertTrue(writing.await(3, TimeUnit.SECONDS))
            val started = CountDownLatch(1)
            val reader = pool.submit<FeedbackSettings> {
                started.countDown()
                FeedbackSettings.read(context)
            }
            assertTrue(started.await(3, TimeUnit.SECONDS))
            // 允许读到旧快照或等待提交，禁止读操作清除写入中的临时文件。
            try { reader.get(400, TimeUnit.MILLISECONDS) } catch (_: java.util.concurrent.TimeoutException) { }
            resume.countDown()
            writer.get(5, TimeUnit.SECONDS)
            assertTrue(reader.get(5, TimeUnit.SECONDS).volume in setOf(30, 100))
            assertEquals(FeedbackSettings(), FeedbackSettings.read(context))
        } finally { resume.countDown() }
    }

    @Test fun independentGroupsPreserveEachOtherAndUnknownKeys() {
        Preferences.save(context, JSONObject().put("future", "保留").put("learning", true))
        repeat(12) { i ->
            val appearance = KeyboardAppearance(theme = if (i % 2 == 0) "glass" else "mocha", keySize = 18 + i)
            val feedback = FeedbackSettings(sound = i % 2 == 0, volume = 50 + i)
            val start = CyclicBarrier(2)
            val a = pool.submit { start.await(3, TimeUnit.SECONDS); KeyboardAppearance.save(context, appearance) }
            val b = pool.submit { start.await(3, TimeUnit.SECONDS); FeedbackSettings.save(context, feedback) }
            a.get(5, TimeUnit.SECONDS)
            b.get(5, TimeUnit.SECONDS)
            assertEquals(appearance, KeyboardAppearance.read(context))
            assertEquals(feedback, FeedbackSettings.read(context))
            val snapshot = Preferences.read(context)
            assertTrue(snapshot.getBoolean("learning"))
            assertEquals("保留", snapshot.getString("future"))
        }
    }

    @Test fun missingOrUnavailableCredentialStorageStillHasSafeDefaults() {
        assertFalse(Preferences.read(context).has("learning"))
        val blocked = File(directory, "blocker").apply { createNewFile() }
        val unavailable = object : ContextWrapper(target) {
            override fun getFilesDir(): File = File(blocked, "unavailable")
        }
        assertEquals(0, Preferences.read(unavailable).length())
        assertEquals(FeedbackSettings(), FeedbackSettings.read(unavailable))
    }
}
