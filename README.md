<h1 align="center">
  <img src="app/src/main/res/drawable-nodpi/ic_launcher_art.png" width="128" alt="" />
  <br />
  Cirrus for Android
  <br />
  <a href="https://github.com/firefly001988/cirrus-android/releases"><img alt="Version" height="18" src="https://img.shields.io/badge/dynamic/regex?url=https%3A%2F%2Fraw.githubusercontent.com%2Ffirefly001988%2Fcirrus-android%2Fmaster%2Fapp%2Fbuild.gradle.kts&amp;search=versionName%5Cs*%3D%5Cs*%22(%5B%5E%22%5D%2B)%22&amp;replace=%241&amp;label=version&amp;color=0078D4&amp;logo=github" /></a>
  <a href="app/build.gradle.kts"><img alt="Minimum Android version" height="18" src="https://img.shields.io/badge/dynamic/regex?url=https%3A%2F%2Fraw.githubusercontent.com%2Ffirefly001988%2Fcirrus-android%2Fmaster%2Fapp%2Fbuild.gradle.kts&amp;search=minSdk%5Cs*%3D%5Cs*%5B0-9%5D%2B%5Cs*%2F%2F%5Cs*Android%5Cs%2B(%5B0-9.%5D%2B)&amp;replace=%241%2B&amp;label=Android&amp;color=238636&amp;logo=android&amp;logoColor=white" /></a>
  <a href="LICENSE"><img alt="License" height="18" src="https://img.shields.io/github/license/firefly001988/cirrus-android?label=license&amp;color=0078D4" /></a>
  <br />
  <a href="README-EN.md"><img alt="English" src="https://img.shields.io/badge/README-English-lightgray?logo=github" /></a>
  <a href="README.md"><img alt="中文" src="https://img.shields.io/badge/README-%E4%B8%AD%E6%96%87-lightgray?logo=github" /></a>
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

在 **设置 → 外观 → 性能与体验 → 播放页动画帧率上限** 中，可以限制动态背景和歌词动画的帧率。未设置时默认 30 帧/秒。关闭动态背景后，限制仍适用于歌词。拖动进度条和切换页面保持跟手，音频播放速度不受影响。

</details>

## 下载与安装

### Android

- 支持 **Android 8.0（API 26）及以上版本**的手机和平板。
- 安装包发布后，可从 [GitHub Releases](https://github.com/firefly001988/cirrus-android/releases) 下载 APK 并安装。也可下载 [Actions 构建产物](https://github.com/firefly001988/cirrus-android/actions/workflows/android-apk.yml)或[从源码构建](#从源码构建)。
- 打开应用即可浏览和搜索。要同步歌单，点按头像，选择「登录」，再用网易云音乐 App 扫码确认。

### 应用内更新

在 **设置 → 关于 → 项目信息** 中点按 **更新与预览体验**，即可打开 Android 版发布页。下载新版 APK 后手动安装。

## 从源码构建

### 通用配置（可选）

如果已通过 Android Studio 配置 SDK，可以跳过此步。使用命令行时，将 `ANDROID_HOME` 指向 SDK 目录，或在项目根目录的 `local.properties` 中设置 `sdk.dir`。

### Android

#### 前置要求

- JDK 17
- Android SDK Platform 35 和 Build-Tools 34.0.0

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

### GitHub Actions

推送到 `master` 或推送 `v*` 标签时会[自动打包](https://github.com/firefly001988/cirrus-android/actions/workflows/android-apk.yml)。也可以点 **Run workflow**，选择 `auto`、`debug` 或 `release`。

在成功运行的 **Artifacts** 中下载 APK 和 SHA-256 校验文件，保留期为 14 天。

## 许可与商业用途

本项目采用 [Apache License 2.0](LICENSE)。[上游作者](https://github.com/brandonw3612/Cirrus/blob/main/README-ZH.md#许可与商业用途)希望你在将软件用于商业产品或服务前先征得许可。这一请求不改变许可证条款。

应用图标、导航图标、图标字体和部分接口定义来自 [brandonw3612/Cirrus](https://github.com/brandonw3612/Cirrus)。
部分控件采用 [Fluent UI System Icons](https://github.com/microsoft/fluentui-system-icons)（[许可](app/src/main/assets/licenses/fluent-ui-system-icons.txt)）。

## 贡献

1. Fork 仓库并创建功能或修复分支。
2. 提交前运行 `:app:testDebugUnitTest` 和 `:app:assembleDebug`。涉及界面改动时，请附上手机或平板截图。
3. 发起 Pull Request，说明改动并关联相关 Issue。

## 社区

欢迎通过 [GitHub Issues](https://github.com/firefly001988/cirrus-android/issues) 反馈问题或建议。上游项目的动态可在 Telegram 查看。

<a href="https://t.me/project_cirrus"><img alt="Cirrus · Telegram" src="https://img.shields.io/badge/Telegram-Cirrus-26A5E4?logo=telegram&amp;logoColor=white" /></a>
