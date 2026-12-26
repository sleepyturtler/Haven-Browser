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
