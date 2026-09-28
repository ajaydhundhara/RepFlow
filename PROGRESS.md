# RepFlow progress

## Current milestone — M4

**Implementation is in place; final verification is in progress (2026-09-19). Physical validation is pending. M5 has not started.**

M4 adds generation-guarded service ownership, cancellable startup, shutdown/write reconciliation, observed notification status, typed audio interruptions, bounded cleanup and an external debug-device lifecycle driver. No dependency, module, Room schema or core timing change was introduced.

Verification found and fixed a cold-terminal navigation gap: a persisted summary was not shown on fresh reopen. A regression protects Back-to-Home across rotation. Final checks also cover callback disposal while waiting for queue capacity. External active-phase/deliberate-pause scenarios have passed; the corrected terminal scenario is pending its rerun. Exact final results will replace this in-progress section.

See [M4 implementation](docs/M4_IMPLEMENTATION.md), [physical checklist](docs/evidence/m4/PHYSICAL_CHECKLIST.md) and the actual logs under `docs/evidence/m4`.

## Historical milestone — M3

**M3 is implemented and verified on the available emulator on 2026-09-15. M4 has not started.** The saved routine now runs through a production service-owned coordinator, the existing deterministic engine and actual Room persistence. The fixture completion gate is **10 guided reps, 3 sets, 2 exercises and 109 configured timed seconds**, excluding untimed introductions and pauses. Both deterministic integration and the real emulator journey have passed this gate. These are scheduled guided repetitions, not measured movement.

### Implemented and reviewed against the approved plan

- Exactly `:app` and Android-free `:core:workout` remain. One service-owned engine, one ordered coordinator mailbox, coalesced 100 ms monotonic observations and one asynchronous checkpoint write. ViewModels/Compose render immutable state and own no workout clock or audio queue.
- Persist batches use existing Room transactions and durable session/revision identities. Published counters and summaries follow successful commit acknowledgement. Failed writes reconcile against storage; an unknown outcome suspends guidance and Retry reads before attempting another write. Resolution pauses conservatively. Initial snapshot conflicts, duplicate Start and active editing restrictions remain guarded.
- A real non-exported `specialUse`, `START_NOT_STICKY` service replaces the M0 prototype. It promotes before audio/storage setup, provides session-specific Pause/Stop notification actions and releases foreground execution, audio focus and bounded CPU wake locks when paused/ended. Display wakefulness belongs only to the visible running player. Startup cancellation closes setup resources without creating a session.
- Framework TextToSpeech selects installed local voices with an eight-second readiness bound. SoundPool plays two bundled short tone assets. Identified cues, expiry, one speech stream, bounded watchdogs, cancellation and coordinator callbacks preserve core timing. Audio focus/noisy-route interruptions pause without auto-resume. Audio setup failure offers retry, tones, visual guidance and speech settings. Preview uses the same adapter and closes on navigation/workout start.
- Home Start/Return to workout, production player, revision-tagged Skip rest, pause-first End confirmation, persisted full/partial summary and Repeat are connected through Navigation 3. PlayerViewModel handles running and terminal presentation in the same destination; it never recreates the runner to show a summary. Theme changes and rotation attach to existing state.
- Playback settings expose voice, second-cue mode, haptics, display keep-awake and local voice selection. They are locked while starting/active/paused and apply to the next session; appearance is immediate. Basic recovery distinguishes a live owner, deliberate paused checkpoint and interrupted active checkpoint. Resume/End are explicit, with three-second resume preparation and full restart of an unfinished interrupted hold.
- M0 timer/service/screen/store/resources and obsolete prototype tests are removed. Debug-only transition traces cover the single real engine; release traces exclude exercise/session content. No schema, checkpoint-format, core timing or dependency-version change was needed.

### Verification findings and corrections

The review found and fixed a real immediate-dispatcher scheduling race: marking a coalesced tick after delivery could leave it permanently marked when the consumer ran inline. A deterministic immediate-dispatcher regression and the real fixture now cover this. Additional fixes handle uncertain first-commit retries, pause after reconciliation, resource release during stalled storage, preventing wake-lock reacquisition while a pause write is pending, blocking new audible cues after focus release, cancellation during audio setup, failed restart presentation, native audio cleanup and compact landscape controls. Screenshots now wait for rendered state instead of capturing an earlier preparation frame.

An emulator rerun timed out during Resume because another application's notification took audio focus. RepFlow correctly paused. The test and product interruption policy were preserved; the following complete 25-test emulator run passed. Earlier instrumentation failures included a fixed-footer scroll selector, a premature notification-action query and an attempted in-process notification-permission revoke that Android used to terminate instrumentation. Permission denial is checked outside the instrumented process instead.

### Commands executed and exact results

All Gradle commands use `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'` from the repository root. Existing unchanged tests may be UP-TO-DATE; generated reports retain the actual earlier executions. No pass is inferred from compilation alone.

