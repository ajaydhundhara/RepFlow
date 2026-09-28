# Repository instructions for Codex

## Product and source of truth

Build RepFlow, a native Android timed exercise guide. Read docs/PRODUCT_SPEC.md, docs/TIMING_ENGINE_SPEC.md, docs/ANDROID_ARCHITECTURE.md, docs/UI_UX_SPEC.md and docs/ACCEPTANCE_TESTS.md before implementing their affected behavior. Follow the requested milestone in docs/BUILD_PLAN.md. Latest explicit user decisions override this proposal; document changes and update affected tests instead of silently drifting.

The timing specification is authoritative for phase boundaries. This is scheduled rep guidance, not physical motion detection. Never describe timed completion as verified movement.

## Required stack and scope

- Kotlin, Jetpack Compose, Material 3, stable Navigation 3, ViewModel/StateFlow, coroutines, Room and Preferences DataStore.
- Two initial modules: Android :app and pure Kotlin :core:workout.
- Constructor injection and a small AppContainer; no new DI framework without a concrete need.
- No WebView UI, backend, account, cloud AI, analytics, ads, camera, microphone or wearable integration.
- Use current compatible stable tools, pin exact versions and record them in docs/TOOLCHAIN.md. Do not blindly copy alpha documentation dependencies.
- Preserve existing repository instructions and user changes when integrating this pack into a nonempty repository.

## Timing invariants

- Exactly one active session and service-owned engine. ViewModels and composables never own workout timers or TTS queues.
- A monotonic deadline is authoritative, not delay(1000) decrement loops or wall-clock timestamps.
- Different sets may have different rep targets. Count a rep only when its entire hold completes.
- Rep gaps only between reps, set rests only between sets, exercise rests only between exercises. No cumulative trailing rests.
- Rep speech never extends holds or gaps. Drop late/overlapping second cues instead of buffering them.
- Exercise/set announcements are bounded untimed introductions. Revision-tag callbacks and commands; ignore stale work.
- Pause cancels cues and stores exact remaining time. Deliberate Resume adds 3 seconds of preparation before continuing.
- Recovery after unexpected process interruption is paused and conservative; never fast-forward unobserved reps or auto-resume after reboot.
- SkipRest must carry/check the expected phase revision so a late command cannot skip a different interval.
- Session plans are immutable snapshots. Persist completion and checkpoint state atomically.

## Android requirements

Prototype and justify the timer-first specialUse foreground-service route early. Play approval is not guaranteed. Do not disguise a timer as media playback, invent sensor permissions, use silent audio keepalive, or bypass platform restrictions. Do not add Media3 unless the architecture deliberately changes to genuine media playback and its contract is documented.

Foreground execution, CPU wakefulness and display wakefulness are separate concerns. Use bounded resource ownership, immediate cleanup and an active notification where permitted. Stop foreground execution/locks during long or deliberate pause as designed. Respect audio focus, media volume, DND and user notification choices. Never automatically resume exercise after audio interruption. No default battery-optimization exemption request.

## UI requirements

Simple home with Add exercise, ordered cards and a primary Start button; grouped exercise editor; uncluttered player with a large remaining-seconds display and separately labelled set/rep counts. Keep Pause visible. Support dark/light themes, large fonts, 48dp minimum targets, long names, correct insets and screen-reader semantics. No timer logic in animations; no distracting dashboard scope creep.

## Testing and workflow

Work one milestone at a time. Inspect before editing; make small reviewable changes. Add deterministic fake-clock regression tests for timing behavior. Run :core:workout:test, :app:testDebugUnitTest, :app:lintDebug and :app:assembleDebug after scaffold, plus connectedDebugAndroidTest when a device is available. Record exact runnable commands in TOOLCHAIN.md.

Do not mark a test passed without executing it. Do not fabricate screenshots, screen-lock tests, battery measurements, Play acceptance or installation success. Report missing SDK, emulator, device or credentials explicitly. Keep signing keys and personal device data out of commits. Do not weaken tests merely to match incorrect behavior.

At each milestone update PROGRESS.md with implementation status, test evidence, limitations and next action. Report changed files and acceptance IDs covered, then stop before the next milestone unless the user explicitly requested it. Fix contradictions in documentation/tests together with code.
