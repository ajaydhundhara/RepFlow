# M3 production foreground-service decision

Date: 2026-09-15. Status: implemented for M3; physical background reliability and Play acceptance remain unverified.

The production main manifest now declares the non-exported timer-first WorkoutService as specialUse with its real subtype explanation, FOREGROUND_SERVICE/SPECIAL_USE, POST_NOTIFICATIONS, WAKE_LOCK and VIBRATE. TTS discovery uses the platform queries intent. No INTERNET, mediaPlayback, sensor, exact-alarm or boot-resume permission/component is added.

Start/Resume are explicit visible-app actions. The service promotes before audio/database setup and uses START_NOT_STICKY. Active notifications show exercise and position, Pause and immediate Stop. Session-specific immutable action intents reject stale-session controls. Paused notifications open the visible player; Resume is an explicit in-app tap. Permission denial retains in-app controls; it does not exempt the service from supplying a foreground notification.

A service-owned coordinator feeds elapsedRealtime observations to the unchanged engine. The service owns bounded 60-second partial wake-lock leases and releases them on pause, terminal state or storage suspension. Display wakefulness belongs only to the visible running player. Audio focus, TTS, SoundPool and the noisy-route receiver are disposed with their owner. Completion output has an eight-second maximum; pause/stop cancel cues immediately and stop execution after persistence settles. Audio loss never automatically resumes guidance.

The service is a timed workout guide with intermittent cues, not media playback. specialUse remains the proposed distribution route and must pass Play review. No claim of approval, universal screen-lock precision or battery performance follows from the emulator tests. M4 owns the full physical interruption matrix. See M3_IMPLEMENTATION.md and PROGRESS.md for actual behavior and evidence.