| Executed command/check | Result |
|---|---|
| `./gradlew :app:compileDebugKotlin` | PASS, exit 0, 5 seconds during initial service/audio integration |
| Required four checks plus `:app:compileDebugAndroidTestKotlin` | Initial cross-module smart-cast compile failure corrected with a local snapshot; subsequent PASS, 20 seconds |
| `./gradlew :app:connectedDebugAndroidTest` — early integration attempts | Failed on process termination, test selectors, premature notification query and the real tick-coalescing defect described above; not counted as passes |
| `./gradlew :app:testDebugUnitTest :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.repflow.app.PlayerUiTest` | PASS, four then-existing production player tests, 5m51s |
| Required four checks plus connected checks — expanded suite | Two failed unit-test attempts from an accidentally commented scheduler advance; corrected the test statement. Another full run had 24/25 emulator passes, one genuine external audio interruption during resume. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest` — next complete run | **PASS, exit 0, 3m36s; emulator 25/25**, plus unit/lint/build checks. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest :app:assembleRelease :core:workout:dependencies --configuration runtimeClasspath` — full run before the final resource guards | **PASS, exit 0, 4m08s. Core reports 41/41, app unit 25/25, emulator 27/27; 93 total, zero failures/errors/skips.** Debug and unsigned release APKs built. Core runtime is Kotlin stdlib 2.4.20 plus annotations 13.0 only. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest :app:assembleRelease` — after resource-suspension guards | **PASS, exit 0, 3m46s; 27/27 emulator tests and all unit/build/lint checks.** Full emulator case results preserved in `docs/evidence/m3/full-emulator-suite.xml`. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.repflow.app.PlayerUiTest#notificationPauseStopAndStaleActionCannotStopNewSession'` — final Open-intent change | First run failed only in ActivityScenario teardown (1m01s): notification delivery replaced the launch Intent, so the harness ignored DESTROYED. Kept all delivery/session/action assertions and restored the original test Intent afterward. **Rerun PASS, exit 0, 12 seconds, 1/1 targeted test plus all unit/lint/debug/release checks.** |
| `./gradlew :core:workout:test --rerun-tasks` | **PASS, exit 0, 2 seconds; all 41 core tests freshly executed.** |
| `adb devices -l`, `adb install -r app/build/outputs/apk/debug/app-debug.apk`, visible UI interactions, permission/service/power inspection and screenshot pulls | Emulator only; APK installation succeeded. Actual Android notification denial retained the journey and explanation. Pause removed the service; End saved 10/30 reps, 1/3 sets, 0/1 exercises in the manual test. No RepFlow wake lock remained. Twelve actual screenshots pulled and reviewed. The final debug APK was also reinstalled after the last test cleanup. |

Lint finished with **0 errors and 3 existing newer-version notices** (Gradle, AGP and Compose BOM); no unrelated upgrade or warning suppression was added. Release packaging retained two AndroidX native libraries without symbol stripping. A test-only own-app service inspection uses a deprecated Android API. The first manual launch found that connected-test cleanup had uninstalled the app; explicit debug APK installation succeeded, then the denial check ran. Parallel screenshot approval checks timed out; a single read-only retry succeeded, with no remaining approval block.

### Tests and acceptance coverage

- Existing **41 core tests** preserve E01–E26, millisecond boundaries, stale commands/callbacks, cue ordering, conservative recovery and Android isolation.
- **App unit: 25 tests** — 9 editor, 13 coordinator and 3 audio-policy checks: fixture, unequal set targets, zero rests, exact pause/resume and boundary completion, duplicate Start, stale Skip/callbacks, lost acknowledgements, unknown first-commit outcome, mailbox pressure, slow storage, introduction watchdogs, cue expiry and local-voice readiness.
- **Emulator: 27 tests** — 11 storage, 6 routine UI, 1 Home and 9 player tests. Coverage retains actual M2 Room/DataStore/editor/Home checks and adds the production fixture, rotation/reconnection, partial summary, dismissed End confirmation, Pause/Stop notifications, stale actions after Repeat, recovery, large-font dark landscape controls, injected unavailable-voice UI, Skip rest, native focus interruption, startup cancellation and native-preview cancellation.
- **U01–U06 retained; U07–U10 added; U12/U13 scoped emulator and semantics coverage.** U13 does not claim a physical TalkBack listening audit. P01/P02/P04 have manifest/platform review and emulator evidence; P03 has a manual actual-permission-denial pass; Play acceptance is not established. U11 remains real initial-v1 creation/reopen coverage, with no fictional historical migration.

### Files, dependencies and diff review

Source inventory: `docs/evidence/m3/source-changes.txt`. Architecture: `docs/M3_IMPLEMENTATION.md`. Platform rationale and install/check commands: `docs/PLATFORM_DECISIONS.md` and `docs/TOOLCHAIN.md`. Reviewed screenshots and trace provenance: `docs/evidence/m3/verification.md`.

