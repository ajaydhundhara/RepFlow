# M3 production workout integration

## Ownership

Exactly two modules remain. The unchanged pure Kotlin engine owns phase progression and all counters. The new app-layer WorkoutCoordinator owns one engine, a bounded command mailbox, a coalesced monotonic observation scheduler and one asynchronous checkpoint write. WorkoutService owns that coordinator and Android resources. AndroidWorkoutController holds only a state facade and a service-owned command endpoint. Activity/ViewModels never construct an engine or own a workout timer.

Main.immediate is the production serialization dispatcher. Tick coalescing marks a tick before attempting delivery because a suspended receiver can run immediately inside trySend; marking afterward would incorrectly latch the flag. The immediate-dispatcher regression and real fixture run cover this behavior. At most 64 commands are buffered, with one already handed to the receiver. Full-mailbox requests return an explicit busy result. Audio callbacks and persistence acknowledgements suspend for mailbox capacity rather than disappearing.

The scheduler observes elapsedRealtime every 100 ms while running or awaiting a write. Core deadlines, not scheduler delays, decide remaining time and boundaries. UI renders remaining time and progress from published engine state. Debug phase traces include previous intended deadline, observation time, phase and revision; release logging excludes session content.

## Storage protocol and recovery

Start first checks audio readiness, then prepares a validated immutable plan/guidance snapshot. Initial commit rechecks the routine revision. The controller blocks duplicate starts, and Room independently enforces the single active-session slot. Every Persist batch commits its final checkpoint and matching counters atomically; only the matching acknowledgement publishes progress. Engine transaction IDs never replace durable session/checkpoint revisions.

A write failure triggers a read to distinguish a lost acknowledgement from a rollback. Identical durable checkpoint content is acknowledged as committed. If the read also fails, guidance stays suspended, no replacement write is issued, and Retry checks the outcome again, including an uncertain first session commit. A resolved nonterminal write is interrupted and durably paused before further guidance; retry never resumes disposed audio. A still-running write is never cancelled and presumed rolled back. A write taking over two seconds suspends cues/wakefulness and exposes a warning; when it settles the engine enforces its conservative interruption policy. Retry after a definite failure commits the safe paused state and does not resume automatically.

A live service is reattached directly. When none exists, the controller presents stored recovery data without creating an engine. Resume or End explicitly starts a service, uses Command.Recover and commits recovery before the requested action. A deliberate pause preserves exact remainder; an active interrupted hold restarts in full. No old monotonic deadline is restored. Malformed stored data remains stored and blocks unsafe replacement. Terminal state is durably committed before summary presentation; reload reads the latest terminal checkpoint without replaying completion cues.

The v1 Room schema, checkpoint format and core timing implementation are unchanged. Full OS process-death/reboot/OEM validation remains M4.

## Audio and platform resources

The production service is non-exported, user-started, START_NOT_STICKY and declared specialUse. The notification is promoted before asynchronous preparation. Cancel start/notification Stop can cancel pending audio initialization without creating a session, and closes acquired resources. Active Pause/Stop intents carry session identity; old-session actions cannot operate a newer engine. The paused notification opens visible controls; explicit Resume restarts execution from its checkpoint. No boot receiver, exact alarm, network permission, silent keepalive or mediaPlayback declaration was added.

AndroidCuePlayer owns TTS, SoundPool, audio focus, the noisy-route receiver and playback watchdogs. TTS readiness has an eight-second bound. Only installed non-network voices are selected: saved local ID first, otherwise a local voice matching the app language. Tones load with a two-second readiness bound. Setup failure offers Retry voice, tones, visual-only guidance and system speech settings before a session begins. In-session speech failure cancels that utterance and signals the matching introduction failure; available tones/visuals continue. Expiry controls when a cue may start, not how long a spoken second may sound. Phase cancellation and watchdogs bound ongoing playback.

One identified speech request is active at a time. Lower-priority overlapping/expired seconds are dropped; playback callbacks cannot advance an unrelated phase. Native speech failure, missing callback and completion timeout release reservations. Final completion output is bounded to eight seconds. Preview uses the same audio adapter with exclusive ownership, is unavailable during active/paused sessions and closes on navigation/start. Local-voice selection and readiness policy have pure tests; physical pronunciation and audibility require hardware.

Audible guidance respects media volume, DND and audio focus. Loss of focus or a noisy route pauses audible guidance (including tones); focus gain never resumes it. Visual-only mode obtains no audio focus. Display keep-awake applies only to the visible running player. A partial CPU lock is acquired in bounded 60-second leases and renewed only by a live active coordinator; it is released on pause, stop, storage suspension and completion. A pending pause write cannot reacquire it from the last published active state, and the adapter rejects new audible cues after focus has been released. Pause closes scheduling/audio and leaves foreground execution after storage settles. Resource shutdown does not depend on onDestroy saving state.

## User interface and scope

Home starts valid saved routines or returns to an active/paused workout. Player phase labels, timer, set/rep counts and completed guided reps are separate. Pause remains visible; landscape uses a compact control row. Skip rest submits the displayed revision. End pauses first, and dismissing confirmation leaves the workout paused. Notification Stop bypasses confirmation and saves a partial summary. Summary distinguishes Workout complete from Ended early and displays committed counts and observed active time. Repeat explicitly starts the current saved routine as a new session.

Playback preferences are persisted and locked during active/paused sessions; appearance remains immediate. Settings changes apply to the next session. Timer semantics are queryable rather than a live region that interrupts TalkBack every second. No history, clear-data workflow or M4/M5 feature expansion was added.

The M0 timer/service/activity/store and their obsolete tests are removed. Production tests replace the diagnostic coverage. Physical background reliability, the full accessibility/device matrix and Play approval remain separate gates. Exact test runs and reviewed evidence are recorded in PROGRESS.md.
