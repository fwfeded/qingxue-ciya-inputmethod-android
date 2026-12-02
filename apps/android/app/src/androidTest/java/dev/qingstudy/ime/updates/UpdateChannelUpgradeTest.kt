//! 在仍安装着旧正式包的设备，使用本次准备发布的真实清单和 APK 检查覆盖更新。
package dev.qingstudy.ime

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

class UpdateChannelUpgradeTest {
    @Test fun installedBetaAcceptsTheStagedRelease() {
        val next = InstrumentationRegistry.getArguments().getString("staged_beta_code")?.toLongOrNull()
        assumeTrue(next != null && next > 0)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val files = File(context.getExternalFilesDir(null), "release-qualification/$next")
        val key = context.assets.open("updates/public-key.txt").bufferedReader().use { it.readText().trim() }
        val releases = UpdateIndex.verified(File(files, "index.json").readBytes(), key)
        val current = UpdateApkVerifier.code(UpdateApkVerifier.installed(context))
        val abis = Build.SUPPORTED_ABIS.toList()
        val beta = requireNotNull(UpdateIndex.choose(releases, "beta", current, abis, Build.VERSION.SDK_INT))
        assertEquals(next, beta.code)
        assertEquals("beta", beta.channel)
        assertNull(UpdateIndex.choose(releases.filter { it.code == next }, "stable", current, abis, Build.VERSION.SDK_INT))
        UpdateApkVerifier.verify(context, File(files, "candidate.apk"), beta)
    }
}
