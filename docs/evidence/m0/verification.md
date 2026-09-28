# M0 emulator verification record

Date: 2026-09-09. Pixel_9a AVD, Android 16/API 36, build BE2A.250530.026.D1, ARM64, emulator 36.4.9.0. Actual screenshots, not mockups.

- `home-light.png`: launched empty Home; Add exercise is prominent and readable.
- `home-dark-large-font.png`: same Home with system dark mode and font scale 2.0; content and button inspected without clipping.
- `probe-running.png`: diagnostic interval screen after notification-denied, display-off smoke. This is not the production player.
- Final automated results: 1 core JVM test, 9 app JVM tests, 2 connected tests passed, 0 failures/errors/skips. Final combined six-task check exited 0. See PROGRESS.md for earlier corrected test failures.

The connected service test observed a real foreground service/notification, rejected duplicate/new-session Start and stale Stop, observed an interval signal, verified the service stopped on Pause, then resumed the same session and stopped it with notification removal.

For the separate display-off smoke, Start was pressed through the UI and notification permission was denied through Android's dialog. The display was put to sleep using KEYCODE_SLEEP (223). The power dump reported Dozing with the probe's bounded partial wake lock. The service dump confirmed `isForeground=true`, notification ID 1001 and service type `0x40000000`.

The five boundary records captured before waking the emulator were:

| Signal | Intended elapsedRealtime ms | Actual elapsedRealtime ms | Lateness ms |
|---|---:|---:|---:|
| 1 | 337573 | 337610 | 37 |
| 2 | 342573 | 342613 | 40 |
| 3 | 347573 | 347634 | 61 |
| 4 | 352573 | 352644 | 71 |
| 5 | 357573 | 357645 | 72 |

This covers five five-second boundaries during the short smoke, not a 30-minute hardware benchmark. After waking, the UI was still running. Pause then yielded an empty app-service dump and no active probe partial wake lock. The test was stopped before returning Home.

The emulator was started read-only with `-no-snapshot-save -no-audio -no-window`; tone audibility, physical deep sleep, hardware battery use and secure-lock behavior were not validated. Theme/font settings were restored after screenshots. No Play decision or universal timing claim is implied.
