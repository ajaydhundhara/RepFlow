# Initial Codex development prompt

You are implementing a native Android application called RepFlow. RepFlow is a
working title for a local-first exercise timer and spoken rep guide, not a
camera-based or wearable-based repetition detector.

Read AGENTS.md and every document in docs/ before editing. Inspect the existing
repository and preserve user-authored files. Summarize the key invariants and
identify any genuine contradictions. Use the specifications as the implementation
contract rather than inventing features or changing timing behavior.

For this task, implement ONLY milestone M0 in docs/BUILD_PLAN.md:

1. Scaffold :app and pure Kotlin :core:workout using compatible stable Kotlin,
   Compose, Material 3 and Navigation 3 tooling. Record exact toolchain versions.
2. Make the empty home screen launch with a prominent Add exercise button.
3. Add the debug-only foreground-service/tone prototype and notification controls
   needed to test screen-lock execution. Use monotonic timing.
4. Document the proposed specialUse foreground-service rationale, current platform
   requirements, resource ownership and unresolved store-review questions.
5. Add minimal build/smoke checks and create PROGRESS.md.

Do not implement the full editor, production timing engine, cloud services, AI,
analytics, authentication, motion detection or final visual polish in this step.
Do not mislabel the service as mediaPlayback to bypass timer restrictions.

Run the available checks and report actual results. If an Android SDK, emulator
or physical phone is unavailable, finish the code/documentation that can be
completed, state which tests were not run, and provide exact verification steps.
Do not pretend a real-device test or Play review passed.

At the end report changed files, design decisions, commands/results, environment
limitations, device-test instructions and readiness for M1. Stop after M0.
