# Build plan for Codex

## Working method

Build one demonstrable milestone at a time. Keep the timing contract and tests beside the implementation. Review the diff and run the milestone's checks before moving on. Do not ask an agent to generate every feature, background behavior and polished screen in a single unreviewed change.

Because the developer has backend experience, begin with the pure state machine: plans are input data, commands are messages, phase transitions are business rules, and Android/UI are adapters. This allows learning Compose without coupling correctness to a new UI framework.

The root AGENTS.md supplies persistent project guidance to Codex [S18]. Focused issue-like tasks, relevant file paths and a configured test environment are useful practices described in OpenAI's engineering guidance [S19]. The selected development model does not belong in the Android runtime; this app needs no OpenAI API key.

## M0 - Toolchain and feasibility

Scaffold a native Android project with `:app` and pure Kotlin `:core:workout`, stable Compose/Material 3, Navigation 3 and a compatible version catalog. Record exact tool versions and Gradle commands in TOOLCHAIN.md. Render the empty home screen. Keep speculative framework dependencies out.

Implement a debug-only, disposable vertical slice for a user-started foreground WorkoutService with brief tones and a monotonic interval. Prototype the proposed specialUse declaration and notification actions. Verify screen-lock behavior on a real phone and record the foreground-service rationale and current distribution requirements in PLATFORM_DECISIONS.md. Do not claim Play approval before it exists.

Gate: app assembles and opens; the prototype demonstrates start/pause/stop and screen-off timing; limitations and physical-device test status are explicit. A purely emulator-tested build may proceed as a prototype but cannot satisfy the release background requirement. Remove or replace temporary duplicate timing code when integrating the real engine.

## M1 - Pure Kotlin engine first

Implement immutable plans, validators, duration math, phases, commands, effects, pause/recovery rules and fake clock. Implement E01-E26 tests that can run without Android; storage-related tests can use fake failures. Reuse the fixtures and boundary expectations.

Gate: deterministic tests pass, especially no trailing rests, unequal reps per set, exact pause/resume, stale SkipRest, TTS timeout, zero-duration transitions and no duplicated completion. No composable or Android dependency in the core module.

## M2 - Local data and exercise editor

Implement Room entities/transactions, preferences, immutable session snapshot creation and recovery checkpoints. Build home, add/edit/duplicate/delete and reorder interactions. Include same-reps versus custom-per-set behavior and inline validation. Export and test database schema.

Gate: a user can create the supplied two-exercise routine, close/reopen the app and recover identical values/order. Estimated timed duration is 109 seconds. No internet, account or backend is required. Integration tests cover U01-U06 and migration/storage behavior.

## M3 - Complete foreground user journey

Connect the tested engine to the service coordinator and the UI state facade. Build the player, preparation states, hold/rest progress, pause/resume, skip-rest, stop confirmation and summary. Add TTS, preview, tones, optional spoken seconds and fallback behavior. Remove the M0 temporary timer implementation.

Gate: the supplied routine runs end to end, counts 10 guided reps and has 109 configured timed seconds plus untimed introductions. Speech never drives hold duration. The player survives rotation and reconnection without duplicate cues or runners. Accessibility labels are present before visual polish.

## M4 - Android lifecycle and interruption hardening

Complete service notifications, paused-service shutdown/resume, audio-focus handling, headset disconnection, denied notification behavior, bounded wake locks, and conservative process-death/reboot recovery. Check resource cleanup on every path and stale PendingIntent protection.

Gate: the real-device matrix in ACCEPTANCE_TESTS.md is exercised with evidence; unsupported combinations are reported. Device tests cover screen lock, long pauses, force-stop, missing voice, airplane mode and notifications denied. The service-type declaration remains an explicit release decision.

## M5 - Visual polish and release candidate

Apply the UI tokens and both themes. Add restrained motion, stable timer digits, accessible reorder alternatives, responsive layout and correct insets. Capture the required screenshots and profile a release/profileable build on named devices. Address clipping, jank, battery and audio issues before additional features.

Create install instructions, a debug APK, and release build instructions. Prepare accurate data-safety/service declarations; keep signing credentials out of source control. Recheck current target-SDK and store requirements before submission. No unsupported claims about measured reps, health outcomes or universal background reliability.

Gate: all applicable acceptance tests pass, unresolved blockers are explicit, screenshots are reviewed, resource cleanup is verified and no out-of-scope features/dependencies have appeared.

## Expected repository checks after scaffold

Run from the repository root; finalize exact variants in TOOLCHAIN.md:

```sh
./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
./gradlew :app:connectedDebugAndroidTest
```

The second command requires a configured emulator or connected Android device. Physical audio/screen-lock tests still require hardware even when instrumentation passes. These commands have not been executed by this specification pack; no Android implementation is included.

## Reusable follow-on prompt

```text
Read AGENTS.md and the specifications relevant to milestone M<number>.
Inspect the current repository and PROGRESS.md before changing files.
Implement only that milestone. Preserve the timing and recovery contract.
Add regression tests before fixing a failing behavior.
Run the documented build, unit, lint and applicable device checks.
Review your diff for duplicate runners, lifecycle leaks and scope expansion.
Report changed files, requirement/test IDs covered, actual commands/results,
manual verification steps, environment limitations and remaining risks.
Update PROGRESS.md and stop before starting another milestone.
```
