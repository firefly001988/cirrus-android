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

Cirrus for Android is an unofficial port of [Cirrus](https://github.com/brandonw3612/Cirrus), the third-party NetEase Cloud Music client formerly known as LyricEase.

Built with Kotlin, Jetpack Compose and Media3, the app brings the Windows client’s WinUI design to Android. The player stacks artwork and lyrics on narrow screens and shows them side by side on wider displays.

<details>
<summary>Watch the demo · Artwork, lyrics and queue</summary>

<p align="center">
  <img src="assets/readme/phone.webp" width="21%" alt="Phone player switching between artwork, lyrics and the queue" />
  <img src="assets/readme/tablet.webp" width="75%" alt="Tablet player moving the artwork to the left to make room for lyrics and the queue" />
</p>

Tap the artwork in the mini player or swipe up to expand it. Use the three buttons at the bottom to switch between artwork, lyrics and the queue. Tap the artwork or swipe down to return.

</details>

## Download & Install

### Android

- Requires a phone or tablet running **Android 8.0 (API 26) or later**.
- Once an APK is available on [GitHub Releases](https://github.com/firefly001988/cirrus-android/releases), download and open it to install. Until then, you can [build from source](#build-from-source).
- Browse and search without signing in. To sync playlists, tap your avatar, select the sign-in option and scan the QR code with the NetEase Cloud Music app.

### In-App Updates

Go to **Settings → About → Project information** and tap **Updates and previews** (更新与预览体验). This opens the Android releases page, where you can download the new APK and install it manually.

## Build from Source

### Shared Configuration (Optional)

Skip this step if Android Studio has already configured your SDK. For a command-line build, point `ANDROID_HOME` to the SDK directory or set `sdk.dir` in `local.properties` at the project root.

### Android

#### Prerequisites

- JDK 17
- Android SDK Platform 34 and Build-Tools 34.0.0

The included Gradle Wrapper downloads the required Gradle version.

#### Build Steps

Open the project root in [Android Studio](https://developer.android.com/studio), let Gradle sync and run the `app` configuration. To build from a terminal, run the command for your platform from the project root.

**Windows (PowerShell)**

```powershell
.\gradlew.bat :app:assembleDebug
```

**macOS / Linux**

```sh
sh ./gradlew :app:assembleDebug
```

The debug APK is at `app/build/outputs/apk/debug/app-debug.apk`. Use `:app:assembleRelease` to generate `app/build/outputs/apk/release/app-release.apk`.

## License and Commercial Use

This project is distributed under the [Apache License 2.0](LICENSE). The [upstream authors](https://github.com/brandonw3612/Cirrus/blob/main/README.md#license-and-commercial-use) ask that you obtain their permission before using the software in commercial products or services. This request leaves the license terms unchanged.

The app icon, navigation icons, icon font and some API definitions come from [brandonw3612/Cirrus](https://github.com/brandonw3612/Cirrus). Some controls use [Fluent UI System Icons](https://github.com/microsoft/fluentui-system-icons) under the [included license](app/src/main/assets/licenses/fluent-ui-system-icons.txt).

## Contributing

1. Fork the repository and create a branch for your feature or fix.
2. Run `:app:testDebugUnitTest` and `:app:assembleDebug` before submitting. For UI changes, include screenshots from a phone or tablet.
3. Open a pull request describing the change and link any related issues.

## Community

Once the Android repository is public, use [GitHub Issues](https://github.com/firefly001988/cirrus-android/issues) for Android feedback and bug reports. Follow the upstream project on Telegram for Cirrus news.

<a href="https://t.me/project_cirrus">
  <img alt="Cirrus · Telegram" src="assets/readme/telegram.svg" />
</a>