All versions remain pinned at M2: Kotlin 2.4.20, Gradle 9.5.0, AGP 9.3.1, Compose BOM 2026.08.00, Navigation 3 1.1.7, Room 2.8.5, KSP 2.3.12, DataStore 1.2.1, serialization JSON 1.11.0, lifecycle 2.11.0 and coroutines 1.11.0. Framework audio adds no dependency. No DI/media/reorder framework or additional module was added.

This folder has no Git repository. Diff review compares the pre-M3 `/tmp/repflow-m3-baseline` copy, excluding build/cache/local files. Core source/tests, Room schema, fixtures, prompts and AGENTS.md are unchanged. Checked engine construction, timer ownership, main-thread storage, atomic publication, stale audio, resource shutdown, privacy and M3 boundaries. Wall-clock dates remain storage metadata only.

### Tests not executed, limitations and next action

- No physical Android phone is attached. Phone audio audibility/pronunciation, Bluetooth/wired/call behavior, physical screen-lock timing, battery/CPU profiling and OEM reliability remain unverified. Emulator success does not certify these.
- Full process kill, force-stop, reboot, task-swipe, foreground-task stop, long-pause and minimum/current/OEM device matrix remain M4. Basic checkpoint recovery, native focus loss and service cleanup have scoped tests.
- No complete TalkBack listening audit, release performance profile, signed release installation or Play submission/approval. The release variant is an unsigned build check only. `specialUse` distribution suitability remains an explicit release gate.
- Database v1 and unknown-data preservation remain; no new migration or repair/reset UI was introduced. No history, backend, accounts, analytics, AI, sensors or M4/M5 scope was added.

**Next milestone: M4 — lifecycle/device hardening, after authorization. Stop after M3.**

# M2 historical record

The following preserves the M2 handoff. Statements that M3 has not started refer to that earlier milestone.

## Current milestone — M2

**M2 is implemented and verified on 2026-09-14. M3 has not started.** RepFlow now creates, edits, duplicates, deletes, reorders and persists a routine. The supplied fixture can be entered through the UI and reopened with **10 guided repetitions and 109 configured timed seconds**, excluding untimed introductions. Start workout remains disabled with a playback-coming-soon explanation. The M0 physical-device feasibility gate remains open.

### Implemented and verified against the approved plan

- Exactly two modules remain: Android `:app` and pure Kotlin `:core:workout`. AppContainer owns application-scoped Room/DataStore/repositories; destination-scoped ViewModels expose immutable StateFlow state through Navigation 3. No DI framework or production runner was added.
- Room v1 stores ordered routines/exercises/sets, same-reps editor metadata, immutable session snapshots and versioned checkpoints. UUIDs survive edits; duplicate creates independent IDs immediately after the source. Routine revisions, complete-plan validation, active-session locks and transactions prevent stale writes and partial changes. Deleting the final exercise permits an empty editable routine.
- Session repository supports snapshot preparation, atomic checkpoint/counter commits, durable session/revision retry detection, stale/conflicting-write rejection and recoverable/latest terminal reads. A database unique constraint enforces one active session. Corrupt or unsupported content is preserved and reported. No monotonic deadline is serialized. The existing core checkpoint validator was extracted for reuse without changing engine timing.
- Grouped editor retains raw invalid numeric text, per-set targets and saved-state drafts; applies set count on confirmation/focus completion; confirms destructive set changes, same-reps replacement and unsaved navigation. Save is guarded against duplicate taps; failed writes retain the draft and conflicts offer reload.
- Home has explicit loading/error/empty states, cards, tap-to-edit, confirmed deletion, duplication, long-press drag and accessible/menu reorder, guided-rep totals and exact duration details. Preparation and System/Light/Dark appearance are editable. Future playback preferences have stored-key models/defaults without inactive controls.
- Adaptive scrolling, keyboard/system-bar insets and minimum touch targets are implemented. Final screenshot review corrected dark-mode status-bar contrast. Screenshots cover both themes, 200% fonts and landscape on the available emulator.
- M0 diagnostic service/timer sources and all existing M1 tests are unchanged. No Room or serialization types entered core. No production player, TTS, service integration, network feature or M3 behavior was added.

### Dependency versions

Kept Kotlin 2.4.20, Gradle 9.5.0, AGP 9.3.1, Compose BOM 2026.08.00, Navigation 3 1.1.7 and SDK settings. Added stable Room 2.8.5, KSP 2.3.12, Preferences DataStore 1.2.1 and serialization JSON 1.11.0; serialization compiler plugin matches Kotlin. Lifecycle 2.11.0 and coroutines 1.11.0 now support production ViewModels/storage. Full pinned versions and source links are in `docs/TOOLCHAIN.md`.

### Commands executed and exact results

