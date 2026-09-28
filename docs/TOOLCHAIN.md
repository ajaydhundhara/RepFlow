# Toolchain and runnable checks

Selected and exercised on 2026-09-09. All direct artifacts are exact stable versions; there are no dynamic, alpha, beta or RC selections. Selection favors a documented compatible combination rather than independently choosing each newest tool.

## Versions

| Component | Selected version / policy |
|---|---|
| Android Gradle Plugin | 9.3.1; built-in Kotlin enabled |
| Gradle wrapper | 9.5.0, binary distribution, published SHA-256 pinned |
| Kotlin JVM / Compose / serialization compiler plugins | 2.4.20; root plugin resolution also supplies AGP's Kotlin implementation |
| KSP (M2) | 2.3.12, KSP2 |
| Room runtime / compiler / Gradle plugin / testing (M2) | 2.8.5 |
| Preferences DataStore (M2) | 1.2.1 |
| kotlinx.serialization JSON (M2) | 1.11.0; storage DTOs and saved editor drafts in app only |
| Build JDK used | Android Studio bundled OpenJDK 21.0.9, build `21.0.9+-14787801-b1163.94` |
| Java / Kotlin bytecode target | 17 in both modules |
| Minimum Android SDK | 26 |
| Compile / target SDK | 37 (stable Android 17 base API, SDK package `platforms;android-37.0`, revision 2) |
| SDK Build Tools | 36.0.0 |
| Compose BOM | 2026.08.00 |
| Compose UI / Foundation / Runtime / UI tests | 1.12.0, resolved through the stable BOM |
| Material 3 | 1.4.0, resolved through the stable BOM |
| Navigation 3 | 1.1.7 |
| Activity Compose | 1.13.0 |
| Lifecycle runtime/viewmodel Compose / ViewModel Navigation 3 | 2.11.0; destination state and production player observation |
| AndroidX Core KTX | 1.19.0; production platform integration and system-bar appearance |
| kotlinx-coroutines Android / test | 1.11.0; repository/ViewModel concurrency, unit-test virtual scheduling and existing debug scheduler |
| JUnit | 4.13.2 |
| AndroidX test JUnit extension / runner | 1.3.0 / 1.7.0 |
| App version | 0.0.1 (version code 1) |
| Application IDs | `com.repflow.app`; debug: `com.repflow.app.debug` |
| TTS / SoundPool / Media3 | Android framework TTS and SoundPool in M3; no Media3 |

The version catalog is `gradle/libs.versions.toml`. AGP 9 provides Kotlin for `:app`; do not also apply `org.jetbrains.kotlin.android`. Only the pure JVM module applies the Kotlin JVM plugin. Both modules target Java 17 bytecode while Gradle runs on the installed JDK 21.

M1 keeps every M0 dependency/tool version unchanged. Core tests load `fixtures/` through `processTestResources` and use the existing JUnit dependency, fake clock, fake storage and test-only JSON reader. The production core still requires only Kotlin/JVM; no Android, coroutine, serialization or database dependency was added.

M2 additions were selected and built on 2026-09-14 using the same JDK, Gradle, AGP, Kotlin and SDK combination. Versions above are pinned in the catalog. Room schemas are exported to `app/schemas/` by the Room Gradle plugin and packaged into instrumentation assets; fixture assets come directly from `fixtures/`. No bundled SQLite driver, Room KTX wrapper, reorder library or DI framework was added. Navigation destination ViewModels use the stable Lifecycle Navigation 3 decorator, which provides saved-state ownership without a manual ViewModel store.

