//! 签名轮换策略拒绝回退、伪造祖先、多签及旧平台；已验签索引按平台选择证书。
package dev.qingstudy.ime

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateSigningTest {
    private val old = UpdateSigningPolicy.LEGACY
    private val new = UpdateSigningPolicy.RELEASE
    private val other = "a".repeat(64)

    @Test fun acceptsSameSignerAndPinnedForwardRotation() {
        assertTrue(UpdateSigningPolicy.accepts(setOf(new), setOf(new), listOf(old, new), new, 35))
        assertTrue(UpdateSigningPolicy.accepts(setOf(old), setOf(old), listOf(old), old, 26))
        assertTrue(UpdateSigningPolicy.accepts(setOf(old), setOf(new), listOf(old, new), new, 33))
        assertTrue(UpdateSigningPolicy.mayDownload(setOf(old), new, 35))
    }

    @Test fun rejectsRollbackUnrelatedSignerMissingLineageAndMultipleSigners() {
        assertFalse(UpdateSigningPolicy.accepts(setOf(new), setOf(old), listOf(old), old, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(old), setOf(new), listOf(new), new, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(old), setOf(other), listOf(old, other), other, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(other), setOf(new), listOf(other, new), new, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(old), setOf(new, old), listOf(old, new), new, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(old), setOf(new), listOf(old, new), old, 35))
        assertFalse(UpdateSigningPolicy.accepts(setOf(old), setOf(new), listOf(old, new), new, 32))
        assertFalse(UpdateSigningPolicy.mayDownload(setOf(new), old, 35))
        assertFalse(UpdateSigningPolicy.mayDownload(setOf(old), other, 35))
        assertFalse(UpdateSigningPolicy.mayDownload(setOf(old), new, 32))
    }

    @Test fun platformCertificateSelectionKeepsLegacyDevicesUpgradable() {
        val release = UpdateRelease(38, "test", "beta", "arm64-v8a", 26, "", 1, other, new, "", old)
        for (sdk in 26..32) assertEquals(old, release.certificateFor(sdk))
        for (sdk in 33..36) assertEquals(new, release.certificateFor(sdk))
        assertEquals(new, release.copy(legacyCertificate = null).certificateFor(26))
    }
}