Gradle commands ran from the repository root using `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'`. Counts were read from generated XML reports. Final JVM tasks may be up-to-date when their inputs were unchanged; they were actually executed in preceding successful runs.

| Executed command/check | Actual result |
|---|---|
| `./gradlew :app:compileDebugKotlin` — dependency compatibility | PASS, exit 0, 52 seconds |
| `./gradlew :core:workout:test :app:compileDebugKotlin` — first storage compile | Core passed; app compilation failed on nullable checkpoint revision access. Fixed the explicit null guard. |
| `./gradlew :app:compileDebugKotlin` — UI integration | PASS, exit 0, 11 seconds |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin` | PASS, exit 0, 34 seconds; 41 core and 18 app unit tests |
| `./gradlew :app:connectedDebugAndroidTest` — initial UI run | FAIL, 16/17 passed; drag test could not locate the handle in merged semantics. Corrected its selector to use the unmerged tree; kept actual drag/order assertions. |
| Same connected command after selector fix and schema test | PASS, 18/18 tests, exit 0 |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest` — with large-font checks | PASS, exit 0, 1m13s; 78 tests total. Later full run after layout/dependency cleanup also passed in 1m10s. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest :core:workout:dependencies --configuration runtimeClasspath` — final code verification | **PASS, exit 0, BUILD SUCCESSFUL in 1m32s. Core 41/41, app unit 18/18, emulator 19/19; 0 failures, errors or skips.** Lint 0 errors, 3 version-update warnings. Debug APK assembled. |
| Core runtime dependency report | Only Kotlin stdlib 2.4.20 and JetBrains annotations 13.0; no Android dependencies |
| `adb devices -l`, screenshot pulls and `adb shell settings get system font_scale` | Existing emulator-5554 available, no physical phone; five actual screenshots retrieved and reviewed; font scale restored to 1.0 |
| Baseline source comparison and static review | Debug sources, M1 tests, fixtures, prompts and AGENTS.md preserved; no UI timer, main-thread Room opt-in, destructive reset or extra module |

The final three lint warnings only suggest newer Gradle, AGP and Compose BOM versions; unrelated upgrades were intentionally deferred. Earlier unused-resource and window-height warnings were fixed. Build packaging reported unstripped AndroidX native libraries; no NDK feature was added. Initial sandbox-only ADB access failed, then authorized device access succeeded.

### Tests and acceptance coverage

- **Core: 41 tests** — existing E01–E26 acceptance/regression/isolation suite preserved.
- **App JVM: 18 tests** — 9 unchanged diagnostic timer tests plus 9 editor/ViewModel tests covering raw input, Unicode/exact duration limits, custom-set confirmations, same-reps changes, failed save/retry, duplicate Save, restored drafts, conflicts, preparation errors and Home read errors.
- **Emulator: 19 tests** — 11 actual Room/DataStore integration tests, 6 routine UI tests, updated Home smoke and unchanged diagnostic-service smoke. Includes first schema creation/reopen, fixture entry/reopen, duplication independence, both reorder methods, rollback, stale writes, concurrent session creation, checkpoint recovery/round trips/retries, unknown schema preservation, appearance persistence, rotation and large fonts.
- **U01–U06 covered** across UI and repository checks; U04 engine-order behavior follows the saved ordered snapshot and preserved core suite. **U08 repository restrictions only**, without player navigation. **U12 scoped emulator coverage**; no production Pause exists. **U11 initial-v1 creation/schema validation only**, because there is no prior database to migrate.

Evidence: `docs/evidence/m2/verification.md`, five real PNGs and `source-changes.txt`. Reports: `core/workout/build/reports/tests/test/index.html`, `app/build/reports/tests/testDebugUnitTest/index.html`, `app/build/reports/androidTests/connected/debug/index.html`, `app/build/reports/lint-results-debug.html`. Current debug APK: `app/build/outputs/apk/debug/app-debug.apk`.

### Files and review

Changes span dependency configuration, app wiring, Room/codec/repositories, Home/editor/settings/ViewModels, tests and the extracted pure checkpoint validator. Initial Room schema is exported. Toolchain, architecture, acceptance mapping, README and this progress report are updated; `docs/M2_IMPLEMENTATION.md` records storage/adapter decisions. Exact file inventory is in `docs/evidence/m2/source-changes.txt`.

This folder has no Git repository. Review used the pre-edit `/tmp/repflow-m2-baseline` copy, excluding build/cache/local files. Reviewed transaction boundaries, concurrency/revisions, snapshot isolation, corruption preservation, cancellation and application/ViewModel resource ownership. Removed redundant test dependencies, corrected a nullable checkpoint guard, corrected the drag-test selector, improved short-window layout and fixed dark status-bar contrast. No tests were weakened to match implementation behavior.

### Tests not executed, limitations and next milestone

- No physical Android phone was attached. Physical screen-lock timing, audio/Bluetooth/call handling, battery use, non-Google OEM behavior and Play `specialUse` suitability remain open from M0.
- No full TalkBack listening audit, smallest-device/API 26/API 37 matrix, OS process-kill/reboot recovery UI, signed release installation or release build was performed for M2. Saved-state restoration and actual database reopening are tested; that does not certify the later full process-death flow.
- Room has only version 1. Future schema migrations require real migration implementations/tests. Unsupported data is retained and reported; repair/export UI is deferred.
- Production workout execution, voice preview/TTS, foreground coordinator and recovery/summary screens remain unimplemented. Start cannot create a session during M2. The future coordinator must map committed checkpoint results to the M1 acknowledgement protocol and reconcile uncertain writes before retrying.

**Next milestone: M3 — production player, voice guidance and service integration, after authorization. Stop at M2.** M2's routine-creation/storage gate is satisfied on the available emulator; physical platform validation remains a separate outstanding gate.

# M1 historical record

The following preserves the M1 handoff. Statements that M2 has not started refer to that earlier milestone, not current status.

## Current milestone — M1

M1 is implemented and verified on 2026-09-09: deterministic workout domain engine in pure Kotlin `:core:workout`. **M2 has not started.** The Android app still exposes the M0 Home and disposable service test; the new engine is not connected to that prototype. The M0 physical-device feasibility gate remains open.

### Implemented

- Validated workout/exercise/set models with unequal per-set rep targets, UUID identity, immutable defensive session snapshots, explicit millisecond runtime fields, checked duration totals and all specified input limits.
- Explicit exercise/set introductions, preparation, hold, three rest types, pause, resume countdown, completion and cancellation phases. One injected monotonic Clock; deadline-based progression; bounded immediate transitions; no runner thread, sleeping/decrement loop, Android type or platform I/O.
- Reps commit only after complete holds; sets/exercises commit only after their full targets. No trailing rests. Exact deliberate pause, fresh 3-second resume, conservative scheduling/process interruption, revision-checked SkipRest and callbacks, idempotent terminal completion.
- Session-tagged commands and semantic cue/cancellation/warning/haptic effects. Bounded introduction timeout, cue identity/expiry, one speech reservation, late/overlapping second drops. Production TTS remains outside core and unimplemented.
- Versioned checkpoint values plus atomic persistence effect/acknowledgement protocol. Storage failures pause without uncommitted credit. Fake storage covers failure, retry, delayed/duplicate acknowledgements and queued command races; no database implementation added.
- 40 new deterministic tests: 23 methods covering E01–E26 plus 17 regressions. The original isolation test remains, for 41 core tests total. Both unchanged fixture files are loaded directly as test resources.
- Documented integration decisions in `docs/M1_ENGINE_CONTRACT.md` and aligned timing/architecture/acceptance/toolchain documentation. No dependency or version changes.

### Commands executed and exact results

All Gradle invocations used `JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'` from the repository root. Successful counts below were read from the generated XML reports, not inferred from task names.

