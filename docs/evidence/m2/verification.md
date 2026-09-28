# M2 verification — 2026-09-14

Final build/check invocation exited 0 in 1m32s. Generated XML reports contain 41 core, 18 app JVM and 19 Android tests, all with zero failures/errors/skips. Lint: zero errors, three version-update warnings. See PROGRESS.md for commands, earlier failures/fixes and acceptance coverage.

Device: existing Pixel_9a AVD, emulator-5554, Android 16/API 36, ARM64. No physical phone was attached. Tests restored font scale to 1.0 and released the requested landscape orientation. No phone battery/audio/screen-lock claim is made.

Actual screenshots were captured by Android screencap in instrumentation, pulled after the final run and visually inspected:

- `repflow-m2-empty-light.png`: first-launch empty Home and Add exercise.
- `repflow-m2-configured-light.png`: UI-entered two-exercise fixture, 10 guided reps and 109 configured seconds.
- `repflow-m2-editor-dark-large-font.png`: custom set editor at 200% font size; fixed Save area remains visible.
- `repflow-m2-editor-dark-large-font-landscape.png`: same editor in landscape after rotation settles; scrolling fields and Save remain usable.
- `repflow-m2-configured-dark-large-font-landscape.png`: custom 10/8/6 routine (24 reps), scrolled to Home summary/disabled Start at 200% font size. This is a different routine from the fixture.

Screenshots are selected scroll positions, not assertions that every field fits simultaneously. The keyboard was hidden for captures; editor layout uses IME insets and the test enters fields through Compose input. Full physical-keyboard/IME and TalkBack listening matrices remain unexecuted.

The first landscape capture caught the OS rotation animation. The capture helper now waits for UIAutomation idle; final evidence was recaptured. Dark status-bar icons were corrected to follow the chosen appearance and final images inspected.

Tests use a disposable debug installation and reset its routine/preferences between cases. Do not run this suite against a debug installation containing personal routines. M0 diagnostic sources and M1 timing tests remain unchanged. No M3 implementation was added.
