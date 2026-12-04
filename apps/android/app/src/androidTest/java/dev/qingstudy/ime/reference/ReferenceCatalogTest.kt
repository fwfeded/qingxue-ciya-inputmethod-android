//! 验证词典目录签名、时效和发布地址，并防止词包地址被 APK 更新入口接受。
package dev.qingstudy.ime

import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID

class ReferenceCatalogTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val key get() = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP)

    private fun data(): JSONObject {
        val packs = context.assets.open("reference/catalog.json").bufferedReader().use { JSONArray(it.readText()) }
        for (i in 0 until packs.length()) {
            val item = packs.getJSONObject(i)
            item.put("url", "${UpdateIndex.REPOSITORY}/releases/download/v0.40.0-beta/${item.getString("id")}.json.gz")
        }
        return JSONObject().put("schema", 1).put("packageName", "dev.qingstudy.ime")
            .put("issuedAt", 1000).put("expiresAt", 90000).put("packs", packs)
    }

    private fun envelope(data: JSONObject): JSONObject {
        val bytes = data.toString().toByteArray()
        val signature = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(bytes); sign() }
        return JSONObject().put("payload", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("signature", Base64.encodeToString(signature, Base64.NO_WRAP))
    }

    @Test fun authenticatedBoundedCatalogAndSeparateApkPolicy() {
        fun verify(envelope: JSONObject, now: Long = 2000) = ReferenceCatalog.verified(envelope.toString().toByteArray(), key, now)
        val good = envelope(data())
        val verified = verify(good)
        assertEquals(5, verified.packs.size)
        assertTrue(verified.packs.all { ReferenceCatalog.isSourceUrl(it.url) && !UpdateIndex.packageUrl(it.url) })
        assertTrue(runCatching { UpdateIndex.verified(good.toString().toByteArray(), key, 2000) }.isFailure)
        val first = verified.packs.first().url
        assertFalse(ReferenceCatalog.isSourceUrl(first.replace(".json.gz", ".apk")))
        assertFalse(ReferenceCatalog.isSourceUrl(UpdateIndex.URL))
        assertTrue(runCatching { verify(good, 90000) }.isFailure)
        val tampered = envelope(data())
        tampered.put("payload", Base64.encodeToString(data().put("issuedAt", 1250).toString().toByteArray(), Base64.NO_WRAP))
        assertTrue(runCatching { verify(tampered) }.isFailure)
        for (bad in listOf(
            first.replace("https:", "http:"), first.replace("github.com", "github.com.example"), first + "?x=1",
            first.replace("v0.40.0-beta", "%2e%2e"), first.replace("fwfeded", "another-user"),
            "packs/cedict.json.gz", first.replace("cedict", "cow"),
        )) {
            val payload = data()
            payload.getJSONArray("packs").getJSONObject(0).put("url", bad)
            assertTrue(runCatching { verify(envelope(payload)) }.isFailure)
        }
        for (field in listOf("entries", "bytes", "sha256", "id")) {
            val payload = data()
            payload.getJSONArray("packs").getJSONObject(0).put(field, 0)
            assertTrue(runCatching { verify(envelope(payload)) }.isFailure)
        }
    }

    @Test fun expiredCachedCatalogRemainsVisibleAndPreventsAccidentalDowngrade() {
        val name = "reference-catalog-${UUID.randomUUID()}.db"
        try {
            ReferenceDatabase(context, name).use { db ->
                val old = ReferenceBooks.currentCatalog(context, db, false).first()
                ReferenceBooks.requireCurrent(context, db, old)
                val payload = data()
                payload.getJSONArray("packs").getJSONObject(0).put("version", "updated").put("sha256", "a".repeat(64))
                val newer = ReferenceCatalog.verified(envelope(payload).toString().toByteArray(), key, 2000)
                db.saveCatalog(newer.issued, newer.expires, newer.json)
                assertEquals(newer.packs, ReferenceBooks.currentCatalog(context, db, false))
                assertTrue(runCatching { ReferenceBooks.requireCurrent(context, db, old) }.isFailure)
                assertTrue(runCatching { ReferenceBooks.requireCurrent(context, db, newer.packs.first()) }.isFailure)
                assertTrue(runCatching { db.saveCatalog(newer.issued - 1, newer.expires, "[]") }.isFailure)
                assertEquals(newer.json, db.cachedCatalog()?.json)
                val now = System.currentTimeMillis() / 1000
                db.saveCatalog(now, now + 86400, newer.json)
                ReferenceBooks.requireCurrent(context, db, newer.packs.first())
                assertTrue(runCatching { ReferenceBooks.requireCurrent(context, db, old) }.isFailure)
            }
        } finally { context.deleteDatabase(name) }
    }
}