| Executed command/check | Result |
|---|---|
| `./gradlew :core:workout:test` — initial compilation | PASS, exit 0; original 1 isolation test before new test sources were added |
| `./gradlew :core:workout:test` — acceptance suite | PASS, exit 0; 24 tests, 0 failures/errors/skips |
| `./gradlew :core:workout:test` — first race regression run | FAIL, exit 1; 39 tests, 2 failures: queued stale callback suppressed next introduction; queued commands bypassed long storage-stall interruption |
| Same core command after ordering fixes | PASS, exit 0; 39 tests, 0 failures/errors/skips |
| Same core command with checkpoint consistency regressions | FAIL, exit 1; 41 tests, 1 failure: contradictory paused checkpoint was accepted. Added validation without weakening the test. |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | PASS, exit 0; 41 core + 9 app unit tests; lint and debug assembly passed |
| `./gradlew :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest` — final code verification | PASS, exit 0, BUILD SUCCESSFUL in 17s; 41 core + 9 app unit + 2 emulator tests = 52 tests, 0 failures/errors/skips; lint 0 errors, 2 existing tool-version warnings; debug APK assembled |
| `./gradlew :core:workout:dependencies --configuration runtimeClasspath` | PASS, exit 0; only Kotlin stdlib 2.4.20 and JetBrains annotations 13.0 |
| `adb devices -l` | Existing emulator-5554 available; Pixel_9a AVD, Android 16/API 36, ARM64; no physical phone attached |
| XML report inspection | Core: acceptance 23/23, regression 17/17, isolation 1/1. App unit: 9/9. Emulator: 2/2. All failures/errors/skips zero. |

Lint still reports newer Gradle and AGP versions; the pinned M0 compatibility choice is unchanged. The connected tests exercise the existing Home and debug service, not production engine integration. No new physical timing/audio measurements or screenshots were taken for M1.

### Acceptance coverage and evidence

