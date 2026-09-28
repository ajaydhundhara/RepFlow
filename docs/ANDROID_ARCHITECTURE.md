# Android architecture and technology decisions

Version: 1.0 | Date: 2026-09-09

## 1. Recommended stack

| Concern | Selection | Reason for this project |
|---|---|---|
| Platform | Native Android | Android-only scope and direct platform lifecycle/audio integration |
| Language | Kotlin | One language for engine, Android integration and UI |
| UI | Jetpack Compose with Material 3 | State-driven screens, accessible components and controlled animation |
| Navigation | Stable AndroidX Navigation 3 | Compose-first navigation for a new project [S03] |
| UI state | ViewModel, immutable state, StateFlow | State down, actions up; lifecycle-aware rendering [S01] |
| Concurrency | Kotlin coroutines and Flow | Serialized runner inputs and nonblocking persistence |
| Structured local data | Room with KSP | Routine/set relationships, transactions and migration testing [S07] |
| Preferences | Preferences DataStore | Small settings such as voice, theme and haptics [S08] |
| Speech | Android TextToSpeech | Named exercise/set/rep announcements without a cloud AI service [S05] |
| Tones | SoundPool with short bundled assets | Simple boundary/tick sounds; no media-streaming framework required |
| Background runner | User-started foreground WorkoutService | Owns the engine independently of the Activity |
| Dependency injection | Constructor injection plus a small AppContainer | Testable interfaces without a new DI framework in this small app |
| Build | Gradle Kotlin DSL, version catalog, Compose BOM | Reproducible compatible dependency choices [S02] |
| Tests | JUnit, kotlinx-coroutines-test, Room and Compose instrumentation | Deterministic engine tests plus real integration checks [S15] |

This choice is a project-specific recommendation, not a claim that Flutter or React Native cannot implement the app. Cross-platform tooling offers little immediate benefit while Android-only background, speech and notification behavior remains the main integration risk. Reconsider the tradeoff when iOS becomes a confirmed deliverable.

Use a proposed minimum SDK of 26, subject to verifying all selected dependencies support it. Choose current stable compile/target SDK and compatible stable tooling at scaffold time, then record exact versions. Do not copy alpha dependencies from documentation examples automatically. Never use dynamic `+` versions. Record Android Studio, JDK, Gradle, AGP, Kotlin, KSP and AndroidX choices in `docs/TOOLCHAIN.md`. Use the JDK supported by that AGP/Gradle combination. No unstable UI API is needed for the basic design.

## 2. Modules and dependencies

Start with two Gradle modules, not a large multi-module architecture:

```text
:core:workout                         # pure Kotlin JVM
  model/                             # plans, phases, state and commands
  engine/                            # deterministic transitions and duration math
  ports/                             # Clock and result/effect contracts
  test/                              # fake-clock tests

:app                                 # Android application
  ui/home/
  ui/editor/
  ui/player/
  ui/summary/
  ui/settings/
  ui/theme/
  data/db/
  data/preferences/
  data/repository/
  platform/audio/
  platform/service/
  platform/notification/
  platform/clock/
  di/
```

The app depends on the core engine; the core never depends on Android. A dedicated pure engine is justified by timing complexity even though a large use-case layer would be unnecessary. Use ordinary repositories and narrowly scoped interfaces rather than a generic base repository or a use-case class for every click.

```text
Compose screens -> ViewModels -> WorkoutController / repositories
                                 |
                                 v
                         WorkoutService coordinator
                                 |
                  single serialized WorkoutEngine
                       /             |             \
                 CuePlayer      Clock/Scheduler   SessionRepository
                    |                                 |
               TTS / tones                           Room
```

The service coordinator is the only live session owner. ViewModels do not own countdown jobs or audio queues. UI observes `StateFlow<WorkoutUiState>` with lifecycle-aware collection. When the service is not live, paused/recovery UI comes from the persisted checkpoint through WorkoutController. A restored screen never creates a second engine.

M1 supplies the pure engine and command/effect ports. The future coordinator must execute its asynchronous persistence acknowledgements and cue identities according to [M1_ENGINE_CONTRACT.md](M1_ENGINE_CONTRACT.md). It must not publish proposed counters before commit or create a second runner during attachment. Room/codec integration remains M2 and production service/UI/audio integration remains M3–M4.

