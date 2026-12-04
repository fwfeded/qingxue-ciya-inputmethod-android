//! 可下载词包的压缩文件元数据和对应的词典书名。
package dev.qingstudy.ime

data class ReferencePack(
    val id: String,
    val version: String,
    val entries: Int,
    val bytes: Long,
    val url: String,
    val sha256: String,
) {
    val name: String get() = names.getValue(id)

    internal companion object {
        val names = mapOf(
            "cedict" to "CC-CEDICT 汉英词典",
            "wordnet" to "Open English WordNet",
            "wikdict" to "WikDict 英汉词典",
            "cow" to "Chinese Open Wordnet 词义对照",
            "cmudict" to "CMUdict 美式发音词典",
        )
    }
}
