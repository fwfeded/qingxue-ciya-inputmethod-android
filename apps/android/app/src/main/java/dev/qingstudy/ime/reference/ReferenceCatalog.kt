//! 校验预装书目和签名的远程目录，将每个词包限于青学仓库正式发布的 HTTPS 资源。
package dev.qingstudy.ime

import org.json.JSONArray
import java.net.URI

internal object ReferenceCatalog {
    const val INDEX = "https://raw.githubusercontent.com/fwfeded/qingxue-ciya-inputmethod-android/main/updates/reference/index.json"
    private const val RELEASES = "${UpdateIndex.REPOSITORY}/releases/download/"
    private val releaseTag = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")
    private val hash = Regex("[0-9a-f]{64}")
    const val MAX_PACK_BYTES = 32L * 1024 * 1024
    const val MAX_ENTRIES = 1_000_000

    private fun matchesAsset(url: String, id: String): Boolean = runCatching {
        val uri = URI(url)
        val target = url.removePrefix(RELEASES).split('/')
        url.startsWith(RELEASES) && target.size == 2 && releaseTag.matches(target[0]) &&
            target[1] == "$id.json.gz" && uri.rawFragment == null && uri.rawQuery == null
    }.getOrDefault(false)

    fun isSourceUrl(url: String): Boolean = url == INDEX || ReferencePack.names.keys.any { matchesAsset(url, it) }

    fun validate(pack: ReferencePack) {
        require(pack.id in ReferencePack.names && pack.version.isNotBlank() && pack.version.length <= 120 &&
            pack.version.none { it.isISOControl() }) { "无效的词典或版本" }
        require(pack.bytes in 1..MAX_PACK_BYTES && pack.entries in 1..MAX_ENTRIES && hash.matches(pack.sha256)) { "无效的词包大小、词条数或校验值" }
        require(matchesAsset(pack.url, pack.id)) { "词包地址不属于青学发布仓库" }
    }

    fun parse(records: JSONArray, bundled: Boolean): List<ReferencePack> {
        require(records.length() == ReferencePack.names.size) { "词典目录不完整" }
        val packs = List(records.length()) { i ->
            val record = records.getJSONObject(i)
            val id = record.getString("id")
            val source = record.getString("url")
            val url = if (bundled && source == "packs/$id.json.gz") "${RELEASES}v0.40.0-beta/$id.json.gz" else source
            val entries = record.getLong("entries")
            require(entries in 1..MAX_ENTRIES.toLong()) { "词条数超出范围" }
            ReferencePack(id, record.getString("version"), entries.toInt(), record.getLong("bytes"),
                url, record.getString("sha256")).also(::validate)
        }
        require(packs.map { it.id }.toSet() == ReferencePack.names.keys) { "词典目录重复或缺失" }
        return packs
    }

    fun verified(bytes: ByteArray, key: String, now: Long): Signed {
        val data = UpdateIndex.verifiedPayload(bytes, key)
        require(data.getInt("schema") == 1 && data.getString("packageName") == "dev.qingstudy.ime") { "不兼容的词典目录" }
        val issued = data.getLong("issuedAt")
        val expires = data.getLong("expiresAt")
        require(issued >= 0 && issued <= now + 86400 && expires > now && expires > issued && expires - issued <= 93 * 86400) {
            "词典目录已过期或设备时间不正确"
        }
        val records = data.getJSONArray("packs")
        return Signed(issued, expires, records.toString(), parse(records, bundled = false))
    }

    data class Signed(val issued: Long, val expires: Long, val json: String, val packs: List<ReferencePack>)
}
