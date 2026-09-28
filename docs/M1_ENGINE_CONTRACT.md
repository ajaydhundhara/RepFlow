# M1 engine and adapter contract

Implemented 2026-09-09. This document resolves implementation details left open by the timing specification; its phase boundaries and product limits remain unchanged. No Android coordinator, storage codec, Room implementation or production audio player is part of M1.

## Ownership and input

Create one `WorkoutEngine(Clock)` per session. The future service coordinator owns that instance and feeds ordered `Command` values. The engine has no scheduler, thread, coroutine, audio object or I/O. Synchronized dispatch protects its state; it does not replace the coordinator's single ordered command/effect queue. Reattachment reads the same engine. A different session needs a new instance only after the previous session is terminal and its resources are released; the controller/storage layer must enforce the cross-instance active-session constraint.

`WorkoutPlan`, `ExercisePlan` and `SetPlan` are typed input values with ordered lists and UUID identities. Start validates and copies all input collections into an unmodifiable session snapshot; later caller edits cannot change live or checkpoint plans. Recovery makes the same defensive copy. Set counts are derived. Validation uses trimmed exercise names of 1–60 Unicode code points; duplicate names are allowed, duplicate exercise/set IDs are rejected. Numeric text parsing belongs to the future editor; the domain accepts only whole typed values and rejects invalid ranges before checked 64-bit duration arithmetic.

## Effects and atomic storage

Every input returns `EngineResult`: the currently published state, an ordered effect list and `awaitingPersistence`. Ticks can update derived remaining time without checkpoint writes. `currentState()` is a read and never advances a phase or generates audio.

1. A logical transition produces `Persist(transactionId, checkpoints)`. Zero-duration transitions and small scheduler catch-up can produce several ordered checkpoints in one batch.
2. The adapter atomically applies the entire batch, with matching counters and phase position. It may retain only the last checkpoint and corresponding summary in its single transaction; the intermediate values describe the transition path, not a browsable history requirement.
3. After commit, return `PersistenceSucceeded(sessionId, transactionId)` on the same queue. A definite transaction rollback returns `PersistenceFailed`. For an uncertain storage outcome, reconcile the transaction/revision before acknowledging; do not report failure after a successful commit.
4. Only the matching acknowledgement publishes transition counters, `StateChanged`, and terminal `Completed`/`Cancelled` effects. Repeated or stale acknowledgements have no effect. Use the final returned state for UI rendering; intermediate state effects support transition tracing.
5. Failure discards uncommitted progress, cancels cues and exposes a paused storage-error state. `RetryPersistence` commits the safe paused state; it never resumes automatically. Resume is disabled until retry succeeds. Stop also needs successful persistence before terminal confirmation.

While a write is pending, ticks need no replay; up to 64 ordinary commands wait in order. Cancellation requests also emit immediate `CancelCues`. Resume is accepted only for an already visible, non-error paused state with no pending transition out of pause, so an old running-state tap cannot resume a later interruption. The adapter must serialize writes, coalesce ticks and handle queue rejection/backpressure. It must report storage failure rather than leave a write hanging indefinitely. There is no core storage worker or timeout thread.

Write latency consumes real interval time. Deadlines are never moved to the acknowledgement time. A gap over 2 seconds pauses before further unobserved completion even when callbacks are queued. A rep observed at its boundary and subsequently committed remains completed; subsequent unobserved holds do not.

## Timing, audio and recovery decisions

- Active phase deadlines use injected monotonic milliseconds. The coordinator should feed wakeups every 50–100 ms; a delayed tick is only an observation, never a decrement instruction. Zero-duration transitions are bounded. No clock value is restored from another process.
- Exercise/set introductions use 8/4-second watchdog deadlines. Their actual elapsed time is tracked separately from the configured timed estimate. With voice disabled, they settle immediately.
- Cue effects contain session/revision/kind/second identity, due/expiry times and semantic content. The adapter renders/localizes text and checks current revision and expiry again before playback. It must return `CueFinished` for speech and the revision-tagged announcement result for introductions. These are separate concerns: ordinary rep/second speech completion never advances a hold.
- One speech reservation prevents overlapping seconds; late or skipped seconds never replay. `SPOKEN` with voice disabled falls back to ticks. `OFF` suppresses hold-second cues. Rest/preparation cues use the final three seconds. A final completion cue has an 8-second maximum window; the adapter must bound playback and release resources afterward. Completion context for the next introduction is available from committed state/counters; extra rest announcements are optional.
- Known user/audio pauses preserve exact observed remainder after reached-boundary resolution. Explicit unknown `Interrupt`, an invalid backward clock, or a scheduling gap over 2 seconds uses conservative interruption before awarding further reps. Audio loss pauses voiced guidance and requires explicit Resume; tones-only focus behavior remains the platform adapter's responsibility.
- Paused recovery preserves its saved interval, including an underlying interval paused during resume preparation. Recovery of an active hold restarts that hold in full; other active intervals replay their last committed remainder. Resume always adds a fresh 3 seconds. Terminal recovery never re-emits completion or historical cues.
- Checkpoints are schema-versioned values with no active deadline. Structural construction requires a session and no deadline; recovery additionally validates plan, position, phase duration, saved remainder, revision and counter consistency. M2 must handle decode/validation errors without destructive recovery.
- Active/paused elapsed metrics count observed monotonic time, including introductions/resume preparation as active time. They exclude unknown scheduling/process gaps; a new process retains checkpoint metrics without inventing downtime. They are not a measurement of physical movement.

## Verification and milestone boundary

`EngineAcceptanceTest` maps E01–E26 to 23 deterministic test methods. `EngineRegressionTest` adds 17 tests for asynchronous acknowledgement ordering, invalid checkpoints, exact interruption, audio command behavior, recovery, collection isolation and validation boundaries. The existing core isolation test remains. Both fixture JSON files are copied into test resources directly from the repository; the small fixture parser is test-only.

The M0 diagnostic timer remains isolated in the debug app and does not call this engine. M3 replaces that disposable timer when connecting the production coordinator. M1 introduces no app behavior, new modules or dependencies. Physical audio, foreground execution, CPU/display wakefulness, Room transactions and UI lifecycle integration are not certified by domain tests.