All **E01–E26** are implemented at the domain boundary, including fake storage for E26 and semantic fake audio for E19/E20/E22. E05 runs the supplied routine to exactly **109,000 ms**, with **10 guided reps, 3 sets and 2 exercises**; only the outgoing first exercise's 20-second rest is included. Counts are checked at hold/set/exercise boundaries, not only at completion. E04 checks 10/8/6 targets: 24 reps and 227 seconds.

Regression coverage includes exact-boundary pause/interrupt, zero-duration transitions, one-rep/one-set endings, storage acknowledgement ordering, stale callbacks and SkipRest, duplicate terminal commands, queued cancellation, audio pause, paused-rest skip rejection, terminal recovery without replay, every generated fixture checkpoint, malformed checkpoint rejection, snapshot isolation and exact 4-hour validation.

Local generated reports:

- `core/workout/build/reports/tests/test/index.html`
- `app/build/reports/tests/testDebugUnitTest/index.html`
- `app/build/reports/lint-results-debug.html`
- `app/build/reports/androidTests/connected/debug/index.html`
- Debug artifact: `app/build/outputs/apk/debug/app-debug.apk` (M0 UI/prototype behavior).

### Files created or changed

Created (9):

- `core/workout/src/main/kotlin/com/repflow/workout/model/Plans.kt`
- `core/workout/src/main/kotlin/com/repflow/workout/model/State.kt`
- `core/workout/src/main/kotlin/com/repflow/workout/engine/Protocol.kt`
- `core/workout/src/main/kotlin/com/repflow/workout/engine/WorkoutEngine.kt`
- `core/workout/src/test/kotlin/com/repflow/workout/EngineAcceptanceTest.kt`
- `core/workout/src/test/kotlin/com/repflow/workout/EngineRegressionTest.kt`
- `core/workout/src/test/kotlin/com/repflow/workout/EngineHarness.kt`
- `core/workout/src/test/kotlin/com/repflow/workout/FixtureReader.kt`
- `docs/M1_ENGINE_CONTRACT.md`

Modified (7): `core/workout/build.gradle.kts`, `docs/TIMING_ENGINE_SPEC.md`, `docs/ANDROID_ARCHITECTURE.md`, `docs/ACCEPTANCE_TESTS.md`, `docs/TOOLCHAIN.md`, `README.md`, `PROGRESS.md`.

The existing Clock, isolation test, application sources, manifests, version catalog, fixtures, prompts and AGENTS.md were preserved. Build outputs/caches are excluded from this source inventory.

### Review, limitations and next milestone

Reviewed engine source, full new tests and comparisons against the pre-edit M1 baseline. The folder still has no Git repository; no history was created. Review found and fixed the acknowledgement-ordering and malformed-checkpoint defects above. Core runtime dependency inspection confirms no Android, Compose, Room, ViewModel or TTS dependency. No UI timing, resource-owning jobs or new libraries were introduced. The M0 debug timer remains intentionally separate until M3 replaces it; it does not run the new engine in parallel.

Not executed for M1: physical-device screen-lock/audio/battery/lifecycle matrix, production storage integration/migrations, production service/player/TTS tests, release assembly/signing, IDE sync or store review. Hardware and platform integration are still required to establish background timing and resource cleanup. The existing emulator was reused and left available; no new emulator was launched.

Remaining risks: the future coordinator must faithfully serialize effects/commands, atomically acknowledge storage and reject expired cue playback; storage outcomes must be definite or reconciled before retry; a hanging write must be handled by its adapter. Checkpoint decoding/migration and cross-instance active-session enforcement remain M2. Actual TTS focus/latency, 2-second interruption policy on hardware, service shutdown and `specialUse` distribution acceptance remain M3–M4/release validation. Domain tests do not verify physical repetitions.

**Next milestone: M2 — local persistence and exercise editor, only after separate authorization.** M1's deterministic gate is satisfied; M0's physical feasibility limitation carries forward.

# M0 historical record

The following is the preserved M0 handoff. References to M1 not having started describe that earlier milestone, not the current status above.

## Milestone

M0 — Toolchain and feasibility. Implemented; final automated build/emulator checks passed. Physical-device feasibility remains unverified. M1 has not started.

## Implemented

