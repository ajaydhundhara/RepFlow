# M3 verification evidence — 2026-09-15

## Environment and provenance

Existing emulator-5554, Pixel_9a AVD, Android 16 / API 36, ARM64. No physical phone was connected. Tests use the disposable com.repflow.app.debug installation, real Room/DataStore and the production specialUse service. The foreground player test suite deliberately uses tones by default so installed-voice availability does not make the timing fixture dependent on a TTS vendor. A separate injected readiness failure covers the actual fallback UI; native preview/focus tests exercise Android adapter ownership and interruption.

The retained screenshots were captured during the successful 4m08s suite and subsequent manual denial check, before the final two resource-suspension guards; those guards do not change UI layout. All PNG files here are actual Android screencaps pulled from the emulator Download folder. They are not mockups. The named fixture screens come from PlayerUiTest; native app state and persisted summary are asserted before capture. The dark landscape captures use font scale 2.0 and a long Unicode exercise name. Tests restore font scale 1.0 and theme defaults afterward.

## Screens

- preparation-light: first fixture preparation, before a guided rep.
- hold-light: active first hold, separately labelled set/rep and remaining seconds.
- rep-gap-light: rest between repetitions, Skip rest available.
- set-rest-light: rest between sets, Skip rest available.
- exercise-rest-light: transition to the next exercise, Skip rest available.
- paused-light: frozen interval and Resume after durable pause/service cleanup.
- complete-light: committed 10/10 guided reps, 3/3 sets and 2/2 exercises.
- ended-early-light: cancellation summary after a partial first hold; no falsely completed rep.
- audio-unavailable-light: injected unavailable local voice before session creation; retry/tones/visual/settings choices.
- hold-dark-large-landscape: real long-name player at 200% fonts, scrolled to timer; Pause remains reachable in the fixed control row.
- recovery-dark-large-landscape: persisted deliberate pause reopened without a runner; explicit Resume remains visible.

All twelve PNGs were opened and visually reviewed. The first screenshot pass exposed an earlier-frame capture and oversized landscape control stack. Rendering synchronization and compact landscape controls were corrected before the final review. In a short landscape window, scrolling is required for all workout details; required controls remain fixed and reachable. This is scoped visual inspection, not a full small-device/tablet or TalkBack certification.

## Actual notification denial smoke check

Connected tests uninstall their disposable app at completion, so the final debug APK was explicitly installed successfully and opened normally. A default exercise named Notification test was created through the UI. Start showed the Android notification request; Don’t allow was selected. Package inspection confirmed POST_NOTIFICATIONS granted=false. Native guidance continued through holds and set rest with the in-app explanation visible. The additional notifications-denied PNG captures this actual state, not a simulated banner.

Pause changed the UI to Resume and service inspection returned no RepFlow service. End confirmation produced a persisted partial summary with 10/30 guided reps, 1/3 complete sets, 0/1 complete exercises and 83 observed active seconds. The active wake-lock section contained no RepFlow lock after ending. Notification permission was restored for subsequent manual testing. This smoke check does not claim a physical listening test or screen-lock/battery result.

## Test and build evidence

The final complete command passed in 4m08s: 41 core, 25 app unit and 27 emulator tests, zero failures/errors/skips; debug and unsigned release assembly passed. Lint reports zero errors and three existing version notices. See PROGRESS.md for exact executed commands and failed attempts; test-results.txt records the XML suite counts. The following complete run after resource-suspension guards also passed in 3m46s; full-emulator-suite.xml preserves its 27 actual testcase results without device logs/properties. The final targeted notification run passed in 12 seconds and verifies the additional session-specific Open intent and attachment assertion; final-notification-test.xml preserves that result. Its first attempt failed in test teardown because ActivityScenario matched the original launch Intent; restoring that test bookkeeping after asserting delivery fixed teardown without weakening behavior assertions. The final generated connected report therefore contains one targeted case; the full 27-case pass is preserved separately. Source changes are listed in source-changes.txt against the pre-M3 baseline. Generated test/lint reports remain under the app/core build directories. Debug transitions include intended versus observed monotonic boundaries, phase and revision; no exercise name or session payload is logged by the app.

Configured fixture timing is exactly 109 seconds in deterministic tests. Emulator elapsed time may include introductions, scheduling and interaction. No physical 30-minute timing percentile, battery number, audibility assessment or Play approval is claimed.

## Remaining external checks

Physical audio/local voices, notification denial on other Android versions, screen-lock/OEM background behavior, Bluetooth/headset/call handling, task swipe, force-stop/reboot and battery profiling remain M4. Full TalkBack listening and release performance checks remain outstanding.
