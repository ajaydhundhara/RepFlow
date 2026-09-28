# RepFlow - native Android application

Version: 1.0 | Prepared: 2026-09-09 | Working title: RepFlow

RepFlow is a local-first Android workout timer that announces exercises, counts scheduled repetitions, times each hold and recovery gap, and guides a sequence of exercises. It does not detect physical repetitions or assess exercise technique.

The repository now includes the M3 guided workout journey: routine editing/saving, the production service-owned engine, voice/tone/visual guidance, player controls, persisted summaries and basic conservative recovery. The disposable M0 timer has been removed. M4 lifecycle/device hardening and M5 release polish remain. See [PROGRESS.md](PROGRESS.md) for exact verification results, [M3_IMPLEMENTATION.md](docs/M3_IMPLEMENTATION.md) for ownership and recovery, [TOOLCHAIN.md](docs/TOOLCHAIN.md) for build instructions, and [PLATFORM_DECISIONS.md](docs/PLATFORM_DECISIONS.md) for physical-device/service limitations. Counts are guided repetitions, not measured movement.

## Read order

1. `docs/PRODUCT_SPEC.md`: scope, inputs, defaults and user-visible behavior.
2. `docs/TIMING_ENGINE_SPEC.md`: authoritative timing and command semantics.
3. `docs/ANDROID_ARCHITECTURE.md`: technology, storage, platform integration and permissions.
4. `docs/UI_UX_SPEC.md`: screens, visual design and accessibility.
5. `docs/ACCEPTANCE_TESTS.md`: testable requirements and release gates.
6. `docs/BUILD_PLAN.md`: sequenced implementation milestones.
7. `docs/SOURCES.md`: official platform references verified while preparing this pack.

`AGENTS.md`, `docs`, `prompts` and `fixtures` remain the implementation contract. `prompts/START_HERE.md` records the initial M0 brief; follow the milestone currently authorized by the user. No model identifier is hardcoded and the app needs no AI service or key.

## Decisions that must not be silently changed

- Android only; Kotlin, Jetpack Compose and Material 3; no WebView application.
- No account, backend, cloud AI, subscription, camera or movement recognition in v1.
- One editable routine containing ordered exercises; each set may have a different rep target.
- Exactly one active session and one authoritative timing engine.
- Configured rep gaps occur only between repetitions, never after the final rep of a set.
- Set rests occur only between sets. Exercise rests occur only between exercises.
- Hold timing is independent of speech latency; late countdown speech is dropped, not queued.
- Completed means a scheduled hold finished, not a verified physical movement.
- Screen-lock/background reliability is a release requirement, not assumed from emulator behavior.
- The timer-first foreground-service design uses a proposed `specialUse` declaration. Store acceptance is not guaranteed and must be validated early. Do not mislabel it `mediaPlayback` just to keep a timer alive.

## Included fixture

`fixtures/example-routine.json` contains two exercises and 10 scheduled repetitions. Its timed duration is 109 seconds, excluding spoken exercise/set introductions and user pauses. This is a test fixture, not a recommended workout.