- Exactly the requested initial modules: Android `:app` and pure Kotlin/JVM `:core:workout`.
- Stable, pinned Kotlin/AGP/Gradle/Compose/Material 3/Navigation 3 version catalog and checksum-verified Gradle wrapper.
- Empty Home with RepFlow, Your workout, explanatory text and prominent Add exercise. The button explains that editing is unavailable; no editor exists.
- Material 3 light/dark color schemes, typography and shape tokens, system appearance and inset-aware scrollable layout.
- Pure monotonic Clock port plus constructor-injected Android adapter through AppContainer. Core contains no workout state machine or Android dependency.
- Debug-only, non-exported `specialUse` WorkoutService and diagnostic Activity: explicit Start/Pause/Resume/Stop, fixed five-second monotonic intervals, bounded 30-minute run, short bundled tone, notification controls and traces.
- One service-owned timer; observable immutable StateFlow snapshots. Main-thread serialized commands/wakeups/callbacks; no Compose/ViewModel timers.
- Pause stops foreground execution and the service, cancels the scheduler/audio, abandons focus and releases the partial wake lock. Same-process Resume restores remaining time after three seconds. Old-session commands and released audio callbacks are rejected.
- Conservative scheduling-gap pause, explicit resume after focus/route loss, notification denial handling, media-volume/DND respect and bounded cleanup.
- Debug source-set exclusion: release contains no test service, probe timer, diagnostic Activity or tone asset.
- Cloud backup disabled and extraction exclusions established; no storage feature, network permission, analytics or signing secrets added.

## Actual checks and results — 2026-09-09

All Gradle invocations used `JAVA_HOME=/Applications/Android Studio.app/Contents/jbr/Contents/Home` from the repository root. See `docs/TOOLCHAIN.md` for portable setup and commands.

