//! 电脑连接码携带局域网地址、固定证书指纹与一次性邀请；不信任重定向。
package dev.qingstudy.ime

import okhttp3.HttpUrl.Companion.toHttpUrl

data class TransferEndpoint(val origin: String, val pin: String, val invite: String) {
    companion object {
        fun parse(value: String): TransferEndpoint {
            val url = value.trim().toHttpUrl()
            require(url.scheme == "https" && url.username.isEmpty() && url.password.isEmpty() && url.encodedPath == "/" && url.query == null) { "请粘贴电脑显示的完整连接码" }
            val bytes = url.host.split('.').map { it.toIntOrNull() ?: -1 }
            require(bytes.size == 4 && bytes.all { it in 0..255 } &&
                (bytes[0] == 10 || bytes[0] == 127 || (bytes[0] == 192 && bytes[1] == 168) || (bytes[0] == 172 && bytes[1] in 16..31))) { "仅支持同一局域网的 IPv4 地址" }
            val parts = url.fragment.orEmpty().split('.')
            require(parts.size == 2 && parts[0].matches(Regex("[0-9a-f]{64}")) && parts[1].matches(Regex("[A-Za-z0-9_-]{20,64}"))) { "连接码不完整，请重新复制" }
            return TransferEndpoint(url.newBuilder().fragment(null).build().toString().removeSuffix("/"), parts[0], parts[1])
        }
    }
}