M2 implements the Room/codec repositories and editor destinations described in [M2_IMPLEMENTATION.md](M2_IMPLEMENTATION.md). Routine revisions protect stale edits; editor metadata preserves same/custom rep mode; a unique active-session slot enforces the database invariant. The UI does not execute the engine yet. The schema/codec additions remain in `:app`; only shared checkpoint validation was extracted in pure core.

M3 connects these interfaces through the production service/coordinator and player. The M0 prototype is removed; see [M3_IMPLEMENTATION.md](M3_IMPLEMENTATION.md) for actual lifecycle ownership, persistence reconciliation and basic recovery. Earlier milestone descriptions above are historical integration boundaries.

## 3. Data contracts

Use UUIDs for identity and explicit order columns for ordering. Durations are whole seconds in user-editable persisted plans and 64-bit milliseconds in runtime engine state. Naming must make the unit obvious.

```text
RoutineEntity
  id, name, prepareSeconds, updatedAt

ExerciseEntity
  id, routineId, position, name,
  holdSeconds, repGapSeconds, setRestSeconds, restAfterSeconds

SetEntity
  id, exerciseId, position, reps

WorkoutSessionEntity
  id, planSnapshotJson, snapshotSchemaVersion, status,
  startedAt, endedAt, activeElapsedMs, pausedElapsedMs,
  completedReps, completedSets, completedExercises

SessionCheckpointEntity
  sessionId, revision, checkpointJson, checkpointSchemaVersion, updatedAt

UserPreferences in DataStore
  voiceEnabled, holdSecondMode, hapticsEnabled,
  keepScreenAwake, themeMode, preferredLocalVoice
```

Exercise/set writes and reorder operations are transactional. Foreign keys cascade within editable routines but must not erase immutable session snapshots. A single active-session invariant must be enforced inside a transaction and at the controller boundary. Treat RUNNING and PAUSED as active until completed or cancelled.

Persist a snapshot rather than retaining references to mutable ExerciseEntity rows. Store enum/string versions deliberately and migrate them. Export Room schemas and test migrations. Do not enable destructive migration fallback for user data. Retain the current recoverable session and the latest terminal summary in v1; a browsable history feature is deferred.

## 4. Background-service feasibility gate

The proposed runner is a timer-first `WorkoutService` with intermittent speech, not a music player. On platform versions requiring a foreground-service type, prototype the `specialUse` type and document its actual use case: an explicitly user-started, time-sensitive workout interval guide with visible progress, audible cues and immediate stop controls. Android defines specialUse for valid cases not covered by other types and requires a declared subtype; Play review evaluates the declaration [S09, S10]. This specification does NOT guarantee Play approval.

Do not mark this app `health` by inventing a sensor or activity-recognition requirement. Do not mark a silent timer `mediaPlayback`, or play silent audio, solely to keep it alive. `mediaPlayback` is for actual background audio/video playback [S09]. A future genuine guided-audio player could instead use Media3/MediaSessionService [S16], but that is an architecture change requiring its own verified playback model.

Before UI polish, implement a disposable vertical slice that proves: a user starts a session while the Activity is visible; the foreground notification is posted promptly; cues and intervals continue with screen locked; Pause/Resume/Stop work; the declared service type is justified; and battery/resource behavior is acceptable. Record evidence and current store declaration requirements. If that route is not suitable for distribution, explicitly revise the release scope or service design. Do not conceal the limitation or use a permission workaround.

## 5. Service lifecycle and notification design

Start from a visible user action. Promote the service immediately, before slow database, TTS or other initialization, observing the platform foreground-start requirements [S13]. The existing session snapshot must be identified by a stable ID. Use SDK-appropriate ServiceCompat calls and foreground type flags; do not pass newer flags indiscriminately on older devices.

Use an explicit, non-exported service and immutable, action-specific PendingIntents. Notification commands include session ID; phase-specific commands such as SkipRest also include expected phase revision. Reject stale commands and late callbacks. Keep all services in the normal app process for v1.

