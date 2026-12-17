# Live QR Android

[Live QR](https://github.com/chinaozy/live-qr) 的原生安卓客户端与 Xposed / LSPosed 虚拟摄像头二维码注入模块（参考 [Android-CamSwap-OpenSource](https://github.com/zensu357/Android-CamSwap-OpenSource) 实现）。

## 使用说明

1. 安装 APK 并在 LSPosed 管理器中启用 **Live QR** 模块。
2. **在模块作用域中勾选需要使用虚拟摄像头识别二维码的目标 App（如微信），强行停止并重启目标 App。**
3. 打开 Live QR 进入「设置」，粘贴或扫码导入服务器 `#k=` 链接并验证连接。

## 本地构建

```bash
./gradlew testDebugUnitTest assembleRelease
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。
