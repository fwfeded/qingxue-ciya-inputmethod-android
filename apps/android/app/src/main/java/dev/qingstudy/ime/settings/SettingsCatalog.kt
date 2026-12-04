//! 首页分类与可搜索的子页共用现有导航目的地，短摘要与搜索别名单独维护。
package dev.qingstudy.ime

internal class SettingsCatalog(voiceReady: Boolean, habitState: String) {
    data class Entry(val route: String, val title: String, val summary: String, val icon: Int, val keywords: String = "") {
        fun matches(query: String) = listOf(title, summary, keywords).any { it.contains(query, ignoreCase = true) }
    }

    data class Group(val title: String, val entries: List<Entry>, val shortcuts: List<Entry> = emptyList()) {
        fun results(query: String): List<Entry> {
            if (query.isEmpty()) return entries
            val categories = if (title.contains(query, true)) entries else entries.filter { it.matches(query) }
            return (categories + shortcuts.filter { it.matches(query) }).distinctBy { it.route }
        }
    }

    val groups = listOf(
        Group("键盘与输入", listOf(
            Entry("appearance", "键盘与外观", "主题、尺寸与按键反馈", R.drawable.settings_keyboard,
                "高度 字体 字号 间距 圆角 底部留白 副符号 浅深色 振动 震动 音效"),
            Entry("input", "输入与候选", "输入方案、简繁与模糊音", R.drawable.settings_input,
                "全拼 双拼 注音 拼音 简体 繁体 中文全角标点 英文候选 中西文之间自动空格"),
            Entry("dictionary", "词库与短语", "领域词库、个人短语与导入导出", R.drawable.settings_dictionary, "自定义短语")
        ), listOf(
            Entry("feedback", "按键反馈", "震动强度、跟随系统、按键音效与音量", R.drawable.settings_keyboard, "振动 振动强度"),
            Entry("appearanceSize", "尺寸与文字", "行高、字号与固定预览", R.drawable.settings_keyboard, "字体"),
            Entry("fuzzy", "模糊音", "发音组合", R.drawable.settings_input),
            Entry("transfer", "词库导入与导出", "文件管理", R.drawable.settings_download),
            Entry("reference", "释义词典", "下载离线词典、导入词表与查词", R.drawable.settings_dictionary,
                "词典下载 我的词典 出版社 发音 英汉 汉英 CC-CEDICT WordNet WikDict CMUdict"),
            Entry("phrases", "自定义短语", "编码和内容", R.drawable.settings_dictionary),
            Entry("domains", "内置领域词库", "11 类词库", R.drawable.settings_dictionary)
        )),
        Group("释义与学习", listOf(
            Entry("learning", "学习与隐私", "英文释义、输入习惯与学习备份", R.drawable.settings_learning,
                "中文候选英文释义 翻译 本机学习、词汇记录与统计 $habitState")
        ), listOf(
            Entry("learning", "学习输入习惯", "本机学习开关、常用词与选词偏好", R.drawable.settings_learning),
            Entry("backup", "学习记录备份", "导出与恢复", R.drawable.settings_download)
        )),
        Group("语音与文字", listOf(
            Entry("voice", "语音输入", "识别来源与长按空格", R.drawable.settings_voice, "标点 发送口令 模型管理"),
            Entry("voiceModels", "离线语音包",
                if (voiceReady) "语音识别模型已就绪 · 点击管理" else "下载与管理语音识别模型", R.drawable.settings_download,
                "下载 暂停续传 删除 模型管理 无需重复下载"),
            Entry("text", "智能文字整理", "整理、核对原文与撤回", R.drawable.settings_text, "离线文字工具 核对后采用 支持撤回"),
            Entry("textModels", "离线文字包", "Qwen 模型下载与管理", R.drawable.settings_download, "按需下载 续传 删除")
        )),
        Group("设备与应用", listOf(
            Entry("devices", "手机电脑互传", "连接设备、收发文字与文件", R.drawable.settings_devices, "关联设备 文字收发 暂停"),
            Entry("about", "关于青学词芽", "检查更新、版本与开源许可", R.drawable.settings_about, "帮助 远程更新")
        ))
    )
}
