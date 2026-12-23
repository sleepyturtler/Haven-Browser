# Haven for Android

Haven brings the spaces and tabs from Zen Browser's desktop sidebar to your
Android device. Sign in with the same Mozilla account you use on desktop to
sync your spaces, pinned tabs, folders, and essentials.

## Features

- Browse synced spaces and open their pinned tabs and essentials.
- Use the built-in browser with multiple tabs, tab overview, history, private
  tabs, and a new-tab page with pinned sites and recent history.
- Drag tabs away to dismiss them or into a space to save them there.
- Share links into a space, and open web links in Haven when it is selected as
  the Android browser.
- Control site permissions and privacy features, including tracker/ad
  blocking, cookie-banner handling, desktop-site mode, and per-site settings.

To sync spaces from Zen Browser, sign in with the same Mozilla account on
desktop and Android, then enable **Sync your sidebar across devices** in Zen's
**Settings → Sync**.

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

## Project layout

```text
app/src/main/
  java/sleepy/haven/browser/
    data/       Local browser state, preferences, and cached synced data
    favicon/    Site icon loading and decoding
    share/      Android share-target activity and UI
    sync/       Mozilla account sign-in and Zen sidebar sync
    ui/         Compose screens, browser, components, and theme
  res/          Android strings, launcher icon, and other resources
app/src/test/   JVM unit tests
```

## Engine, extensions and Boosts

- Pages run on **GeckoView** by default (`useGecko=true` in `gradle.properties`). Settings → Advanced
  switches to the system WebView; the choice is read when the app starts.
- **Extensions** (Settings → Extensions) are Firefox add-ons installed through GeckoView. Extensions
  with a toolbar button show it in the 3-dot menu, and its popup opens over the page.
- **Boosts** (3-dot menu → Boost) change one site's text size, colours, light/dark and removed elements.
  They run through the built-in extension in `app/src/main/assets/extensions/haven-core/`, which is also
  how the reader's extraction, the page colour and page zoom reach Gecko pages.
- The reader extraction script exists twice: `ReaderExtractor.SCRIPT` (WebView) and inside
  `content.js` (Gecko). Change both together.
