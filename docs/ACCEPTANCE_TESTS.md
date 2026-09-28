# Acceptance tests and release gates

These are required tests to implement, not test results from this specification exercise. A passing build is not evidence of accurate real-device cues.

## 1. Deterministic engine tests

Use a fake monotonic clock and a fake cue player. Tests advance virtual time; no real sleeps, Android dependencies or physical audio in unit tests. Assert emitted state, effects and completion counts.

| ID | Given / action | Expected result |
|---|---|---|
| E01 | 1 set, 3 reps, hold 5s, gap 2s; introductions/preparation disabled | Holds [0,5), [7,12), [14,19); 3 completed reps at t=19; no final gap |
| E02 | 2 sets of 3 reps, hold 5s, gap 2s, set rest 30s | 68 timed seconds; one set rest, four rep gaps, no rest after final set |
| E03 | E02 with 5s exercise preparation | 73 timed seconds, excluding introductions |
| E04 | Sets of 10,8,6; hold 5s, gap 2s, set rest 30s, preparation 5s | 24 reps and 227 timed seconds |
| E05 | Supplied two-exercise fixture | 10 reps and 109 timed seconds; outgoing final exercise rest ignored |
| E06 | 1 rep in a set | No rep gap regardless of configured gap value |
| E07 | 1 set in an exercise | No set rest regardless of configured set rest |
| E08 | Rep gap, set rest or preparation equals zero | Direct finite transition; no extra displayed/voiced second |
| E09 | Pause 2s into a 5s hold; wait 60s; Resume | 3s resume preparation then exactly 3s of remaining hold; no completed rep while paused |
| E10 | Pause during an announcement | Resume countdown, then restart that announcement once with a new revision |
| E11 | Pause during resume preparation | Underlying saved phase preserved; subsequent resume starts a fresh 3s preparation |
| E12 | SkipRest during a rep gap | Next HOLD starts; completed reps unchanged by the skip |
| E13 | Delayed SkipRest from an old phase revision | Ignored; current HOLD or newer rest is not skipped |
| E14 | Double Start / duplicate notification tap | One session and one runner |
| E15 | Timer reaches a hold boundary as Pause arrives | Ordered processing yields exactly one consistent completion, never zero plus duplicate or two completions |
| E16 | Wall clock/timezone changes | No change to monotonic phase remaining time |
| E17 | Small late scheduler wakeups | Deadlines retain intended interval lengths without cumulative drift; stale ticks not replayed |
| E18 | Unexpected runner scheduling gap >2s | Interrupted/paused; no cascade of falsely completed reps |
| E19 | TTS announcement never completes | Bounded timeout, cancelled stale speech, visual/tone fallback and continued valid state |
| E20 | TTS callback for previous revision | Ignored; cannot advance current phase |
| E21 | Stop then late timer/audio callbacks | Terminal state remains terminal; no audio resurrection |
| E22 | Slow spoken seconds | Lower-priority cues dropped; hold/gap durations unchanged |
| E23 | Process interruption during an uncompleted HOLD | Recovery paused; committed reps preserved; current hold restarts in full on Resume |
| E24 | Deliberately paused persisted checkpoint restored | Exact saved remaining interval restored, unlike interrupted active recovery |
| E25 | Invalid, oversized or overflowing routine | Validation error before engine start; no integer wraparound |
| E26 | Completion and checkpoint transaction fails | Session pauses with error; does not continue counting with uncommitted recovery state |

Test every completion counter at boundaries, not just the final total. Test different repetition targets across sets, not only uniform plans.

M1 implementation mapping: `EngineAcceptanceTest` covers E01–E26 (E02–E04 and E06–E07 share parameterized test bodies). `EngineRegressionTest` additionally checks persistence acknowledgement races, queued stale callbacks, checkpoint consistency, all generated fixture checkpoints, audio interruptions and exact millisecond boundaries. `CoreIsolationTest` guards the Android-free runtime. See [PROGRESS.md](../PROGRESS.md) for actual executions and [M1_ENGINE_CONTRACT.md](M1_ENGINE_CONTRACT.md) for the fake-storage/adapter boundary. These are domain tests, not evidence that production Room or Android audio integration exists.

## 2. Persistence and UI integration

| ID | Scenario | Required outcome |
|---|---|---|
| U01 | First install | Add exercise is visible immediately; no login/onboarding blocker |
| U02 | Save, close and reopen | Names, set-specific reps, durations and order persist |
| U03 | Duplicate exercise | New IDs; copied settings; independent later edits |
| U04 | Reorder with drag and accessibility menu | Same durable order; engine follows that order |
| U05 | Reduce customized set count | Explicit discard choice; no silent loss |
| U06 | Invalid or empty numeric fields | Inline errors and disabled Save/Start |
| U07 | Active session reopened or screen rotated | Same phase/counters, one audio queue, no repeated introduction |
| U08 | Try editing during an active/paused session | Editing disabled; user can return to player or stop first |
| U09 | Stop from app, then dismiss confirmation | Workout remains paused, not silently running |
| U10 | Completion vs cancellation | Correct label and partial/full counters; no false workout-complete cue |
| U11 | Room migration with existing routine | All user data preserved |
| U12 | Light/dark, landscape, 200% fonts, long names | No clipped required fields or hidden Pause/Save actions |
| U13 | TalkBack and tones-only mode | Meaningful labels; no per-second focus theft or double narration |

M3 adds production coordinator/audio-policy tests and PlayerUiTest for U07–U10 plus scoped U12/U13 behavior. The real service runs the supplied fixture through Room and produces its persisted summary. Initialization failures, conservative recovery, stale actions, cue expiry and uncertain storage acknowledgement have adapter coverage. Existing M1 engine and M2 editor/storage tests remain. Exact successes, failures and limits belong in PROGRESS.md; this mapping alone is not a pass claim.

