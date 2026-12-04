//! 已确认的六套主题令牌；Catppuccin / Nord 的来源及 MIT 许可随 APK 分发。
package dev.qingstudy.ime

internal object KeyboardThemes {
    val names = linkedMapOf("qing" to "青学 · 雾白", "latte" to "Latte · 奶霜", "frappe" to "Frappé · 烟蓝",
        "macchiato" to "Macchiato · 暮色", "mocha" to "Mocha · 夜紫", "nord" to "Nord · 极地").apply { KeyboardMaterial.entries.forEach { put(it.id, it.title) } }
    // 顺序：背景、键帽、功能键、高亮底、正文、次要文字、高亮前景、按下态。
    private val tokens = mapOf(
        "qing" to "E9EDE8 FDFEFB DCE3DB D2E7D7 263A30 52665A 21573C BAD6C1",
        "latte" to "DCE0E8 EFF1F5 CCD0DA 8839EF 4C4F69 5C5F77 EFF1F5 BCC0CC",
        "frappe" to "232634 303446 414559 CA9EE6 C6D0F5 B5BFE2 232634 51576D",
        "macchiato" to "181926 24273A 363A4F C6A0F6 CAD3F5 B8C0E0 181926 494D64",
        "mocha" to "11111B 1E1E2E 313244 CBA6F7 CDD6F4 BAC2DE 11111B 45475A",
        "nord" to "2E3440 3B4252 434C5E 88C0D0 ECEFF4 D8DEE9 2E3440 4C566A",
        "glass" to "DAEBE6 EFF8F3 BFD9D0 14605C 183B37 45655B FFFFFF 98B8AD",
        "celadon" to "E5EFED F6FAF6 CBDDDA 3E666B 254448 4F686B FFFFFF A7C1BE",
        "pearl" to "F0E8E3 FFF9F1 E4D6D0 71566A 443741 6D5B64 FFFFFF C6B4B9",
        "lacquer" to "262724 32342F 424137 DAC088 F3EFDC C1BDA9 2F2A1F 605C4C",
        "carmine" to "EDDDE0 FFF3F1 E5CACD 88465A 4C2733 73505A FFFFFF C496A0",
        "cobalt" to "E0E8F1 FCFCF9 CDD9E7 315782 213956 49617B FFFFFF 9CB3CE",
        "dark" to "202B26 34433A 435447 446E56 E4ECE5 ACBAB0 E4ECE5 51705E"
    )
    fun valid(id: String) = id == "light" || tokens.containsKey(id)
    fun colors(id: String) = tokens.getValue(if (id == "light") "qing" else id).split(' ').map { android.graphics.Color.parseColor("#$it") }
    fun name(id: String) = names[id] ?: if (id == "dark") "墨绿夜间（原设置）" else names.getValue("qing")
}
