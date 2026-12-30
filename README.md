<h1 align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_art.png" width="128" alt="" />
  <br />
  Cirrus for Android
  <br />
  <a href="https://github.com/firefly001988/cirrus-android/releases">
    <img alt="Version 1.20.27" height="18" src="assets/readme/version.svg" />
  </a>
  <a href="app/build.gradle.kts">
    <img alt="Android 8.0+" height="18" src="assets/readme/android.svg" />
  </a>
  <a href="LICENSE">
    <img alt="Apache License 2.0" height="18" src="assets/readme/license.svg" />
  </a>
  <br />
  <a href="README-EN.md">
    <img alt="English" src="assets/readme/english.svg" />
  </a>
  <a href="README.md">
    <img alt="中文" src="assets/readme/chinese.svg" />
  </a>
</h1>

[Cirrus](https://github.com/brandonw3612/Cirrus)（原名 LyricEase）是一款网易云音乐第三方客户端。本项目是它的非官方 Android 移植版。

Android 版基于 Kotlin、Jetpack Compose 和 Media3，延续了 Windows 版的 WinUI 设计。窄屏上，歌词显示在封面下方。屏幕足够宽时，封面和歌词并排显示。

<details>
<summary>查看演示 · 封面、歌词与播放队列</summary>

<p align="center">
  <img src="assets/readme/phone.webp" width="21%" alt="手机上切换封面、歌词和播放队列" />
  <img src="assets/readme/tablet.webp" width="75%" alt="平板上封面移至左侧，右侧依次展开歌词和播放队列" />
</p>

点按底部播放栏的封面或向上滑动，进入播放页。用底部的三个按钮切换封面、歌词和播放队列。点按封面或向下滑动即可收起。

</details>

## 下载与安装

### Android

- 支持 **Android 8.0（API 26）及以上版本**的手机和平板。
- 安装包发布后，可从 [GitHub Releases](https://github.com/firefly001988/cirrus-android/releases) 下载 APK 并安装。在此之前，可[从源码构建](#从源码构建)。
- 打开应用即可浏览和搜索。要同步歌单，点按头像，选择「登录」，再用网易云音乐 App 扫码确认。

### 应用内更新

在 **设置 → 关于 → 项目信息** 中点按 **更新与预览体验**，即可打开 Android 版发布页。下载新版 APK 后手动安装。

## 从源码构建

### 通用配置（可选）

如果已通过 Android Studio 配置 SDK，可以跳过此步。使用命令行时，将 `ANDROID_HOME` 指向 SDK 目录，或在项目根目录的 `local.properties` 中设置 `sdk.dir`。

### Android

#### 前置要求

- JDK 17
- Android SDK Platform 34 和 Build-Tools 34.0.0

项目自带 Gradle Wrapper，无需单独安装 Gradle。

#### 构建步骤

用 [Android Studio](https://developer.android.com/studio) 打开项目根目录，等待 Gradle 同步完成，选择 `app` 并运行。也可以在项目根目录执行以下命令。

**Windows（PowerShell）**

```powershell
.\gradlew.bat :app:assembleDebug
```

**macOS / Linux**

```sh
sh ./gradlew :app:assembleDebug
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。将任务换成 `:app:assembleRelease`，即可生成 `app/build/outputs/apk/release/app-release.apk`。

## 许可与商业用途

本项目采用 [Apache License 2.0](LICENSE)。[上游作者](https://github.com/brandonw3612/Cirrus/blob/main/README-ZH.md#许可与商业用途)希望你在将软件用于商业产品或服务前先征得许可。这一请求不改变许可证条款。

应用图标、导航图标、图标字体和部分接口定义来自 [brandonw3612/Cirrus](https://github.com/brandonw3612/Cirrus)。
部分控件采用 [Fluent UI System Icons](https://github.com/microsoft/fluentui-system-icons)（[许可](app/src/main/assets/licenses/fluent-ui-system-icons.txt)）。

## 贡献

1. Fork 仓库并创建功能或修复分支。
2. 提交前运行 `:app:testDebugUnitTest` 和 `:app:assembleDebug`。涉及界面改动时，请附上手机或平板截图。
3. 发起 Pull Request，说明改动并关联相关 Issue。

## 社区

Android 版仓库开放后，欢迎通过 [GitHub Issues](https://github.com/firefly001988/cirrus-android/issues) 反馈问题或建议。上游项目的动态可在 Telegram 查看。

<a href="https://t.me/project_cirrus">
  <img alt="Cirrus · Telegram" src="assets/readme/telegram.svg" />
</a>
