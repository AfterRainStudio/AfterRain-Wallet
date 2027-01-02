# AfterRain-Wallet

一款**仿 Apple 钱包（Apple Wallet）界面与交互**的免费开源 Android 本地卡包与记账应用，由 [雨后天晴](https://github.com/AfterRainStudio) 开发。

给常用卡片换上喜欢的卡面，长按拖动调整顺序。点开一张卡就能查看余额、记一笔收支，或记录一笔定存。

本项目由开发者独立维护，与 Apple 无关联，不支持 Apple Pay 支付。

## 2.0.1 更新

- 卡堆改用原生圆角裁切，改善开卡和收卡时的流畅度。
- 添加和编辑卡片时，卡面自动铺满预览区域，可拖动定位或更换图片。已移除缩放滑杆。

## 界面预览

以下截图使用演示数据，点击图片可查看大图。

| 钱包首页 | 卡片详情 | 记一笔 |
| :---: | :---: | :---: |
| [![钱包首页](docs/screenshots/wallet.webp)](docs/screenshots/wallet.webp) | [![卡片详情](docs/screenshots/card.webp)](docs/screenshots/card.webp) | [![记一笔](docs/screenshots/entry.webp)](docs/screenshots/entry.webp) |

| 定期存款 | 添加定存 | 净资产趋势 |
| :---: | :---: | :---: |
| [![定期存款](docs/screenshots/deposits.webp)](docs/screenshots/deposits.webp) | [![添加定存](docs/screenshots/new-deposit.webp)](docs/screenshots/new-deposit.webp) | [![净资产趋势](docs/screenshots/assets.webp)](docs/screenshots/assets.webp) |

## 使用

- **添加卡片**　点首页右上角的「＋」，选择并裁切卡面，填写名称和当前余额。建议使用不带完整卡号的图片。

<details>
<summary>查看添加卡片界面</summary>

<a href="docs/screenshots/new-card.webp"><img src="docs/screenshots/new-card.webp" alt="添加卡片，选择卡面并填写名称及余额" width="300"></a>

</details>

- **记账**　点开卡片，选择「记账」。开启「同步余额」后，该笔收支会影响卡片余额。
- **记录定存**　填写本金、存期和到期日。定存不会自动扣减卡片余额，请避免重复计入本金。
- **查看趋势**　点首页「净资产」，按住七日折线查看每天的估算金额。折线按同步余额的交易推算，不包含手动调余额和定存变动。
- **迁移数据**　打开「⋯ → 备份全部卡片」，在另一台设备上选择「从备份恢复」。

## 隐私

账本保存在本机。应用不连接银行，不办理支付或存款。备份文件含卡面、余额和交易记录，**没有加密**。卸载前请先导出备份，妥善保存，勿上传至公开仓库或问题报告。

## 从源码构建

支持 Android 9（API 28）及以上。构建环境使用 JDK 21、Android SDK Platform 37 和 Build Tools 36.0.0。配置好 Android SDK 后，在项目根目录运行以下命令。

```sh
./gradlew :app:assembleDebug
```

Windows 下运行 `gradlew.bat :app:assembleDebug`。生成的测试包位于 `app/build/outputs/apk/debug/app-debug.apk`。运行 `:app:assembleRelease` 可生成未签名的发布包。项目不含作者的签名密钥，自行构建的安装包无法直接覆盖使用不同密钥签名的版本。

## 开发

- `app/src/main/java/app/afterrain/wallet/preview/` 包含卡堆手势、动画和卡面缓存。目录名沿用早期工程。
- `Model.kt` 处理账本数据，`Savings.kt` 和 `Deposit.kt` 处理定存，`Trend.kt` 绘制净资产趋势。
- 界面使用 Kotlin、Jetpack Compose、Backdrop 和 Shapes。开发过程中使用了 ChatGPT 和 Claude 辅助编程。

## 问题反馈

[📧 发送反馈邮件](mailto:sunxiaochuan1114514@gmail.com?subject=%5BAfterRain-Wallet%5D%20%E9%A1%B9%E7%9B%AE%E5%8F%8D%E9%A6%88) · `sunxiaochuan1114514@gmail.com`

欢迎反馈 Bug 或提出建议。手动发邮件时，请在主题开头保留 **[AfterRain-Wallet]**，方便自动归类。

遇到问题时，请写明手机型号、Android 版本、应用版本、复现步骤和实际表现。请勿发送完整卡号、验证码或账本备份，截图和录屏请先遮挡个人信息与金额。

## 支持项目

AfterRain-Wallet 免费使用，所有功能均无需赞赏。如果它让你记账更方便，可以请雨后天晴喝杯奶茶。☕

<details>
<summary>查看微信赞赏码</summary>

<p align="center"><img src="docs/wechat-support.png" width="300" alt="雨后天晴的微信赞赏码"></p>

赞赏完全自愿，操作前请确认昵称为「雨后天晴」。这张图片仅用于项目介绍，源码构建的应用不含赞赏入口。单独提供给测试者的安装包保留原来的本地赞赏页。

</details>

## 许可

Copyright © 2026–2027 AfterRainStudio（雨后天晴）

本项目的原创程序代码采用 [GNU GPL 第 3 版](LICENSE)（SPDX `GPL-3.0-only`）。分发时请保留版权和许可声明，分发修改版时请标明修改并按同一许可提供相应源码。第三方组件遵循各自的许可，Gradle Wrapper 的许可和声明见 [third-party/gradle](third-party/gradle/)。个人赞赏码图片不在代码许可范围内。
