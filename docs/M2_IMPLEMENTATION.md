# M2 data and editor contract

Implemented for the approved M2 plan. M3 player, TTS, production service coordination and recovery UI are not part of this milestone.

## Ownership and storage

The application AppContainer owns one lazily created Room database and one Preferences DataStore instance. Home/editor/settings ViewModels receive repository interfaces through constructor injection. Navigation 3 owns destination ViewModel/saved-state lifetimes; the Activity observes appearance separately. No UI/ViewModel creates a workout engine, timer or speech queue.

Room database version 1 contains routines, exercises, sets, sessions and checkpoints. There is one routine slot, explicit unique order per parent, UUID identity and cascading deletion only inside editable routine relationships and session/checkpoint relationships. Sessions have no foreign key to editable routines. Routine revision and all child writes change in one transaction. A failed write leaves the previous routine and revision intact; stale revisions produce a visible reload conflict.

Exercise metadata stores same-reps mode and the general reps value independently of the set list. It does not add a conflicting set count. Duplicate creates new exercise/set IDs and inserts after its source. Reorder requires the exact same unique ID set. Deleting the last exercise produces a valid editable empty routine, with workout execution still unavailable. The general core plan validator controls valid executable plans and configured duration limits.

The schema is exported under `app/schemas/`. M0/M1 shipped no database, so M2 tests new creation, exported-v1 schema compatibility and file reopening. No historical migration is claimed and no destructive migration fallback is enabled. Future schema changes must increment the version and add migration tests.

## Session repository handshake

`prepareSnapshot(sessionId, guidance)` loads a validated defensive plan copy and its routine revision without creating a runner or active database row. The future coordinator supplies captured guidance preferences. Initial `commit(checkpoints, expectedPreviousRevision = null, prepared)` checks the routine has not changed and there is no active session, then creates the session and checkpoint atomically. A unique nullable active-slot column enforces a single running/paused session even if competing callers reach the database.

Subsequent commit calls carry the last durable checkpoint revision. A batch must belong to one identical session snapshot, contain valid checkpoints and increase revisions. The final checkpoint and matching counters/metrics/status are stored together; intermediate zero-duration transitions do not create history rows. Immutable snapshot content cannot change. Decreasing completion counters, stale revisions and terminal resurrection are rejected. An identical final checkpoint returns `ALREADY_COMMITTED`, including a retry after an uncertain acknowledgement. Engine-local transaction IDs are not used as durable identities.

The future coordinator maps successful commit results to the matching M1 persistence acknowledgement. It must reconcile uncertain outcomes before reporting a definite failure. This repository does not dispatch engine commands or schedule work. Tests connect it to the real engine with a fake monotonic clock and inject actual SQLite transaction failures.

The app-only JSON codec uses explicit schema-versioned DTOs, stable enum names and UUID strings. No active monotonic deadline is encoded. Validation is shared through the extracted pure `CheckpointValidator`, preserving M1 recovery behavior. On load, duplicated row counters/status/metrics/revision are cross-checked against the decoded checkpoint. Unsupported/corrupt content returns an error and stays stored. Active checkpoint reads do not resume anything; M3/M4 will invoke the engine's paused conservative recovery through its sole coordinator. Retention is one recoverable session and the latest terminal summary, without a history screen.

Wall time is used only for human-readable database update/start/end dates. All interval semantics remain in the monotonic core engine.

## Editor, settings and milestone decisions

- A saved-state draft contains raw numeric strings, stable IDs, original revision and initial content for dirty checking. Rotation/restoration does not save the draft to Room. Save remains disabled for invalid fields, pending destructive confirmation, conflicts or active sessions. Failed saves retain input; reload of a dirty exercise draft requires Discard confirmation.
- Set-count text applies only on focus completion, IME action, explicit Apply, or a stepper action. Removing rows in custom mode requires confirmation. Turning same-reps mode back on requires confirmation when it would replace values. Increasing sets uses the general rep value and preserves existing IDs/values.
- Preparation is 0–30 seconds in Room; appearance is System/Light/Dark in DataStore. Other specified preferences are modeled with defaults (voice on, ticks, haptics off, screen awake on, no preferred voice) and remain hidden until M3. Missing DataStore keys resolve to those defaults; read errors are surfaced without silently replacing stored data.
- Home totals use the core validator's duration math. Portrait uses a fixed summary area; short windows or large fonts put that area in the scrollable list so controls remain reachable. Both drag and accessibility/menu moves persist on completion; failed reorder returns to durable order.
- Start workout is intentionally disabled with “Workout playback is coming soon.” No session is created through the M2 UI. Voice preview and additional playback settings are deferred to M3 as approved.
- The M0 debug service/timer sources are preserved unchanged. No new permissions, network feature, backup behavior, audio integration or production player were introduced.

## Coverage boundary

M2 covers U01–U06, repository enforcement for U08, and scoped U12 UI/adaptive checks. U11 has initial-schema groundwork only; a real version migration will be tested when one exists. E01–E26 remain covered by the unchanged M1 suite; Room integration additionally checks checkpoint pause/interruption recovery and failed completion writes. Actual phone audio, screen-lock reliability, TalkBack listening and release distribution are not established by this work. Exact executions and limitations are recorded in PROGRESS.md.
