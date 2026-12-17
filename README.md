# Live QR Android

[Live QR](https://github.com/chinaozy/live-qr) 的原生安卓客户端与 Xposed / LSPosed 虚拟摄像头二维码注入模块（参考 [Android-CamSwap-OpenSource](https://github.com/zensu357/Android-CamSwap-OpenSource) 架构设计）。

## 核心功能

- **端到端加密协议兼容**：与 Cloudflare Workers 版 Live QR 保持 100% 互通，本地执行 `AES-256-GCM` 加解密、`SHA-256` 鉴权密钥派生与 `/api/poll` 长轮询，支持直接粘贴或扫码导入完整 `#k=` 链接。
- **接收大屏（Watch）**：
  - 实时解密绘制高对比度二维码，支持点击全屏、复制原文、防息屏、分享上传入口二维码与一键清除远端二维码。
  - 支持开启「收到新码后自动打开」，在启用虚拟摄像头注入时自动跳转微信扫一扫界面。
- **扫码上传（Upload）**：
  - 基于 CameraX + 离线 ML Kit 实时连扫（支持 1x/2x/3x/5x 与连续变焦、前后镜头切换、单次换码去重防重传）。
  - 内置高还原度**微信扫一扫全屏伪装界面**。
- **双 API 虚拟摄像头注入**：
  - 同时兼容传统 **Xposed API 82** 与现代 **libxposed API 101**（LSPosed / JingMatrix LSPosed / LSPatch）。
  - 基于 EGL14/GLES20 预览中继与 Camera1 (`onPreviewFrame`) / Camera2 (`ImageReader`) 帧替换，支持无需重启目标 App 的真假摄像头实时切换与横纵比防拉伸补偿。
  - 前台常驻服务保活长轮询，并在通知栏提供开关虚拟摄像头、清除二维码与停止服务快捷操作。
- **Material Design 3**：支持 Android 12+ 莫奈（Monet）动态取色。

## 使用说明

1. 安装 APK 并在 LSPosed 管理器中启用 **Live QR** 模块。
2. 在模块作用域中勾选需要使用虚拟摄像头识别二维码的目标 App（如微信），强行停止并重启目标 App。
3. 打开 Live QR 进入「设置」，粘贴或扫码导入服务器 `#k=` 链接并验证连接。

## 本地构建

```bash
./gradlew testDebugUnitTest assembleRelease
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。
