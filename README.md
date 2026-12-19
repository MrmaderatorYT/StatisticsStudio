# Statistics Studio

An Android application for offline statistics and econometrics. Explore datasets, run commands, build charts, and save repeatable analyses as scripts.

## Features

- Project workspaces, CSV import, and built-in sample datasets.
- Descriptive statistics, regression, and other econometric models.
- A command console, script editor, and chart export.
- Interactive help: a searchable command reference with runnable examples, quick-start guides on the welcome screen, and clickable `help` output in the console.
- Phone and tablet layouts, with compact navigation in portrait mode.
- Light, dark, AMOLED, and classic themes; English and Ukrainian resources.
- Local data processing with Java and C++ engines.

## Build

Open the repository in Android Studio or use the included Gradle wrapper. The project targets Android SDK 37, supports Android 11 (API 30) and newer, and pins its NDK version in `app/build.gradle`. Gradle's daemon Java toolchain is specified in `gradle/gradle-daemon-jvm.properties`.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest :app:lintRelease
./gradlew :app:bundleRelease
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. It uses the application ID `com.ccs.statisticstudio.debug` so it can coexist with the release application. The release bundle is generated at `app/build/outputs/bundle/release/app-release.aab`.

Release signing uses a local `app/keystore.properties` file with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword`. Signing credentials and keys are ignored by Git. Without these credentials, the release bundle remains unsigned.

On a connected Android device, run instrumentation tests with:

```sh
./gradlew :app:connectedDebugAndroidTest
```

Version numbers are maintained in `app/build.gradle`. The welcome screen reads the generated `BuildConfig.VERSION_NAME`, including the debug suffix.

## Project structure

- `app/src/main/java/`: UI, commands, data handling, and statistical engines.
- `app/src/main/cpp/`: native analysis and data-reading code.
- `app/src/main/res/`: layouts, localized resources, themes, and icons.
- `app/src/test/` and `app/src/androidTest/`: unit and device regression tests.
- `store/`: final Google Play graphics and logo vector masters.

Build outputs, IDE state, signing material, design experiments, and generated logo delivery previews are excluded from version control.

## Privacy

Core analysis runs locally. See [PRIVACY_POLICY.md](PRIVACY_POLICY.md) and the [published privacy policy](https://mrmaderatoryt.github.io/docs/policies/statisticstudio.html) for details.

## License

Statistics Studio is licensed under the **GNU General Public License, version 3**.

SPDX-License-Identifier: GPL-3.0-only

See [LICENSE](LICENSE) for the full terms. The software is provided without warranty as described in the license. Third-party components retain their own licenses and notices.
