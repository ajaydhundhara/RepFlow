# Timing engine and audio contract

Version: 1.0 | Normative source for timing behavior

## 1. Ownership and clocks

`WorkoutEngine` is a pure Kotlin component in `:core:workout`. It has no dependency on Android, Compose, Room or TextToSpeech. A single service-owned coordinator supplies a monotonic Clock, schedules wakeups, serializes commands, persists checkpoints and executes audio/haptic effects.

Use Android `SystemClock.elapsedRealtime()` as the production clock adapter. It includes sleep and is appropriate for elapsed-time measurement [S04]. Do not use wall-clock dates for phase durations. Wall time is permitted for human-readable session start/end dates only.

A timer based on repeated `delay(1000)` and decrementing an integer is prohibited. Coroutines may schedule wakeups, but the source of truth is an absolute deadline:

```text
remainingMs = max(0, phaseDeadlineMs - monotonicNowMs)
displayedSeconds = ceil(remainingMs / 1000.0)
```

Engine scheduling should normally wake within 50-100 ms while an active interval is running. UI progress can interpolate using the same deadline. Never persist every tick or make an animation callback advance the workout. Android is not a hard real-time system; measured timing thresholds below are test targets, not universal platform guarantees.

## 2. Model

A WorkoutPlan has an ordered list of ExercisePlan values. Each exercise contains an ordered list of SetPlan values, each with its own positive rep target. Hold and rep-gap durations are per exercise in v1. The persisted set count is derived from the list; do not store conflicting independent counts.

Engine state contains session ID, plan snapshot, phase, exercise/set/rep indexes, phase duration, deadline while active or remaining duration while paused, completion counters, state revision and pause reason. Indexes are zero-based internally and one-based in user-visible text.

The runner accepts `Start`, `Pause`, `Resume`, `SkipRest`, `Stop`, `Tick`, `AnnouncementFinished`, `AnnouncementFailed`, `AudioFocusLost`, `AudioRouteLost` and `Interrupt` inputs. All are processed on one ordered queue. Start and repeated lifecycle events must be idempotent for the same session. Tag external commands with session ID and reject stale-session commands.

## 3. Phases

```text
IDLE
  -> ANNOUNCE_EXERCISE
  -> PREPARE_EXERCISE
  -> ANNOUNCE_SET
  -> HOLD
       -> REP_GAP -> HOLD                 [more reps in this set]
       -> SET_REST -> ANNOUNCE_SET         [more sets in this exercise]
       -> EXERCISE_REST -> ANNOUNCE_EXERCISE [more exercises]
       -> COMPLETED                       [last rep of last set]

Any non-terminal active phase -> PAUSED
PAUSED -> RESUME_COUNTDOWN -> saved phase
Any non-terminal phase -> CANCELLED after confirmed Stop
Interruption or recovery -> PAUSED(reason=INTERRUPTED)
```

Zero-duration preparation or rests transition immediately and produce no countdown. ANNOUNCE_EXERCISE and ANNOUNCE_SET are untimed introductions. The engine waits for the matching audio result, with a bounded 8-second timeout for an exercise introduction and 4 seconds for a set introduction. When voice is off, these states complete immediately. A timeout clears that speech, signals a nonblocking warning and proceeds with available tones/visuals. Every callback is tagged by session ID and state revision; late results cannot advance a newer phase.

Ordinary rep speech does NOT create an ANNOUNCE_REP state and never delays HOLD. The hold starts at the rep boundary whether or not the brief rep cue has finished. This is required to preserve the configured gaps exactly.

## 4. Boundary rules

At HOLD entry, set the active rep index and issue a rep cue. Do not yet increase completed reps. At HOLD exit, increase completed reps exactly once and persist that transition.

If more reps remain in this set, use one REP_GAP of the configured length, then the next HOLD. If this was the final rep, do not append a REP_GAP. If more sets remain, use SET_REST, then ANNOUNCE_SET for the next set. If this was the final set, do not append SET_REST. If another exercise follows, use the outgoing exercise's EXERCISE_REST, then announce and prepare the next exercise. If nothing follows, enter COMPLETED without any final rest.

A set is complete only when its full rep target has completed. An exercise is complete only when all its sets complete. A routine is complete only when all exercises complete. Skip-rest changes duration but never these counts.

For ordinary small scheduler delays, preserve ideal contiguous phase deadlines rather than starting every next phase at an already-late callback time. Resolve adjacent zero-duration states with a bounded loop. Emit only currently relevant cues; never burst old second ticks. If the scheduler has unexpectedly stopped executing for more than 2 seconds while it was expected to run, take the interruption path before awarding additional unobserved reps. This threshold is a proposed v1 product policy and must be tested on target devices.

## 5. Countdown and cue scheduling

The default mode speaks exercise names, set introductions and rep numbers, and uses a short tone for each remaining whole-second boundary during a hold. At HOLD entry, `Rep N` identifies the rep; at t=1,2,...,H-1 seconds, optional second cues correspond to H-1,H-2,...,1 remaining. At t=H, the hold ends with a distinct boundary tone. Do not speak zero as an extra second.

Example for a 5-second hold:

