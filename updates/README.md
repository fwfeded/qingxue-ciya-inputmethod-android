# 青学词芽 Android 更新源

仓库：[fwfeded/qingxue-ciya-inputmethod-android](https://github.com/fwfeded/qingxue-ciya-inputmethod-android)。

现行客户端读取 `ciya/index.json`（对应 `ciya/payload.json`），53 及更早的客户端读取此目录的 `index.json`。旧清单沿用改名前的附件路径以通过旧版校验，现行清单使用新仓库名。两份清单分别签名。

从 56 起，`reference/index.json` 专供释义词典检查更新，用 APK 内同一个公钥单独验签。明文 `reference/payload.json` 包含 `schema`、`packageName`、Unix 秒时间戳 `issuedAt` 与 `expiresAt`，以及 `packs` 数组。每条词包记录指定词典 ID、版本、词条数、压缩字节数、SHA-256 和 GitHub Release 附件 URL。本次目录有效期为 90 天。

`index.json` 是 ECDSA P-256 / SHA-256 签名封装，`payload.json` 是供维护者核对的明文。
客户端使用 APK 内固定公钥验证封装，再按版本、渠道与手机架构选择安装包。已发布版本见 [GitHub Releases](https://github.com/fwfeded/qingxue-ciya-inputmethod-android/releases)。

每份清单最长有效 93 天，应在过期前重新签署。应用签名密钥与此更新清单密钥分别保管，私钥不得上传。

发版条目字段：`versionCode`、`versionName`、`channel`（stable/beta）、`abi`（arm64-v8a/x86_64）、`minSdk`、`url`、`bytes`、`sha256`、`certificateSha256`、`notes`。
现行清单使用 `https://github.com/fwfeded/qingxue-ciya-inputmethod-android/releases/download/<tag>/<file>.apk`。旧清单使用同一附件在原仓库名下的地址。
APK 必须不可调试，包名为 `dev.qingstudy.ime`，版本递增。证书需与当前安装相同，或使用客户端固定认可的旧→正式轮换证明；禁止回退到旧密钥及陌生证书。更换证书不可用卸载清数据代替迁移。

轮换包在 `certificateSha256` 写正式证书，可同时添加 `legacyCertificateSha256`。客户端在 Android 8–12L 使用后者核验，13+ 使用前者。兼容字段仅接受发布文档中的固定证书组合，按 API 33 分界，与签名工具 `--rotation-min-sdk-version 33` 一致。0.25.0 及更旧客户端不认识轮换，需要先手动覆盖安装迁移版。不要为绕开旧版校验而谎报证书。

使用 JDK 17 签署（路径由维护者指定）：

```sh
java apps/android/release/SignUpdateIndex.java sign /secure/update-index-private.pk8 updates/payload.json updates/index.json
```

此命令不发布文件；先校验 APK，再上传对应 Release，最后提交签名索引。模型仍单独按需下载。
