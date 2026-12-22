<div align="center">

<img src="artwork/bv-tv-banner.png" alt="myBV" width="640" style="border-radius: 24px; margin-top: 32px;"/>

# myBV

myBV 是 [BV](https://github.com/mytv-android/bv) 的后续维护版本，适配 `Android 移动端` 和 `Android TV`，使用 `Jetpack Compose` 开发。

**myBV 无法在中国大陆地区内的智能电视上使用，如有相关使用需求请使用 [云视听小电视](https://app.bilibili.com)**

**禁止在中国境内传播、宣传、分发 myBV**

</div>

---

## 宣传视频

<p align="center">
  <a href="https://youtu.be/hpoMSUTNKps">
    <img src="https://i.ytimg.com/vi/hpoMSUTNKps/maxresdefault.jpg" alt="myBV 1.0 宣传视频" width="640" style="border-radius: 16px;">
  </a>
</p>

## 界面

以下截图来自 Android 模拟器实拍，同一版本 `1.0.0.r1139`，覆盖手机、平板、电视、折叠屏与双面屏五种形态。

<table>
  <tr>
    <td align="center"><img src="screenshots/phone.png" height="430" alt="myBV 手机"/><br/><sub>手机 · 1080×2400</sub></td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="50%"><img src="screenshots/fold.png" width="430" alt="myBV 折叠屏"/><br/><sub>折叠屏 · 2208×1840</sub></td>
    <td align="center" width="50%"><img src="screenshots/dualscreen.png" width="520" alt="myBV 双面屏"/><br/><sub>双面屏 · 2784×1800</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="screenshots/tablet.png" width="380" alt="myBV 平板"/><br/><sub>平板 · 2560×1600</sub></td>
    <td align="center"><img src="screenshots/tv.png" width="430" alt="myBV 电视"/><br/><sub>电视 · 1920×1080</sub></td>
  </tr>
</table>

## 从旧版 BV 迁移

1. 安装 [迁移桥接版](https://github.com/mytv-android/bv/releases/latest)，覆盖安装后原有设置和登录状态会保留。
2. 安装 myBV：[Github Releases](https://github.com/mytv-android/myBV/releases/latest)。
3. 打开 myBV，按提示点击「开始迁移」；完成后即可卸载旧版 BV。

桥接版进入应用时会检查 myBV 正式版，并在 myBV 安装后提示打开迁移。
如果 myBV 与桥接版使用不同签名，构建桥接版时需要把 myBV 签名证书的 SHA-256 写入 bv 仓库变量 `MYBV_CERT_SHA256`，否则迁移会被安全校验拒绝。

## 下载

- [Github Releases](https://github.com/mytv-android/myBV/releases)

## 相关工具

推荐使用 [易用TV助手](https://github.com/pangtugg/easytv-partner) 管理配置：它收录了 myBV 及其他开源 TV 应用，可一键安装，并提供扫码遥控、文件传输、应用安装与更新等模块，方便在电视上集中管理和查看各应用的配置与使用教程，无需注册账号。

## 构建与签名

GitHub Actions 使用以下 secrets（与 myMusic 相同）：

- `SIGNING_PROPERTIES`：base64 后的 `signing.properties`，包含 `storeFile`、`storePassword`、`keyAlias`、`keyPassword`
- `SIGN_KEY`：base64 后的 keystore，解码为 `keystore.jks`
- `GOOGLE_SERVICES_JSON`（可选）：Firebase Crashlytics（崩溃上报）配置

签名证书 SHA-256 可用 `apksigner verify --print-certs <apk>` 查看。桥接版与 myBV 使用同一签名时可直接迁移；使用不同签名时，把 myBV 的证书 SHA-256 设为 bv 仓库变量 `MYBV_CERT_SHA256` 后重新构建桥接版。

构建命令：

```bash
./gradlew assembleDefaultAlpha   # Alpha
./gradlew assembleDefaultRelease # 正式
```

## 参考项目与许可证

myBV 以 AGPL-3.0 发布，参考了以下项目：

- [aaa1115910/bv](https://github.com/aaa1115910/bv) — [MIT License](https://github.com/aaa1115910/bv/blob/develop/LICENSE)，Copyright (c) 2022 aaa1115910
- [Frost819/newBV](https://github.com/Frost819/newBV) — [MIT License](https://github.com/Frost819/newBV/blob/main/LICENSE)，Copyright (c) 2022 aaa1115910、Copyright (c) 2026 Frost819
- [fantasytyx/bv](https://github.com/fantasytyx/bv) — [MIT License](https://github.com/fantasytyx/bv/blob/develop/LICENSE)，Copyright (c) 2022 aaa1115910
- [liuliuya2333/LiLite](https://github.com/liuliuya2333/LiLite) — PolyForm Noncommercial License 1.0.0，Copyright (c) 2026 liuliuya

第三方组件及其许可证见 App 内「设置 › 关于 › 开源声明」。各项目的版权归其原作者所有，原有的 MIT 声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## License

myBV 以 [GNU Affero General Public License v3.0](LICENSE)（AGPL-3.0）发布。分发修改版，或让别人通过网络使用修改版时，都要按同一许可证提供完整源代码。

2026-12-22 之前公开的提交和版本以 MIT 许可证发布，仍可按 MIT 使用。
