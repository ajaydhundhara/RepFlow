# M4 — lifecycle and interruption hardening

Scope: the existing guided workout journey, with Stage A engineering/emulator checks and a separate Stage B physical gate. No M5 work, dependencies, additional modules, database migrations or changes to domain timing rules.

## Ownership and control

`Ownership` gives each service instance a unique generation and explicit STARTING, ACTIVE, SUSPENDING and DISPOSED states. The application facade also tags explicit launches with a monotonically increasing request generation. Cancelling before attachment invalidates the request. Asynchronous service results are accepted only by their current owner; callbacks from disposed owners are ignored.

The service creates its coordinator only after audio readiness and snapshot loading. It checks cancellation after every suspending startup stage, including non-cooperative loaders. Cancel during initial persistence becomes an ordered engine Stop: guidance and resources are suppressed immediately, but committed state is reconciled before terminal presentation. The facade remains attached through actual Android destruction. A Resume/Repeat arriving during shutdown waits for detachment instead of reusing the dying service.

Cold notification Stop validates the stored session before promoting or changing presentation. Obsolete actions cannot replace a paused notification or create a fresh workout. Start/Resume are explicit visible actions. The manifest retains non-exported `specialUse`, `stopWithTask=false`, and `START_NOT_STICKY`; there is no boot receiver, automatic recovery runner or restart service.

## Storage and resources

There is still one engine, ordered command queue and checkpoint write in flight. Disposal cancels scheduler, consumer, write and reconciliation jobs and ignores late results, including stores whose write already committed. The next owner reads durable state rather than assuming cancelled I/O rolled back. Pending progress remains unpublished until acknowledgement.

Pause/Stop and detected observation gaps suppress cue/haptic effects immediately and release focus/wakefulness. A slow or uncertain write suspends guidance; retries reconcile durable session/checkpoint revision first. Exact-boundary completion still commits once; a simultaneous Pause now suppresses its audio, as required by immediate-output cancellation. This strengthens the previous coordinator test's audible-effect expectation without changing committed counters.

Execution resource acquisition is behind a small injectable port. The native implementation uses a non-reference-counted 60-second partial wake-lock lease renewed at 50 seconds. Acquisition failure pauses through the engine. Cleanup is idempotent; completion has an eight-second upper audio window. Foreground execution, CPU wakefulness and visible-window display wakefulness remain separate.

## Notifications and audio

On every Activity return, notification state is read from runtime permission, permission/app-op access, app-level notification enablement and channel importance. The UI no longer remembers denial as permanent truth. Permission denial leaves the in-app journey available.

Audio events distinguish focus loss from route disconnection. Both cancel audible guidance and deliberately pause with exact remaining duration; no focus gain/reconnection resumes. Visual-only mode acquires no focus. Local voice readiness is checked anew on Resume. TTS/SoundPool callbacks, preview results and owner warnings are guarded against disposal/replacement. Existing local-only voice selection, eight-second initialization, introduction watchdogs and media-volume/DND policy remain.

## External lifecycle driver

`tools/m4_lifecycle.py` requires a selected serial, exact debug package, local APK identity and termination mechanism. It checks the installed APK SHA-256. Optional `--seed-test-routine` explicitly replaces debug test data BEFORE the scenario. Its opt-in instrumentation seeder finishes before production playback starts. No instrumentation runs during termination, reopening or recovery.

The driver distinguishes same-UID SIGKILL, Android force-stop, Android system foreground-task Stop, and reboot. Reboot requires `--allow-reboot`. It preserves all app data across the interruption/recovery pair, copies a quiescent Room database/WAL into an ephemeral local directory for assertions, and saves only allowlisted phase/revision/count/remainder fields. Recovery must show Paused, require explicit Resume and show the existing preparation; it cannot add unobserved completion counts. Terminal cases must reopen the saved summary. Final force-stop is labelled cleanup, not confused with the scenario's mechanism.

Example (only on the designated debug emulator with both APKs installed):

```sh
python3 tools/m4_lifecycle.py --adb "$ANDROID_HOME/platform-tools/adb" \
  --serial emulator-5554 --package com.repflow.app.debug \
  --apk app/build/outputs/apk/debug/app-debug.apk \
  --mechanism process-death --phase HOLD --seed-test-routine \
  --output docs/evidence/m4/process-death-hold
```

Other phase options: PREPARE_EXERCISE, REP_GAP, SET_REST, EXERCISE_REST, PAUSED, COMPLETED. Keep `--seed-test-routine` off when preserving an existing manually configured debug routine; it must support the selected phase. Never aim this workflow at the release package.

A verified cold-process terminal case exposed a navigation gap: Room retained the completed checkpoint but a fresh Activity stayed on Home. The Activity now presents a newly discovered terminal summary once per saved navigation state. Back remains Home across rotation, and no engine or completion audio is created for the stored summary.

Actual results, captured screenshots and limitations belong in `PROGRESS.md` and `docs/evidence/m4/verification.md`. The physical checklist is `docs/evidence/m4/PHYSICAL_CHECKLIST.md`. Play specialUse acceptance remains unresolved.
