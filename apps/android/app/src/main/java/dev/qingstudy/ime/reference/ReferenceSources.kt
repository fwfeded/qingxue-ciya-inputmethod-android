//! 目录的展示文案、上游链接与随 APK 分发的原始许可。
package dev.qingstudy.ime

internal data class ReferenceSource(
    val spine: String,
    val direction: String,
    val unit: String,
    val description: String,
    val attribution: String,
    val website: String,
    val notices: List<String>,
    val repository: String? = null
) {
    companion object {
        val books = mapOf(
            "cedict" to ReferenceSource("汉", "中文 → 英文", "条", "用简体或繁体词头查拼音和英文释义。",
                "CC BY-SA 4.0 · CC-CEDICT 社区 / MDBG", "https://www.mdbg.net/chinese/dictionary?page=cc-cedict", listOf("cedict-notice.txt")),
            "wordnet" to ReferenceSource("W", "英文 → 英文", "条", "按词性及义项查看英文解释，分辨近义词。",
                "CC BY 4.0 · Open English WordNet 团队，源自 Princeton WordNet", "https://en-word.net/downloads", listOf("LICENSE.md", "WNDB_License.txt")),
            "wikdict" to ReferenceSource("译", "英文 → 中文", "个翻译义项", "按义项查中文短译，例如 irrigation 的「灌溉」。",
                "CC BY-SA 4.0 · Karl Bartel / WikDict、DBnary 和维基词典贡献者", "https://www.wikdict.com/en-zh/", listOf("wikdict-notice.txt"),
                "https://github.com/karlb/wikdict-gen"),
            "cow" to ReferenceSource("义", "英文 → 简体中文", "组对应词义", "根据相同的词义编号，分义查看多义词的中文对应词。",
                "Chinese Open Wordnet、OEWN CC BY 4.0 和 Princeton WordNet 条款", "https://bond-lab.github.io/cow/", listOf("cow-notice.txt", "LICENSE.md", "WNDB_License.txt"),
                "https://github.com/bond-lab/cow"),
            "cmudict" to ReferenceSource("音", "英文 → 美式音标", "个词头", "查看音素和重音。read 有两种读音，1 表示主重音，2 表示次重音，0 表示非重读。",
                "BSD-2-Clause · Carnegie Mellon University", "https://www.speech.cs.cmu.edu/cgi-bin/cmudict", listOf("cmudict-notice.txt"),
                "https://github.com/cmusphinx/cmudict")
        )

        val publishers = listOf(
            Triple("牛津 Oxford", "Oxford Languages 提供数据授权。词典版本、语种及离线缓存范围取决于企业授权协议。", "https://developer.oxforddictionaries.com/faq"),
            Triple("朗文 Longman", "朗文属培生。具体书名、版本及移动端离线分发权需向培生确认。", "https://www.pearson.com/global-permission-granting.html/"),
            Triple("柯林斯 Collins", "出版社提供在线词典 API。词典版本、离线包及再分发权需另行确认。", "https://www.collinsdictionary.com/collins-api"),
            Triple("韦氏 Merriam-Webster", "官方在线辞书 API 有调用与用途限制。离线分发需另行取得授权。", "https://dictionaryapi.com/info/terms-of-service"),
            Triple("剑桥 Cambridge", "出版社提供词典数据许可，可洽询学习词典、双语版本和离线使用范围。", "https://dictionary.cambridge.org/license")
        )
    }
}