M2 references: [Room 2.8.5](https://developer.android.com/jetpack/androidx/releases/room#2.8.5), [KSP 2.3.12](https://github.com/google/ksp/releases/tag/2.3.12), [DataStore 1.2.1](https://developer.android.com/jetpack/androidx/releases/datastore#1.2.1), [serialization 1.11.0](https://github.com/Kotlin/kotlinx.serialization/releases/tag/v1.11.0), [Navigation saved state](https://developer.android.com/guide/navigation/navigation-3/save-state). The serialization `latest` link pointed to an RC during selection; stable 1.11.0 was deliberately chosen instead.

The installed IDE is Android Studio 2025.3.2, build `AI-253.30387.90.2532.14935130`. Its bundled JDK was used for command-line builds; IDE sync with this newer AGP is not verified. Use a stable Studio version supporting AGP 9.3 (Quail 2 / 2026.1.2 or newer compatible release) for IDE work. No IDE upgrade was performed.

Kotlin's published compatibility table includes Gradle 9.5.0 and AGP 9.3.1 for Kotlin 2.4.20. AGP 9.3 requires Gradle 9.5.0. Newer-version lint notices are informational and were not suppressed. The SDK was installed by Gradle using the machine's existing accepted SDK license.

Official selection references: [AGP/Gradle compatibility](https://developer.android.com/build/releases/about-agp), [Kotlin compatibility](https://kotlinlang.org/docs/gradle-configure-project.html), [built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin), [Compose BOM](https://developer.android.com/develop/ui/compose/bom), [Navigation 3 releases](https://developer.android.com/jetpack/androidx/releases/navigation3). Stable artifact existence was additionally checked against Google Maven and Maven Central metadata.

## Local setup

From the repository root on the machine used for M0:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
```

The system `/usr/bin/java` initially had no selected runtime. The exports above use the existing Studio runtime. On another machine, use a supported installed JDK and its SDK location. `local.properties` is ignored and contains only the local `sdk.dir`; do not commit it. The initial dependency/SDK download needs network access, although the app itself has no INTERNET permission or network feature.

Install the stable SDK platform 37.0 and Build Tools 36.0.0 through SDK Manager if not already present. Keep SDK licenses and signing material outside source control.

## Checks

```sh
./gradlew :core:workout:test
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
./gradlew :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
./gradlew :app:assembleRelease
```

The first four may also run in one invocation. Connected tests require an authorized emulator or device. Release assembly verifies the production variant; its APK is unsigned and is not a distribution artifact.

Outputs:

- Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
- Unsigned release APK: `app/build/outputs/apk/release/app-release-unsigned.apk`
- Core results: `core/workout/build/test-results/test/`
- App unit results: `app/build/test-results/testDebugUnitTest/`
- Lint report: `app/build/reports/lint-results-debug.html`
- Connected test report: `app/build/reports/androidTests/connected/debug/`

Install and open on a selected test device:

```sh
adb devices -l
adb -s SERIAL install -r app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL shell am start -n com.repflow.app.debug/com.repflow.app.MainActivity
```

Add and save exercises, then press **Start workout**. Choose notification permission and, if local speech is unavailable, tones or visual guidance. Test Pause, Resume, Skip rest and End workout from the player. The launcher is exported; the production service is not exported. Do not use a shell start-service command to bypass the visible-user-action requirement. The old debug timing screen was removed in M3.

See `PROGRESS.md` for executed results and `PLATFORM_DECISIONS.md` for the remaining phone checks. Build success does not establish physical timing, tone audibility, battery performance or store approval.

## M2 testing notes

The same four required Gradle checks and connected-test command apply. `StorageIntegrationTest` uses isolated in-memory/file databases plus the exported v1 schema. `RoutineUiTest` enters the fixture through the actual editor, restores navigation/drafts and exercises reorder/settings/adaptive layout. Tests reset only the debug test app data; use a dedicated test device/emulator rather than a phone containing a routine you want to retain. The large-font test temporarily uses font scale 2.0 and landscape, then restores font scale 1.0 and unspecified orientation on the test emulator.

Screenshot checks create `repflow-m2-*.png` files in the test emulator's Download folder using Android's actual screen capture. Reviewed copies are retained under `docs/evidence/m2/`; these are not generated mockups. The M2 APK adds routine editing and saving. Its Start workout action stays disabled because production execution remains M3.


## M3 testing notes

M3 retains every pinned dependency version. BuildConfig is enabled for debug-only timing traces. Framework TTS/SoundPool need no additional Gradle dependency. Both unit and instrumentation tests load the supplied fixtures directly. The Room v1 schema is unchanged. The main manifest now contains the production specialUse service, TTS discovery query and implemented foreground/wake-lock/notification/haptic permissions; M0 debug service exclusion checks are historical.

Run the required four local checks and connected checks above. To isolate the new production UI tests:

```sh
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.repflow.app.PlayerUiTest
```

The suite uses a disposable debug installation and clears its routine/session/preferences between cases. Do not run it against personal saved routines. Android screenshots are captured to `repflow-m3-*.png` in the emulator Download folder; reviewed copies are retained under `docs/evidence/m3/`. Physical audibility, lock-screen timing and battery checks remain separate from emulator success. Never revoke permissions from inside an instrumented target process: Android can terminate that process. Configure runtime denial before launching it, or use the permission dialog from outside the target runner.

## M4 verification commands

All pinned versions, minimum/target SDKs and the two modules are unchanged. No new dependency is required for ownership ports, Android notification reads or the external Python standard-library driver.

```sh
JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home' ./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:connectedDebugAndroidTest --rerun-tasks
python3 -m py_compile tools/m4_lifecycle.py tools/m4_trace_report.py
```

The external driver requires the debug app and test APK installed, an explicit device serial/package, and the matching app APK path. It does not install packages, switch devices implicitly or clear data between termination/recovery. Optional setup replaces debug test data only when `--seed-test-routine` is supplied. See [M4_IMPLEMENTATION.md](M4_IMPLEMENTATION.md) for its exact invocation and [M4 evidence](evidence/m4/verification.md) for commands actually executed. Reboot additionally requires `--allow-reboot` and a designated test device. An ordinary connected suite skips this destructive setup helper; the driver invokes it explicitly before the scenario.

The first-launch smoke test expects a fresh disposable debug installation. After external lifecycle scenarios leave a saved checkpoint, uninstall only `com.repflow.app.debug` on the designated emulator before running the full first-launch suite. Do not clear/uninstall between the termination and recovery steps of a lifecycle scenario. This is test isolation, not an app clear-data feature.
