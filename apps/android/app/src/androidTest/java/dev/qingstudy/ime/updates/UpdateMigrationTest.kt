//! 使用真实旧/新 APK 解析签名链，并在迁移后的非调试应用中检查原模型和数据可读。
package dev.qingstudy.ime

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateMigrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    @Suppress("DEPRECATION")
    private fun archive(name: String): PackageInfo = context.packageManager.getPackageArchiveInfo(
        File(context.getExternalFilesDir(null), name).path, PackageManager.GET_SIGNING_CERTIFICATES)!!

    @Test fun actualApkLineagePermitsOnlyForwardMigration() {
        val old = archive("migration-old.apk")
        val next = archive("updates-fixture.apk")
        val naked = archive("migration-no-lineage.apk")
        val expected = UpdateSigningPolicy.RELEASE
        assertEquals(setOf(UpdateSigningPolicy.LEGACY), UpdateApkVerifier.certificates(old))
        assertEquals(listOf(UpdateSigningPolicy.LEGACY, expected), UpdateApkVerifier.history(next))
        assertTrue(UpdateSigningPolicy.accepts(UpdateApkVerifier.certificates(old), UpdateApkVerifier.certificates(next), UpdateApkVerifier.history(next), expected, 35))
        assertEquals(setOf(expected), UpdateApkVerifier.certificates(naked))
        assertFalse(UpdateSigningPolicy.accepts(UpdateApkVerifier.certificates(old), UpdateApkVerifier.certificates(naked), UpdateApkVerifier.history(naked), expected, 35))
        assertFalse(UpdateSigningPolicy.accepts(UpdateApkVerifier.certificates(next), UpdateApkVerifier.certificates(old), UpdateApkVerifier.history(old), UpdateSigningPolicy.LEGACY, 35))
    }

    @Test fun migratedReleaseRetainsUsableModelsSettingsAndDictionaries() {
        val installed = UpdateApkVerifier.installed(context)
        assertEquals(0, installed.applicationInfo!!.flags and ApplicationInfo.FLAG_DEBUGGABLE)
        assertEquals(setOf(UpdateSigningPolicy.RELEASE), UpdateApkVerifier.certificates(installed))
        assertEquals(listOf(UpdateSigningPolicy.LEGACY, UpdateSigningPolicy.RELEASE), UpdateApkVerifier.history(installed))
        assertTrue("原语音包应直接可用", VoiceModels.isReady(context))
        assertTrue("原文字包应直接可用", TextModels.ready(context))
        val settings = File(context.filesDir, "settings.json")
        assertTrue("保留非空用户设置", JSONObject(settings.readText()).length() > 0)
        val dictionaries = JSONArray(DictionaryFiles.manage(context, "list"))
        assertTrue("本迁移夹具必须带有用户词库", dictionaries.length() > 0)
        assertTrue("保留学习文件", File(context.filesDir, "learning").walkTopDown().any { it.isFile && it.extension == "tsv" && it.length() > 0 })
    }
}
