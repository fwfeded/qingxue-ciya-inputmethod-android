# 公开测试版发布前核对

发行可选释义词包时，按 [词典来源与构建方法](docs/design/previews/reference-dictionaries-v1/sources.md) 获取同一版本输入，核对转换后的条目数、gzip 大小和 SHA-256。将五个 `<id>.json.gz` 与含原始授权文件的 `reference-notices.zip` 附在对应 Release，并将它们列入 `SHA256SUMS`。APK 内 `assets/reference/catalog.json` 保留相对路径。把同一目录的各个 URL 换成对应的 HTTPS Release 附件地址后，按 `updates/README.md` 的字段生成、签署 `updates/reference/index.json`。公开下载校验全部通过后再更新 main。

公开源码仓库为 `fwfeded/qingxue-ciya-inputmethod-android`。应用内采用独立签名清单。先校验 Release 附件可公开下载，再将签名清单推送到 main。测试版使用 beta 渠道。新客户端读取 `updates/ciya/index.json`。旧客户端固定读取原仓库的 `updates/index.json`，只接受旧仓库路径的附件。两份清单分别签名，使用相同版本、附件散列和证书。

1. 确认 GitHub 账号、仓库名、公开内容；使用青学自己的仓库，不推上游 origin。保留 GPL、来源与可复现的对应源码。源码快照不含历史，若导入历史需另做历史扫描。
2. 人工审阅 SOURCE-MANIFEST、许可/素材和隐私说明；有限模式扫描不能证明没有任何秘密。依赖来源与构建输入哈希均需通过。
3. 确定长期签名密钥、备份与保管；旧开发签名升级到正式签名先验证数据保留。应用签名密钥与更新索引签名密钥职责不同，私钥都不上传源码。
4. 在干净源码目录执行 release 构建并实际运行 GitHub CI；确认未启调试、无预装模型、ABI/16KB 对齐、版本号递增、许可证完整。
5. 模拟器验证覆盖升级、取消/失败、个人词库与模型保留；真实手机验证键盘、语音、反馈与底部适配。公布已知问题。
6. 更新客户端采用本仓库 HTTPS 索引及独立公钥，校验索引 ECDSA P-256 签名、有效期、包 SHA-256、包名、证书与更高 versionCode；失败保留原版。发布时使用 `SignUpdateIndex.java`，90 天内续签，详见 `updates/README.md`。
7. 用户审阅确定后，再发布对应源码标签、签名 APK、SHA-256、变更说明和签名索引。APK 放 Releases，不放源码 Git 历史；模型保持按需下载。

本仓库模板只在 workflow_dispatch 手动触发，contents:read；不含发布凭据，不自动发布。上游桌面 release 工作流不进入导出快照。

## 正式签名与旧版迁移

- 正式证书 SHA-256：`c21c6c49908cb93319ff611fe968380dd55912171b668b9c2193452a0e6e8f80`。
- 旧开发证书 SHA-256：`b5c8d9d5636fa2a5dc18ce91708e3dc1d4d8e25087e1aac69b39ca005c7c220e`。
- APK ID 保持 `dev.qingstudy.ime`，不变更存储路径或数据格式。正式包禁止调试，无预装模型。
- 使用 APK v3.1 轮换，API 33+ 正式证书；API 26–32 旧证书兼容。旧证书的 installed-data 能力为 true，rollback / shared-uid / permission / auth 为 false。不得为了测试或恢复旧包启用 rollback。
- `sign.ps1` 接收正式密钥环境变量；迁移时另传 `-Lineage`、`-LegacyKeystore`、`-ExpectedLegacyCertificate` 和 `QINGSTUDY_LEGACY_PASSWORD`。始终同时提供旧、新签名者和原始轮换文件，不重复生成长期身份。
- 正式密钥、旧密钥、轮换文件及独立索引私钥都必须保留；本机备份不代替加密离线备份。口令不得放命令行参数、源码或流水线日志。
- 公开的仅是证书散列。私有密钥、口令、本机数据备份和签名测试夹具不得进入源码快照或 Releases。
- 旧客户端第一次手动覆盖迁移；应用内更新下载后检查固定证书链，最终由 Android 安装器验证证明与权限。取消、拒绝安装都应保留原数据。
- Android 13 以下的兼容签名没有完成正式密钥迁移，不应宣传为所有系统都换用了新证书。后续系统升级可在新平台识别同一 APK 的正式签名块。

平台依据：[Android v3.1 签名轮换](https://source.android.com/docs/security/features/apksigning/v3-1)、[apksigner](https://developer.android.com/tools/apksigner)、[SigningInfo](https://developer.android.com/reference/android/content/pm/SigningInfo)。
