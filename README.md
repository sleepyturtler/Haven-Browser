# Haven for Android

Haven brings the spaces and tabs from Zen Browser's desktop sidebar to your
Android device. Sign in with the same Mozilla account you use on desktop to
sync your spaces, pinned tabs, folders, and essentials.

<img width="11336" height="4303" alt="haven readme" src="https://github.com/user-attachments/assets/403ea907-9f29-4c21-8a26-fba7efd3b45c" />


## Why Haven?
- Ever opened Chrome and got flooded with a bunch of articles, a cluttered home page and a thousand buttons? Haven is built a no nonsense, minimal but powerful mobile browser that allows you to search the moment you open the app. From my own tests, Haven launches around 2x as fast as Arc Search, and 30% faster than Google Chrome, allowing you to start typing in the blink of an eye.
- If you used Arc Search, Haven will feel familiar, but it Haven expands on the things that Arc Search did well, and fixes the things it did badly. Gone are the days of sending your data to unknows AI servers for summaries, with Haven you can use your own local models, Gemini Nano or any OpenAI-compatible cloud server.
- And if you use Zen browser, your Zen tabs will sync across to your phone, and you can send any tab to your desktop with a simple swipe.

## Build

Requirements:

- JDK 17
- Android SDK with Android platform 37
- Windows, macOS, or Linux

The Gradle wrapper downloads the project's Gradle version on its first run.
Point `local.properties` at your Android SDK, or set `ANDROID_HOME` /
`ANDROID_SDK_ROOT`.

In Android Studio, open this folder (the one containing `settings.gradle.kts`),
wait for Gradle sync, select the `debug` or `fast` build variant in the Build Variants tool window, then run the `app`
configuration.

### Debug build

From this directory:

```shell
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

On Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

### Fast build variant

The `fast` build variant runs with full release optimizations (R8 shrinking and performance optimizations) but is signed with the debug keystore. It installs directly over a debug build without requiring release keystore configuration, making it ideal for evaluating real-world app and Compose rendering performance.

From this directory:

```shell
./gradlew :app:assembleFast
```

On Windows PowerShell:

```powershell
.\gradlew.bat :app:assembleFast
```

The fast APK is written to `app/build/outputs/apk/fast/app-fast.apk`.

The app's current version and Android SDK configuration are defined in
`app/build.gradle.kts`. The package ID is `sleepy.haven.browser`. It replaced the earlier
`de.kjell.zencompanion`, so it installs alongside the old app as a separate
app: app data does not carry over, and you sign in again.

## Release builds

Release builds require the signing key configured locally. Copy
`keystore.properties.example` to `keystore.properties` and fill in the
keystore details; do not commit the real properties file or keystore.

The release upload helper is in `scripts/upload-release-apk.sh`. It expects a
clean checkout, a pushed version tag, and a matching GitHub release. See the
script's usage before running it.

### Credits
- This repo was originally a fork of [Tara Browser by Kjell6](https://github.com/Kjell6/Tara-Browser). A lot of the code comes from that repo.
- This browser is HEAVILY inspired by Arc Search.


### Obtanium
https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/sleepyturtler/Haven-Browser
