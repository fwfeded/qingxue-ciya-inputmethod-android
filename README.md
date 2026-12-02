# 青学输入法 · qingxue-inputmethod-android

打中文，也认识一个英文词。青学是基于 [青简](https://github.com/qingjian-team/qingjian) Rust 引擎的独立 Android 输入法，保留候选英文释义、本地学习与词库管理。

当前版本为 **0.32.0-beta（47）**。使用双拇指交叠快打时，普通字母按落指顺序输入。中文全拼点在两个字母的边缘时，候选会补充相邻读音的词。轻点候选输入原词，下滑可以输入译词，例如从「猫」下滑输入 `cat`，从英文候选 `cat` 下滑输入「猫」。滑回取消，长按可以选其他释义。

手机可在「关于与帮助 → 检查更新」选择测试版渠道。一加手机手动覆盖安装请选择 arm64-v8a。[安装包与本轮测试结果](https://github.com/fwfeded/qingxue-inputmethod-android/releases/tag/v0.32.0-beta)

支持拼音与候选、符号表情、主题和按键反馈、个人学习、语音输入、文字整理核对/采用/撤回。语音与文字模型按需下载，不预装在 APK 内。系统语音服务可用性随手机而异；自行配置的电脑语音服务依赖电脑在线。

长段落文字整理请核对原文后采用。应用更新会验证版本清单和安装包签名，自动检查默认关闭，安装时由 Android 确认。

- [构建与签名](BUILDING.md)
- [许可与来源](THIRD-PARTY.md)
- [隐私说明](PRIVACY.md)
- [发布前核对](RELEASING.md)
- [应用更新说明](UPDATES.md)

源码采用 GPL-3.0-or-later，完整协议见 [LICENSE](LICENSE)。第三方数据、运行库、可选模型按各自许可。青学与青简、微信、豆包无官方隶属或授权关系。

上游基线：`7d88dd698b422baebe0b98735a45d58a29b4d9df`。保留上游 Rust workspace 中的其他平台源码以维持依赖结构；本快照只准备 Android 发行，不启动上游桌面发布流程。导出清单见 `SOURCE-MANIFEST.json`，它记录当前源码内容，不代替 Git 历史。