## 3. Real-device matrix

M2 implementation mapping: `RoutineUiTest` and the updated `HomeSmokeTest` cover U01–U06 and selected U12 layouts; `EditorTest` adds raw-input, draft, confirmation, conflict and failure cases. `StorageIntegrationTest` exercises actual Room rollback/reopening, snapshot/revision safety, active-session uniqueness, recovery and DataStore persistence. At M2, U08 was repository-tested only; M3 adds the production player and active-session controls. U11 is not a historical-migration pass: M2 creates the first database and validates its exported v1 schema. See PROGRESS.md for exact executed results.

Use at least one device near the chosen minimum SDK and one running the current stable Android release, plus at least one non-Google OEM device. Record manufacturer, model, OS build, app build, TTS engine/voice and battery mode. Use emulators for broad compatibility but not as the sole audio/battery evidence.

Test: screen locked for 30 minutes; switching apps; rotation; battery saver; wired/Bluetooth audio when available; headset disconnection; a call or other focus interruption; notifications allowed and denied; media volume zero; local TTS voice missing; airplane mode with and without an installed voice; process kill; task swipe; system foreground-task stop; force-stop; reboot; and deliberate long pause followed by Resume. Never assume these are equivalent lifecycle events.

For normal foreground and supported screen-off operation, target no duplicate/lost planned reps or unintended phase resets. On the chosen reference devices, target 95th-percentile phase-boundary lateness <=250 ms during an uninterrupted 30-minute test. Log intended versus actual phase transitions, not wall-clock speech length. Any >2-second scheduling discontinuity should produce the specified interrupted pause. Report these as measured targets, not guaranteed Android timing precision.

For UI, profile a release/profileable build and target at least 95% of frames within one refresh interval on a named 60 Hz reference device during routine scrolling and player animations. Also inspect startup, memory growth and responsiveness. This is a project target, not a claimed result.

For resources, verify no timer job, audio output or held wake lock remains after Pause/Stop/Complete; sample battery and CPU behavior during an active screen-off session and document findings. Do not invent a universal battery-per-hour promise.

## 4. Platform and distribution gates

P01: Foreground-service subtype, permissions and notification behavior documented and validated against the current official requirements. Store review approval cannot be inferred from an emulator test.

P02: Active service starts from a permitted user action and promotes promptly; no boot auto-resume or silent keepalive hack.

P03: Denied notification permission produces understandable UI and no crash. Do not assume foreground-service notification exemption unless using a genuinely qualifying media session.

P04: No unjustified camera/microphone/location/sensor/exact-alarm/storage permissions, network dependency, analytics or ad SDK.

P05: Data safety disclosures and service declaration accurately describe shipped behavior. Recheck target-SDK and store requirements at release instead of relying on a date-stamped specification.

P06: Signing credentials stay outside the repository. Produce a debug APK for testing and a properly signed release artifact only with authorized local credentials. Record how to install and verify it.

## 5. Completion report required from Codex

For each milestone report: changed files; requirements covered; commands executed with pass/fail; screenshots or trace evidence when applicable; environment limitations; unresolved risks; and the next milestone. `Tests not run: no connected Android device` is an acceptable honest limitation, not a pass. Do not fabricate benchmark measurements, screenshots, a passing Play review or installation success.

## M4 regression and evidence mapping

The approved M4 plan uses Stage A (engineering/automated/emulator) and Stage B (physical validation). Stage A success does not change the original hardware gate above.

- **E05, E14–E15, E18, E20–E26:** `CoordinatorTest` retains the 109-second fixture and adds first-write cancellation, late audio/reconciliation disposal, lost acknowledgement/destruction before and after commit, terminal persistence without replay, every stored fixture phase, unknown-write Stop, and immediate resource suppression when the engine reports a scheduling discontinuity. `OwnershipTest` covers generation invalidation, duplicate Start, launch rejection, owner replacement, startup destruction and commands while saving.
- **U07–U10, P02:** `PlayerUiTest` retains the service/Room fixture and adds cancellation during non-cooperative snapshot loading and first persistence, late route callbacks after Resume, resource failure and bounded final-audio disposal. Existing rotation/theme/reconnection and partial/full summary checks remain. A summary Back/rotation regression protects the cold-terminal navigation fix.
- **E09, E19–E24, U13:** typed focus/route interruptions, silent guidance without focus, a voice becoming unavailable before Resume, existing initialization timeout/offline voice/expiry policy tests, and preview cancellation. Physical speech audibility, DND behavior, real accessories and TalkBack remain hardware/manual checks.
- **P03:** native app/app-op status changes across Activity recreation and channel blocking are exercised; `OwnershipTest` checks status refresh even with a live owner. True runtime permission revocation/process termination belongs to external/manual checks, not an in-process instrumentation test that Android would kill.
- **E23–E24, U10:** `tools/m4_lifecycle.py` exercises explicitly selected process-death/force-stop/system-stop boundaries outside instrumentation. Its phase options include holds, preparation, all rests, deliberate pause and terminal summary. Consult actual per-scenario results; availability of a driver option is not a pass claim.
- **P01, P04:** reviewed unchanged specialUse manifest, two-module dependency boundary and absence of new permissions/dependencies. **P05/P06 release submission/signing and physical 30-minute precision/battery gates remain pending.** U11 continues to mean first-schema creation/reopening coverage only; no migration was introduced.

The opt-in `LifecycleDriverSetup` helper is intentionally skipped by ordinary connected suites. It only seeds a disposable debug installation when the external driver explicitly asks; it is not a recovery assertion. Exact totals, failures/fixes and evidence are recorded in `PROGRESS.md` and `evidence/m4/verification.md`.
