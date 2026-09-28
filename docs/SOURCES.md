# Official references

Checked while preparing this specification on 2026-09-09. These sources support platform facts, not the project's proposed defaults, limits or test targets. Recheck version and distribution requirements at implementation and release. No exact latest library version is asserted by this pack.

## S01 - Android architecture recommendations
https://developer.android.com/topic/architecture/recommendations

Supports Compose, clear UI/data boundaries, repositories, unidirectional state flow and lifecycle-aware state collection.

## S02 - Compose Bill of Materials
https://developer.android.com/develop/ui/compose/bom

Use a compatible BOM for Compose libraries; other toolchain dependencies still need compatible pinned versions.

## S03 - Navigation 3 official releases
https://developer.android.com/jetpack/androidx/releases/navigation3

Navigation 3 is an AndroidX Compose-first navigation option with stable releases. Choose stable compatible artifacts rather than copying preview add-ons.

## S04 - SystemClock
https://developer.android.com/reference/kotlin/android/os/SystemClock

Explains the distinction between wall time, uptime and elapsedRealtime, including deep sleep.

## S05 - TextToSpeech
https://developer.android.com/reference/kotlin/android/speech/tts/TextToSpeech

Initialization, voices, speaking, utterance IDs, stop/shutdown and TTS manifest discovery requirements.

## S06 - UtteranceProgressListener
https://developer.android.com/reference/kotlin/android/speech/tts/UtteranceProgressListener

Speech progress, completion/error callbacks and threading considerations.

## S07 - Room
https://developer.android.com/training/data-storage/room

Local structured persistence with Room.

## S08 - DataStore
https://developer.android.com/topic/libraries/architecture/datastore
https://developer.android.com/jetpack/androidx/releases/datastore

Small preference/typed data persistence; Room is more suitable for relational data requiring referential integrity and partial updates.

## S09 - Foreground service types
https://developer.android.com/develop/background-work/services/fgs/service-types

Type prerequisites, actual mediaPlayback scope, specialUse subtype declarations and review requirements. The proposed timer use case still needs validation; this source does not approve this particular app.

## S10 - Play foreground-service requirements
https://support.google.com/googleplay/android-developer/answer/13392821

Distribution-side declarations and use-case requirements. Check the current policy text when preparing a release.

## S11 - Device wakefulness
https://developer.android.com/develop/background-work/background-tasks/awake
https://developer.android.com/develop/background-work/background-tasks/awake/wakelock

Choose appropriate wakefulness APIs and use wake locks only when needed.

## S12 - Notification permission
https://developer.android.com/develop/ui/compose/notifications/notification-permission

Notification runtime permission and the distinction between starting an FGS and displaying its notification in the drawer.

## S13 - Foreground-service troubleshooting
https://developer.android.com/develop/background-work/services/fgs/troubleshooting

Prompt foreground promotion, lifecycle failures and type-specific prerequisites.

## S14 - Audio focus
https://developer.android.com/media/optimize/audio-focus

Audio focus acquisition/loss, speech attributes and version-specific eligibility requirements.

## S15 - Compose UI tests
https://developer.android.com/develop/ui/compose/testing

Compose testing tools and approaches. Physical timing, audio routing and battery tests are additional project requirements.

## S16 - Media3 background playback
https://developer.android.com/media/media3/session/background-playback

MediaSessionService is relevant to a genuine media-playback architecture, not a reason to classify every interval timer as media playback.

## S17 - Compose accessibility defaults
https://developer.android.com/develop/ui/compose/accessibility/api-defaults

Accessible semantics and at least 48dp interactive touch targets.

## S18 - Codex AGENTS.md guidance
https://developers.openai.com/codex/guides/agents-md

Official guidance on repository-level instructions; currently redirects to the official ChatGPT Learn documentation.

## S19 - OpenAI engineering usage guidance
https://openai.com/business/guides-and-resources/how-openai-uses-codex/

Relevant context, focused issue-like tasks, environment setup and persistent instructions for development workflows.
