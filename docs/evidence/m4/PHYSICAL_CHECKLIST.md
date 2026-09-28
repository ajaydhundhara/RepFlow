# M4 Stage B — designated physical devices

Status: **not executed — no physical phone connected**. Emulator results do not satisfy this gate.

Use a phone near API 26, a current Android phone, and a non-Google OEM. Categories may overlap. Do not reboot a personal device without explicit opt-in. Use the debug package and a disposable test routine; do not collect personal workout names, session IDs or unrelated device logs.

For every run record: manufacturer/model, API/OS build, APK SHA-256, local TTS engine/voice and installed voice status, media volume, DND, battery-saver/optimization mode, accessory/route, start/end elapsed duration, expected outcome, actual outcome, and evidence filenames. Record failures and unsupported combinations individually.

| Scenario | Required observation | Result |
|---|---|---|
| 30 minutes screen locked, uninterrupted | One owner, correct committed reps, no repeated introductions, P95 boundary lateness ≤250 ms | Pending |
| App switch / task swipe | Service continues where OS permits; conservative paused recovery if terminated | Pending |
| Battery saver / OEM restrictions | Record actual continuation or conservative pause; no exemptions requested | Pending |
| Long deliberate pause | No wake lock/focus/runner service; exact remainder on explicit Resume plus 3 seconds preparation | Pending |
| Permission denied / app notifications off / channel blocked | Correct warning on return; in-app controls work; no crash | Pending |
| Media volume zero / DND | No volume changes or DND bypass; visual guidance works | Pending |
| Wired and Bluetooth disconnect | Exact paused remainder; route-loss explanation; reconnect does not resume | Pending |
| Call / competing audio focus | Audible modes pause exactly; focus gain does not resume; visual-only mode continues | Pending |
| Voice removed / init failure / airplane mode | Only installed non-network voices; explicit tones/visual fallback | Pending |
| Process death / system Stop / force-stop | Distinguish mechanisms; no automatic restart; reopen offers conservative recovery | Pending |
| Reboot (explicit opt-in) | No boot runner; only explicit reopen/Resume recovers | Pending |
| Pause / Stop / Complete cleanup | No held RepFlow wake lock or audio focus/output; service ends after storage settles, completion audio bounded to 8 seconds | Pending |
| CPU and battery observations | Sample active, screen-off and paused states on named device; record duration and conditions, no universal battery promise | Pending |

Capture only `RepFlowTiming` debug records from the designated run. Observation records include intended deadline, observed monotonic time, lateness, phase and revision. Acknowledgement records identify when storage confirms a revision. Discontinuity records identify engine-reported interruptions and the observed command gap; storage reconciliation can also cause conservative interruption. A scheduling gap over two seconds must pause, as covered by the engine/adapter tests. Report interruptions separately; do not fold deliberate pauses, skipped intervals, untimed announcements or recovery preparations into a normal continuous-run timing claim. Run `python3 tools/m4_trace_report.py <sanitized-trace>` for nearest-rank P95 of timed boundary samples. The script cannot certify the device, 30-minute duration, accessory or screen-lock conditions; record those independently.

Record CPU using selected-package samples and wake-lock/focus state using sanitized Android diagnostics. Do not commit full bugreports, unrelated notifications, device serial numbers, or raw databases. Screenshots must use the test routine and be inspected before adding them to evidence.