Current official references: [service types](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use), [audio focus](https://developer.android.com/media/optimize/audio-focus), [notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission), [TTS lifecycle](https://developer.android.com/reference/android/speech/tts/TextToSpeech). Audio focus for this target requires a top app or foreground service. Speech initialization and callback identity never determine interval duration.

---

The following is the preserved M0 decision. Statements about debug-only behavior and no production service describe that earlier milestone.

# M0 foreground-service feasibility decision

Date: 2026-09-09. Status: debug prototype; release background feasibility and Play approval remain open.

## Actual use case and declaration

RepFlow is a user-started interval guide. Its timing continues while the display is locked, with visible progress and immediate pause/stop controls. M0 tests that execution route using a fixed five-second interval and a bounded 30-minute active run. It records timing signals, not reps, sets, exercise completion or user movement.

The debug manifest declares a non-exported `WorkoutService` with `foregroundServiceType="specialUse"` and `android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE` describing this actual use. The prototype is not media playback and does not use a media session, Media3, silent audio, sensor permissions or exact alarms. The release manifest has no prototype service or foreground/wake-lock/notification permissions.

Android 14+ requires the matching service type and type-specific permission. `specialUse` is the proposed fit for an eligible foreground use case outside the other types, with a subtype explanation; declaring it does not establish store approval. [Official service-type requirements](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use).

## Start, notifications and interruption

- Start and Resume are explicit taps in a visible Activity. The service promotes immediately before loading tone resources. API-specific flags pass `SPECIAL_USE` only on API 34+.
- Android restricts foreground-service starts from the background. The app catches startup/security failures and presents a retry message. There is no boot receiver, restart worker or automatic resume; the service returns `START_NOT_STICKY`. [Launch rules](https://developer.android.com/develop/background-work/services/fgs/launch), [background-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).
- The low-importance notification is silent and updates at useful five-second boundaries, not every display tick. Active actions are Pause and Stop. All service intents are explicit; PendingIntents are immutable and action/session-specific. Old-session commands cannot replace or stop a newer probe.
- Notification permission is requested only after Start on API 33+. Denial does not block the timer: a foreground notification is still supplied, but normal drawer controls may be unavailable. In-app controls remain available. This is not a media-session exemption. [Notification permission](https://developer.android.com/develop/ui/compose/notifications/notification-permission).
- Pause saves a same-process immutable snapshot, cancels the scheduler, releases audio/focus and the wake lock, leaves foreground execution and stops the service. An ordinary paused notification, when permitted, opens the visible controls. Resume then requires a tap, recreates the runner and adds three seconds before continuing the exact remaining interval. The paused notification intentionally opens controls rather than directly starting a background service.
- Stop ends the probe immediately, clears the notification and releases resources. There is no production stop-confirmation flow in this diagnostic screen.
- A scheduling gap greater than two seconds pauses conservatively without replaying missed signals. Focus loss or headset disconnection also pauses; focus gain never resumes. M0 has no durable checkpoint. Process death loses the disposable test; it never assumes continued activity or restarts automatically.

## Resource ownership

| Resource | Owner and bound |
|---|---|
| Interval logic | One service-owned `ProbeTimer`, using injected `SystemClock.elapsedRealtime()` through the pure Clock port |
| Wakeups | One Main-dispatcher coroutine waking every 100 ms; absolute deadlines, never integer decrement timing |
| Commands/callbacks | Main-thread lifecycle calls and Main-marshalled audio callbacks; no suspension inside a state transition |
| CPU wakefulness | Non-reference-counted partial wake lock while running, with a timeout of remaining active run + three-second preparation + five-second cleanup margin |
| Independent safety bound | Wake-lock timeout expires even if coroutine execution stalls; monotonic active-run deadline ends a normal run after 30 minutes |
| Display wakefulness | No keep-screen-on flag in this diagnostic screen; deliberately permits screen-lock testing |
| Tone | One SoundPool stream; bundled 80 ms mono PCM tone. Late cues over 250 ms are dropped |
| Audio focus | Requested after foreground promotion, abandoned on pause/stop/destruction; generation-tagged callbacks reject released resources |
| Audio route receiver | Registered only while running; unregistered on every cleanup path |
| UI | ViewModel observes StateFlow from the same-process snapshot store; owns no timer or audio object |

Foreground importance does not itself prevent CPU sleep. Wake locks are explicitly bounded and must be measured on hardware; the app does not request battery-optimization exemption. [Wake-lock guidance](https://developer.android.com/develop/background-work/background-tasks/awake/wakelock).

The tone uses media audio attributes and the existing media volume. It does not raise volume. It suppresses playback when Do Not Disturb is active or media volume is zero. Other apps' audio mixing is not tested; there is no speech integration in M0. [Audio-focus requirements](https://developer.android.com/media/optimize/audio-focus).

No Room, DataStore, network, TTS, haptics or production recovery was added. The only core source is the monotonic Clock interface; all temporary timer behavior is in `app/src/debug` and must be removed when integrating the M1 engine in M3.

## Local-data and distribution boundaries

Automatic cloud backup is disabled. Android 12+ extraction rules exclude app data from cloud backup and device transfer; OEM migration behavior outside those mechanisms cannot be guaranteed. No exercise/session data exists in M0. Signing keys are ignored and are not included in the source changes.

Play distribution still needs an accurate foreground-service declaration, description of the user benefit and interruption impact, and demonstration material where required. Current policy requires eligible foreground work to be user initiated/perceptible and stoppable. M0's debug result is technical evidence only; it is not a Play decision. Recheck the actual shipped service and target-SDK policy at release. [Play foreground-service declarations](https://support.google.com/googleplay/android-developer/answer/13392821).

Open questions: will Play accept this timer-first subtype; does screen-off execution meet the timing target on the supported OEM matrix; and is battery/resource cost acceptable? If the route fails, revise scope or design explicitly. Do not change the service type merely to evade restrictions.

## Physical verification still required

Use a phone near API 26, a current stable Android phone and at least one non-Google OEM. Record manufacturer/model, OS build, APK version and battery mode. M0 has no TTS engine/voice to record.

1. Install the debug APK; start from the visible test screen. Verify the initial short tone, low-importance notification and working Pause/Stop actions.
2. Lock the display for the bounded 30-minute test. Collect the debug trace; compare intended and actual boundaries. Target p95 lateness <=250 ms; do not infer audible latency from the trace.
3. Repeat with app switching, rotation and battery saver. A >2-second gap must yield interrupted pause, not a burst of old tones.
4. Pause from the app and notification; leave paused for an extended period. Verify no foreground service, test wake lock, scheduler or tone remains. Explicit Resume should add three seconds and preserve interval remainder.
5. Test notification denial and channel disabling, muted volume, DND, wired/Bluetooth disconnect and audio-focus loss. Verify understandable in-app controls and no automatic resume.
6. Test Stop, natural finish, task swipe, process kill, system foreground-task stop, force-stop and reboot separately. M0 must not auto-restart. Durable paused recovery is deferred.
7. Sample battery/CPU while active and after cleanup. There is no claimed battery-per-hour result.

Useful diagnostic commands (replace SERIAL; capture only this test application's data):

```sh
adb -s SERIAL logcat -v threadtime -s RepFlowProbe
adb -s SERIAL shell dumpsys activity services com.repflow.app.debug
adb -s SERIAL shell dumpsys power
```

The emulator is useful for integration and short lock smoke checks. It cannot supply the physical audio/battery evidence or satisfy the full release background requirement.

## M4 ownership and interruption policy (2026-09-18)

Explicit Start/Resume launch requests carry a generation; a disposed service cannot publish readiness or restart guidance. Pause/Stop suppress output and release focus/CPU resources immediately, then the service finishes shutdown after storage settles. This approved policy supersedes older wording implying a foreground service must disappear before a pending checkpoint transaction can settle. Unknown writes are reconciled, never presumed rolled back.

Current launch paths remain visible Activity actions and session-specific notification controls. Android 12+ restricts background foreground-service launches; failures are surfaced as retryable errors rather than bypassed. See [Android foreground-start restrictions](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start), checked 2026-09-18. No boot receiver or automatic resume is added.

System foreground-task Stop removes the process without a lifecycle callback; recovery uses already committed checkpoints, not an onDestroy save. The external driver separately tests `cmd activity stop-app`, force-stop and same-UID process kill. See [Android user-initiated foreground-task Stop](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping), checked 2026-09-18. Reboot is opt-in only.

Notification permission, app/app-op availability and channel state are observed again on Activity return. Audible focus/route interruptions preserve exact remaining time and never auto-resume. Silent visual guidance does not acquire audio focus. Wake-lock leases remain bounded to 60 seconds with explicit release; completion audio is bounded to eight seconds. Debug diagnostics exclude names, IDs and session contents.

The Stage A/Stage B evidence split is documented in [M4 implementation](M4_IMPLEMENTATION.md). Emulator checks do not certify hardware screen-lock precision, battery behavior, accessory routing or OEM survival. Play specialUse approval remains unresolved; no mediaPlayback substitution or battery exemption request is introduced.
