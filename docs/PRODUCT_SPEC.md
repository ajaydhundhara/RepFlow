# Product specification

Version: 1.0 | Date: 2026-09-09

## 1. Product outcome

A person opens the app, adds exercises, chooses sets and reps, sets hold and recovery durations, and presses Start. The app announces the current exercise by name and guides every scheduled rep, set and transition without requiring screen interaction during the workout.

The app is a timed guide, not a motion-sensing rep counter. Counters describe guided repetitions. No camera, wearable, microphone, AI model or health-data integration is required.

## 2. V1 scope

The first release provides a single editable routine with an ordered list of exercises; creation, editing, duplication, deletion and reordering; different rep counts per set; configurable hold, rep-gap, set-rest and exercise-rest times; exercise/set/rep voice cues; audible second ticks or spoken remaining seconds; pause, resume, skip-rest and stop; local persistence; a completion or partial-session summary; and an ongoing workout notification with controls when permitted.

Screen-off operation is required for the release build after the Android service feasibility gate passes. An early development milestone may be screen-on only, but must say so explicitly.

Multiple named routines, history dashboards, cloud sync, reminders, exercise videos, smartwatches, camera rep detection, social features, subscriptions and coaching recommendations are out of scope. No login or onboarding carousel precedes the home screen.

## 3. Home and routine behavior

On first launch show the app title, a short explanation and a prominent `+ Add exercise` button. Once an exercise exists, show its card and keep Add exercise visible. A sticky bottom area shows planned guided reps, estimated timed duration and `Start workout`. Start is disabled for an empty or invalid routine.

Saving an exercise persists it locally. Reopening the app restores the order and settings. Editing is disabled during a running or paused session, preventing confusion about which plan is executing. Stop the session before modifying the routine. Starting a workout creates an immutable copy of the plan; future template changes must not change an already-created session or its summary.

Only one active session is allowed. Double-tapping Start, reopening from a notification or recreating an Activity must never create another runner. Opening the app during a session goes to the existing player. Opening after interruption offers recovery, not a new automatic workout.

## 4. Exercise inputs

| Field | Proposed default | V1 validation | Meaning |
|---|---:|---|---|
| Exercise name | Empty | Trimmed; 1-60 characters | Displayed and spoken; Unicode supported |
| Set count | 3 | Integer, 1-20 | UI control that determines the number of SetPlan rows |
| Reps in each set | 10 | Integer, 1-200 per set | Initially copied to every set; individually editable |
| Hold per rep | 5 seconds | Integer, 1-600 seconds | Timed work interval, including movement when appropriate |
| Gap between reps | 2 seconds | Integer, 0-300 seconds | Recovery between consecutive reps within the same set |
| Rest between sets | 30 seconds | Integer, 0-600 seconds | Replaces the rep gap at a set boundary |
| Rest after this exercise | 30 seconds | Integer, 0-600 seconds | Used only when another exercise follows |

Routine settings: prepare before each exercise, default 5 seconds, allowed 0-30; voice guidance on; hold-second mode `TICKS` by default with `SPOKEN` and `OFF` options; haptics off; keep display awake on while the player is running; system light/dark appearance by default. Resume preparation is a fixed 3 seconds in v1.

V1 guardrails: at most 50 exercises and at most 4 hours of configured timed intervals per routine. Reject overflow safely using 64-bit arithmetic. These are editable product guardrails, not physiological limits. The UI must explain a violated limit rather than silently clamp a saved value.

Use steppers plus a numeric keyboard, not sliders alone. Seconds must be visible in labels. Empty, negative, decimal and out-of-range inputs show inline errors. A duplicate name is permitted because identity is a UUID, not the name. Duplicate exercise copies configuration but generates new exercise and set IDs.

Changing set count upward appends sets using the general reps value. Changing the general reps value affects all sets only when `Same reps for every set` is on. Turning that option off preserves existing values. Decreasing set count prompts before discarding customized removed rows. Save is atomic and disabled while validation fails. Leaving an unsaved editor offers Discard or Keep editing.

## 5. Session experience

Start performs local validation, creates a session snapshot, checks audio readiness and starts the user-visible runner. Audio setup failures must not strand the user: offer tones/visual-only mode and an action to open system speech settings. No workout begins without a deliberate Start or Resume action.

For each exercise: announce its name, run the preparation countdown, announce the set and its rep target, and run the hold/gap sequence. Each hold starts with a brief rep cue such as `Rep one`. A rep finishes when its full hold duration elapses. The last rep of a set leads directly to set rest or the next exercise transition, without an extra rep gap.

The player always shows exercise name, exercise index, set index, rep index, state label and remaining phase time. Show `Rep 3 of 10`, not an ambiguous standalone 3. Display completed guided reps separately from the active rep index.

Pause immediately freezes the phase and cancels queued cues. Resume gives a 3-second preparation countdown and resumes the exact remaining interval after a deliberate pause. Skip rest appears only for a rep gap, set rest or exercise rest. It does not mark any extra rep complete. Stop from the app pauses first and opens a confirmation dialog; cancelling that dialog leaves the workout paused. Stop from a notification ends immediately and saves a partial summary.

On completion announce `Workout complete`, display a calm success state and show completed guided reps, completed sets/exercises and elapsed session time. No extra rest is appended at the end. A cancelled session is labelled `Ended early`, not complete.

## 6. Notifications and interruptions

An active notification shows exercise name, set/rep position and Pause/Resume and Stop actions as applicable. Skip rest may be available as a contextual action. Tapping the notification opens the current session. Update only when useful, not every animation frame.

Switching apps, rotation and screen lock must not restart the workout. Headphone disconnection or loss of audio focus pauses a voiced workout and does not automatically resume when sound returns. Do not require phone-state permission to detect calls. Voice-free mode may continue without owning audio focus, but still observes explicit app and service interruptions.

After process death, system stop, force-stop or reboot, never assume the user continued exercising. On next launch offer a paused recovery checkpoint. An interrupted, unconfirmed hold restarts from its full duration; completed committed reps remain completed. The notification cannot guarantee survival of force-stop or device-specific process termination.

## 7. Local data and privacy

All routine and session data stays in app-private storage. V1 has no telemetry, ads, account or app-network dependency. Prefer a locally available TTS voice and disclose that installing a voice may require connectivity through system settings. The app remains usable with tones and visual cues when a local voice is unavailable.

Disable automatic cloud backup for v1 and document platform-specific device-transfer behavior; do not promise that this controls every OEM migration mechanism. Do not log exercise names or session content in release logs. Provide a settings action to clear local data, with confirmation and with active sessions stopped first.

## 8. Meaning of estimates

The displayed duration is an estimate of configured hold, rest and preparation intervals. Spoken exercise/set introductions and user pauses add wall-clock time. Label it `About X min` and disclose `plus brief voice introductions` in details. Do not pretend speech has a fixed duration.

Illustrative single-exercise case: 2 sets of 3 reps, 5-second holds, 2-second rep gaps, 30-second set rest and 5-second preparation = 73 timed seconds, plus exercise/set introductions. This is a behavior example, not workout advice.