```text
t=0.000 : show 5, start hold, cue "Rep one"
t=1.000 : show 4, tick (or speak "four")
t=2.000 : show 3, tick (or speak "three")
t=3.000 : show 2, tick (or speak "two")
t=4.000 : show 1, tick (or speak "one")
t=5.000 : mark rep complete; boundary tone; enter next phase
```

`SPOKEN` mode substitutes concise spoken remaining seconds for hold ticks. There is only one speech stream. Rep cues and exercise/set introductions take priority over second cues. A second cue that conflicts with higher-priority speech or is more than 250 ms late is dropped, never accumulated. The screen remains authoritative. A 1-second hold may have only its rep cue and boundary tone. Long/slow voice output must not lengthen any hold or gap.

Rest countdowns display all seconds but cue only the last three by default. Exercise completion and set completion can be spoken during a nonzero rest. With zero rest, combine completion context with the next introduction instead of stacking phrases. Final completion is a dedicated cue. No sound should be replayed merely because the Activity recomposes or reconnects.

Use short bundled tones for low-latency boundaries. Android TTS supports initialization, utterance identifiers, lifecycle callbacks and resource shutdown [S05, S06]. Initialize it before relying on it and serialize callbacks onto the coordinator queue; callbacks can originate on multiple threads. Prefer an installed non-network voice. Arbitrary exercise-name pronunciation cannot be guaranteed; provide `Preview voice` in the editor.

Cancel stale speech and tones on Pause, Stop, SkipRest and session replacement. Use a cue identity `(sessionId, stateRevision, cueKind, secondIndex)` to prevent in-process duplication. Exactly-once audible speech across process death is not promised; recovery must not replay historical completion announcements.

## 6. Pause and resume

A deliberate pause records `max(0, deadline-now)` and the exact phase, after resolving any boundary already reached when the command is processed. It cancels timers/cues and persists the checkpoint. Pausing an announcement saves that announcement to restart rather than a speech offset.

Resume first performs a fixed 3-second countdown that does not consume the saved interval, then creates a new deadline `now + savedRemainingMs`. Resume of an interrupted HOLD uses the full hold duration, with its rep still incomplete. A deliberate pause retains partial hold progress. Resume of a paused announcement restarts that announcement. Pausing during RESUME_COUNTDOWN preserves the underlying saved phase; the next resume starts a fresh 3 seconds rather than nesting countdowns.

SkipRest is accepted only in REP_GAP, SET_REST or EXERCISE_REST while running. It follows the same destination rules as natural rest completion. A SkipRest arriving at or after the rest deadline is harmless and must not skip the next work phase.

Stop is terminal and idempotent. Persist partial results before releasing resources. No queued callback may resurrect a stopped session.

## 7. Persistence and recovery

Persist at session start, every logical phase boundary, deliberate pause, skip-rest, stop and completion. Store completion counters and phase position in one transaction. Never publish a durable completion that can disagree with the checkpoint. Storage failure pauses the session with a visible retry/stop choice; do not continue counting with uncommitted recovery state.

A checkpoint contains the immutable plan, phase/indexes, remaining interval at checkpoint, full phase duration, completion counters, session status and whether the state was deliberately paused. Do not restore an active deadline from a previous process or boot. A same-process UI recreation attaches to the existing live state; it does not invoke recovery.

After process death, a last `RUNNING` checkpoint becomes interrupted/paused. Preserve committed completed reps. An incomplete HOLD restarts in full on explicit resume. A rest/preparation phase resumes from its last committed remaining value; it may replay time since that checkpoint. Explain this conservative recovery, rather than pretending to know what the user did while guidance was unavailable.

## 8. Planned duration

For exercise i with sets s, reps r(i,s), hold h(i), rep gap g(i), set rest b(i):

```text
exerciseTimedSeconds(i) =
  sum_s [r(i,s)*h(i) + (r(i,s)-1)*g(i)]
  + (numberOfSets(i)-1)*b(i)

routineTimedSeconds =
  sum_i exerciseTimedSeconds(i)
  + numberOfExercises * preparationSeconds
  + sum_i_except_last restAfterExerciseSeconds(i)
```

Use 64-bit integers and validate before converting to milliseconds. Exclude untimed introductions and user pauses. Include only rests that actually occur. Actual session metrics separately track active elapsed time and paused time; do not infer them from the planned duration.

The fixture has first-exercise intervals of 68 seconds, second-exercise intervals of 11 seconds, one 20-second exercise transition and 10 seconds of preparation: 109 timed seconds and 10 reps.

## 9. M1 implementation clarifications

The pure engine uses an asynchronous persistence-effect/acknowledgement protocol: completion counters become published only after the matching atomic commit. Storage latency does not extend intervals; a stall over 2 seconds causes conservative pause before additional unobserved progress. Commands queued behind storage cannot suppress entry cues or bypass this interruption rule. Resume from a still-running published state cannot resume a later pause.

Known user/audio pauses retain observed progress; explicit unknown interruption is conservative even at a coincident deadline. Elapsed metrics retain checkpointed observations and exclude unknown process/scheduling gaps. Voice-disabled `SPOKEN` mode uses ticks. The final completion cue is bounded to 8 seconds for adapter resource cleanup. See [M1_ENGINE_CONTRACT.md](M1_ENGINE_CONTRACT.md) for the exact command/effect handshake, recovery validation and future adapter obligations; these clarify integration without changing configured phase durations or implementing Android adapters.
