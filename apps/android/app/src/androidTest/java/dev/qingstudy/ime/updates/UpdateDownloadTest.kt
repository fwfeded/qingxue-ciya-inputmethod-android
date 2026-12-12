//! 下载失败/取消/换网不会保留半包，也不接触个人数据。
package dev.qingstudy.ime

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

class UpdateDownloadTest {
    private val bytes = ByteArray(200000) { (it % 233).toByte() }
    private val release = UpdateRelease(37, "test", "beta", "x86_64", 26, "https://github.com/fwfeded/qingxue-ciya-inputmethod-android/releases/download/v1/app.apk",
        bytes.size.toLong(), MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }, "b".repeat(64), "")
    private val file get() = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "download-test.partial")

    /** 发布后显式运行。走手机实际的 HTTPS 跳转及校验逻辑，不启动安装器，不覆盖更新缓存。 */
    @Suppress("DEPRECATION")
    @Test fun publishedBetaDownloadsAndVerifiesOnDevice() {
        val args = InstrumentationRegistry.getArguments()
        val target = args.getString("published_beta_code")?.toLong()
        org.junit.Assume.assumeTrue(target != null && args.getString("verify_beta_download") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sdk = android.os.Build.VERSION.SDK_INT
        val flags = if (sdk >= 28) android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
            else android.content.pm.PackageManager.GET_SIGNATURES
        val key = context.assets.open("updates/public-key.txt").bufferedReader().use { it.readText().trim() }
        val client = UpdateTransport()
        val cancelled = AtomicBoolean(false)
        val releases = UpdateIndex.verified(client.index(cancelled), key)
        for (abi in listOf("arm64-v8a", "x86_64")) {
            val update = requireNotNull(UpdateIndex.choose(releases, "beta", requireNotNull(target) - 1, listOf(abi), sdk))
            assertEquals(target, update.code)
            assertEquals("beta", update.channel)
            val staged = File.createTempFile("published-", ".apk", context.cacheDir)
            try {
                client.read(update.url, cancelled) { stream ->
                    UpdateDownload.copy(stream, staged, update, cancelled, { true }) { }
                }
                val info = requireNotNull(context.packageManager.getPackageArchiveInfo(staged.absolutePath, flags))
                assertEquals(context.packageName, info.packageName)
                assertEquals(update.code, UpdateApkVerifier.code(info))
                assertEquals(setOf(update.certificateFor(sdk)), UpdateApkVerifier.certificates(info))
                java.util.zip.ZipFile(staged).use { archive ->
                    assertNotNull(archive.getEntry("lib/$abi/libqingjian_android.so"))
                }
            } finally {
                staged.delete()
            }
        }
    }

    @Test fun copyValidAndRejectCorruptOrTruncated() {
        try {
            UpdateDownload.copy(bytes.inputStream(), file, release, AtomicBoolean(false), { true }) { }
            assertArrayEquals(bytes, file.readBytes())
            for (bad in listOf(bytes.copyOf(bytes.size - 10), bytes.copyOf().also { it[8] = 42 }, bytes + byteArrayOf(9))) {
                assertTrue(runCatching { UpdateDownload.copy(bad.inputStream(), file, release, AtomicBoolean(false), { true }) { } }.isFailure)
                assertFalse(file.exists())
            }
        } finally { file.delete() }
    }
    @Test fun cancelAndNetworkChangeRemovePartial() {
        val cancelled = AtomicBoolean(false)
        assertTrue(runCatching { UpdateDownload.copy(bytes.inputStream(), file, release, cancelled, { true }) { cancelled.set(true) } }.isFailure)
        assertFalse(file.exists())
        var reads = 0
        assertTrue(runCatching { UpdateDownload.copy(bytes.inputStream(), file, release, AtomicBoolean(false), { reads++ == 0 }) { } }.isFailure)
        assertFalse(file.exists())
    }
    @Test fun providerRejectsOtherFilesAndWriteModes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (path in listOf("/../../files/prefs.json", "/update.apk/../private", "/private")) {
            assertTrue(runCatching { context.contentResolver.openFileDescriptor(android.net.Uri.parse("content://${context.packageName}.updates$path"), "r") }.isFailure)
        }
        assertTrue(runCatching { context.contentResolver.openFileDescriptor(android.net.Uri.parse("content://${context.packageName}.updates/update.apk"), "w") }.isFailure)
    }
}