On deliberate pause, persist first, cancel scheduler/audio, release the CPU wake lock and abandon audio focus. The service may then leave foreground execution and stop itself, leaving an ordinary paused notification when permission allows. Resume recreates the runner from the deliberately paused checkpoint through an explicit user action, preserving exact remaining time. Do not leave a paused service and wake lock running indefinitely. This is different from recovery of a last-RUNNING checkpoint, which is interrupted and conservative.

On completion, cancellation or fatal failure, persist the appropriate terminal/paused state, cancel tasks, stop TTS and tones, release locks, abandon focus and stop foreground execution. Do not auto-start a workout on boot or after force-stop. `onDestroy` is not a reliable final save point; boundary checkpoints are mandatory.

An active low-importance notification shows exercise/set/rep and contextual controls. No full-screen intents or one-notification-per-second scheme. Normal completion notification is optional when permission is granted; the in-app summary and voice cue are primary.

## 6. Permissions

Declare only what the implemented features need, with API-level guards:

```text
FOREGROUND_SERVICE
FOREGROUND_SERVICE_SPECIAL_USE        # conditional on selected/validated service design
WAKE_LOCK                            # if background interval scheduling needs it
POST_NOTIFICATIONS                   # runtime request on applicable versions
VIBRATE                              # only for implemented haptics
```

For the selected specialUse design, declare the service subtype property describing the genuine timer use case. TextToSpeech service discovery requires the appropriate manifest queries entry on relevant target versions [S05]. No microphone, camera, contacts, location, body sensors, activity recognition, exact-alarm or broad-storage permission is needed by this design. Omit INTERNET from the application unless a later, explicit requirement changes this.

Request notification permission in context before the first session, not on an unrelated first-launch screen. Denial must not crash or block the in-app timer. Android permits starting a foreground service without notification permission, but still requires its notification; with denial, normal drawer visibility differs and foreground-service notices remain in Task Manager [S12]. Explain that notification controls may be unavailable. Never claim denial makes all background services impossible.

## 7. CPU, display and audio

A foreground service alone is not a guarantee that per-second callbacks run during CPU sleep. Evaluate platform-supported wakefulness handling [S11]. For this timer runner, use a bounded partial wake lock only while an active session needs reliable screen-off scheduling. Use timeouts, a watchdog and deterministic release paths. No wake lock during pause, after stop or while idle. Measure battery behavior on hardware; do not request exemption from battery optimization by default.

Display wakefulness is separate: apply keep-screen-on only to the visible, actively running player, and clear it when paused, ended or leaving that screen. Screen lock remains supported independently.

Use media-appropriate audio attributes with speech content type and respect audio focus [S14]. Pause voiced guidance on focus loss or headphone disconnection; require manual Resume after recovery. Do not override DND or increase the user's media volume. Offer a preview and a low/muted-volume warning. Mixing with music is deferred to avoid unpredictable v1 behavior.

TTS initialization and database work must not block the main thread. Service code also requires appropriate dispatchers; merely moving code into a Service does not make it a worker thread. Use one speech queue, cancellation and revision-tagged callbacks. Call TTS shutdown when the owning audio component is disposed [S05].

## 8. Performance and diagnostics

Stable UI models and item keys; no database writes every tick; no engine logic in composables; only progress/timer areas update frequently. Prefer built-in Material components and Compose animation APIs over video backgrounds or graphics-heavy effects.

Release logs contain error categories, revisions and timing lateness but not exercise names. Provide a debug-only timing trace with intended deadline, actual transition time, cue type and command ID for tests. Never report benchmark success without hardware/build details.

## M4 ownership refinement

The two-module structure and sole service-owned engine remain. `Ownership` supplies per-owner generation/lifecycle state; the application controller supplies launch generations, immutable presentation and observed notification status. Service launching, notification reads and bounded execution resources have small constructor-injected app-layer ports. No framework was introduced. Startup is cancellable through audio/snapshot reads and initial commit; the coordinator waits for durable acknowledgement before exposing committed progress. The controller detaches at actual service destruction, preventing reuse during shutdown. See [M4_IMPLEMENTATION.md](M4_IMPLEMENTATION.md) for interruption and recovery details.