| Command/check executed | Actual result |
|---|---|
| `./gradlew :core:workout:test` | PASS: 1 JVM isolation test, 0 failures/errors/skips |
| `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | PASS: 9 probe unit tests; debug APK assembled; lint completed |
| `./gradlew :app:connectedDebugAndroidTest :app:assembleRelease` — first attempt | FAILED: Home passed; service UI test attempted a click before the new Activity's Compose hierarchy existed. Release task did not finish in this invocation. |
| Same command — second attempt | FAILED during test compilation: convenience wait API required experimental opt-in. Replaced it with the stable `waitUntil`/semantics API; did not opt in or weaken assertions. |
| Same command — third attempt | PASS: 2 instrumentation tests, 0 failures/skips; unsigned release APK assembled |
| `./gradlew -q :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` | PASS after backup-rule and import changes; exit 0 |
| `./gradlew -q :core:workout:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:connectedDebugAndroidTest :app:assembleRelease` — final rerun | PASS, exit 0: 1 core + 9 app unit + 2 connected tests, 0 failures/errors/skips; lint 0 errors; debug and unsigned release APKs assembled |
| Core `runtimeClasspath` dependency report | Only Kotlin stdlib 2.4.20 and JetBrains annotations 13.0; no Android dependencies |
| Release dependency and manifest/APK inspection | No preview artifacts or forbidden feature libraries found. No FGS/wake-lock/notification/INTERNET permissions or service in release. AndroidX's signature-protected internal receiver permission remains. Debug service/timer/Activity/tone absent from release APK. |
| `adb devices -l` | No physical phone attached; launched existing Pixel_9a AVD read-only without saving snapshots |
| Emulator installation/launch | `adb install -r` returned Success; launcher opened. An earlier standalone launch found the app absent after connected-test cleanup; reinstall resolved it. |
| Notification-denied/display-off smoke | Test started after selecting Don't allow. Service dump showed foreground type `0x40000000` (`specialUse`). Five captured display-off boundaries retained exact 5,000 ms intended spacing; lateness 37, 40, 61, 71, 72 ms. No physical precision claim. |
| Pause cleanup smoke | Service dump reported `(nothing)`; no active `RepFlow:TimingProbe` partial wake lock remained. Stop then returned to Home. |
| Visual inspection | Actual light Home and dark Home at 200% fonts inspected; required content/Add exercise visible without clipping on this emulator. |
| Final source/whitespace comparison | 48 source/evidence files created or changed; only README changed from the original pack. No whitespace errors with the official Windows wrapper's CRLF endings recognized. `git diff --no-index` exit 1 indicates source differences, not a test failure. |

The final lint report has **0 errors and 2 version-update warnings**: newer Gradle/AGP versions exist. The selected pair is deliberate and within the published Kotlin compatibility matrix. A KTX suggestion was fixed. Build packaging reported that `libandroidx.graphics.path.so` was included without symbol stripping; this is an AndroidX transitive library, not an added NDK feature. No NDK was installed to remove that informational packaging notice.

Initial sandbox-only attempts could not start ADB's local server or resolve artifact hosts. Retrying with the authorized build/device access succeeded. The system Java selector initially had no runtime; the already-installed Studio JDK worked. Gradle installed SDK Platform 37.0 using an existing accepted license.

## Automated coverage

- `CoreIsolationTest`: no Android, Compose, Room, ViewModel or TTS types on core test runtime.
- `ProbeTimerTest`: 9 tests covering duplicate Start, small-delay deadline preservation, late cue rejection, >2-second interruption, exact paused snapshot restoration with resume preparation, pause within preparation, boundary/Pause ordering, terminal callback safety and bounded finish.
- `HomeSmokeTest`: U01 empty-home/Add exercise smoke.
- `PrototypeSmokeTest`: visible Start, one live session despite duplicate/stale commands, actual interval progression, notification visibility, stopped service on Pause, explicit same-session Resume and Stop/notification cleanup.

These exercise prototype analogues of E14/E17/E18/E21 and parts of P01/P02/P03/P04; they do **not** certify the future production E01–E26 suite. U12 has limited screenshot evidence on one emulator. P01/P05 store approval and P06 signed release/physical installation are not passed.

## Device evidence and tests not executed

Emulator: Pixel_9a AVD, `sdk_gphone64_arm64`, Android 16/API 36, build `BE2A.250530.026.D1`, emulator 36.4.9.0 (build 14788078), ARM64, 1080×2424. It ran with audio output disabled; actual tone audibility was not measured. No physical Android phone was connected.

Evidence is under `docs/evidence/m0/`: actual Home/probe screenshots and a concise verification record. Raw system dumps were kept in ignored `.local/`, not included in source changes.

Not executed: 30-minute physical screen-lock timing matrix; API 26 and API 37 device testing; non-Google OEM testing; physical audio/headset/Bluetooth/call interruption checks; full lifecycle/force-stop/reboot matrix; long-pause hardware test; battery/CPU or frame-rate benchmarks; full TalkBack/landscape/small-phone matrix; Android Studio IDE sync; Play review; signed release installation. Missing-voice testing is inapplicable until TTS exists. Full engine/persistence/UI acceptance remains in later milestones.

## Known limitations and risks

- The M0 gate is satisfied only as a buildable emulator-tested prototype. Physical screen-off feasibility remains an explicit release blocker.
- `specialUse` distribution suitability and Play approval are unresolved. No alternate service-type workaround was used.
- The disposable probe loses state on process death and has no Room/DataStore checkpoints. It does not auto-resume. Same-process paused snapshots are diagnostic scaffolding, not production recovery.
- Tones require granted audio focus; focus failure pauses the test. Missing/failed tone loading permits visual timing with a warning. Production audio readiness, TTS and fallback UX are deferred.
- The ordinary paused notification opens the visible controls; Resume is an explicit tap there. Full production notification behavior belongs to M4.
- No editor, production workout state machine, player, persistence, summary/history, backend, auth, AI or motion detection exists.
- The installed Android Studio version is older than the recommended IDE for this AGP; CLI builds passed using its JDK, but IDE sync was not tested.
- The release APK is unsigned and intentionally lacks the debug feasibility service. It is not a release-ready workout application.
- Closing the read-only test emulator was blocked by automatic approval review after all checks finished: the workspace was out of credits. No bypass was attempted. The emulator may remain running; close it manually or refill workspace credits before retrying cleanup. The workout service itself was already stopped and its wake lock released.

## Final audit against the M0 request

| Requested items | Verified status |
|---|---|
| 1–3: Native RepFlow, exactly two initial modules, pure core | Implemented; settings, module dependencies and core isolation test inspected |
| 4–5: Compatible stable stack, version catalog and toolchain record | Implemented; versions recorded, build validated, no preview runtime artifacts found |
| 6–7: Initial Home and theme structure only | Implemented; Home test and actual light/dark large-font screenshots reviewed |
| 8–9: Disposable debug service, correct type and platform rationale | Implemented; emulator service/control/denial/screen-off smoke passed; physical screen-lock and Play suitability remain open |
| 10: Progress report | Implemented with successes, earlier failures, unexecuted checks, limitations and next milestone |
| 11–12: Minimal tests and all available checks | Final six-task invocation exited 0; 12 tests passed; debug/release builds and lint passed |
| 13: Diff review | Completed; removed unused library, verified one debug timer, no Compose timing/core Android dependency, and checked cleanup/release exclusion |
| 14: Completion report and stop at M0 | Results/artifacts recorded here and in handoff; no M1 implementation or prohibited feature added |

## Diff review

The input folder was not a Git repository. A read-only baseline copy of the original pack was retained outside the repository for comparison; no Git history was created. Review covers the full source additions, original-file preservation, resolved dependencies, release manifest/APK and whitespace checks.

Reviewed for unnecessary libraries (removed unused Compose test-manifest dependency), duplicate timing (one debug ProbeTimer only), Compose timing (none), core Android leakage (none), resource cleanup and milestone scope. The original AGENTS.md, specifications, prompts and fixtures remain unchanged. README now accurately describes the M0 scaffold.

Full source file inventory: `docs/evidence/m0/source-changes.txt`. Build products, SDK/JDK caches, local.properties, local diagnostic dumps and debug signing material are excluded from source changes.

## Next milestone

M1 — pure Kotlin workout engine and deterministic E01–E26 tests. The scaffold is technically ready for a separately authorized M1, with the physical M0 feasibility gate carried explicitly. No M1 work was started. Resolve relevant timing-contract ambiguities before implementing affected behavior, and replace/remove the temporary probe timer when integrating the real engine in M3.
