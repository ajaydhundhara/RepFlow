# UI and interaction design

## 1. Design direction

A calm, premium utility: clear typography, generous spacing, rounded surfaces and one prominent action at each step. The home screen is a workout list, not a dashboard. Avoid charts, achievement badges, banner promotions, decorative stock photos and a bottom navigation bar for just a few screens.

Use Material 3 light and dark themes, with system appearance as the default. Proposed brand accent: teal. Default dark surfaces are near-black rather than pure black, with subtle elevation. A restrained gradient is permitted on the primary Start button or player progress indicator, not on every card. Colors below are design starting points and must pass contrast checks in their actual combinations.

```text
Spacing scale:         4, 8, 12, 16, 24, 32 dp
Screen side padding:   24 dp, adaptable on small displays
Card corner radius:    20 dp
Primary button height: 56 dp minimum
Player Pause target:   72 dp preferred
Main timer text:       72-96 sp, adaptive rather than fixed clipping
Routine card title:    20 sp
Body text:             16 sp
Metadata text:          14 sp minimum
Dark background:       #101416
Dark surface:          #1A2226
Dark primary:          #5DE0CE
Light background:      #F7FAF9
Light primary:         #006B5F
```

Use tabular numerals for the timer so digits do not shift. Hold, rest and paused states must have explicit text, not color alone. Keep controls in consistent positions across phases. Use a brief 150-250 ms transition for ordinary screen/phase changes; never delay the actual engine for an animation. Honor system motion settings and avoid flashing.

## 2. Screens

### A. Home - empty

Title `Your workout`, optional small settings action, a compact empty state, and a large `+ Add exercise` button. Helper text: `Choose your reps and timing. We'll guide you.` Start is not the primary action until a valid exercise exists.

### B. Home - configured

Cards in workout order. Each card shows the exercise name, a concise rep summary, hold/gap durations and an overflow menu. Example: `3 sets | 10 / 8 / 6 reps`, then `5s hold | 2s gap`. Show an accessible reorder handle and Move up/Move down menu alternatives. Tapping a card edits it.

Keep Add exercise below the list or as a clear secondary action. The sticky bottom section shows approximate timed duration, guided reps and Start workout. Respect keyboard and system-bar insets. Scrolling must not put the last exercise underneath the button.

```text
Your workout                         Settings

[ Squat hold                          ... ]
[ 2 sets | 3 / 3 reps                    ]
[ 5s hold | 2s gap                       ]

[ Calf raise                          ... ]
[ 1 set | 4 reps                         ]
[ 2s hold | 1s gap                       ]

+ Add exercise

10 guided reps | About 2 min*
[              Start workout             ]
*Plus brief voice introductions
```

### C. Exercise editor

Use a full-height editor destination rather than crowding numerous controls into a short bottom sheet. Group content as Name, Sets and reps, Rep timing, and an expandable `Rest settings` section. Advanced rest options are collapsed initially but remain easy to discover.

The core flow is name -> set count -> same reps or custom reps -> hold -> gap -> Save exercise. Include `Preview voice` next to the name once nonempty. Show a live readable summary such as `3 sets: 10, 8, 6 reps. Hold 5 seconds, rest 2 seconds between reps.`

Primary Save stays reachable above the keyboard. Errors are inline near the field and described accessibly. Set count changes should animate row insertion/removal gently without losing field focus. Custom per-set values must never be silently overwritten.

### D. Workout player

This is the hero screen. Display only information needed while exercising:

```text
Exercise 1 of 2
Squat hold
Set 1 of 2

          HOLD
           05
         seconds

      Rep 2 of 3

       [ Pause ]

Next: Calf raise                  End workout
```

A clean circular progress indicator surrounds the countdown. The large number is remaining seconds; rep count is separately labelled below. On rest, change the label to `Rest between reps`, `Rest between sets` or `Next exercise in`, and expose `Skip rest`. On pause, freeze the indicator and replace Pause with Resume. Avoid auto-hiding the Pause control.

Show the next exercise only when useful. Offer an unobtrusive cue-volume/voice indicator, not a mixing console. Opening an end confirmation pauses first. Backgrounding must not implicitly end the session.

### E. Summary

Use a simple checkmark or restrained completion animation. Display `Workout complete` or `Ended early`, guided reps completed/planned, complete sets/exercises and elapsed active time. State that the counts are guided rather than sensor-verified. Primary action `Back to workout`; secondary `Repeat workout` can create a new session only after an explicit tap.

### F. Settings

Voice on/off, hold-second mode, haptics, keep-display-awake, appearance, speech preview/system voice setup, and clear local data. No account screen. Theme changes should not recreate or restart the engine.

## 3. Accessibility and adaptive behavior

All interactive targets are at least 48 by 48 dp, following Android guidance [S17]; main workout controls are larger. Support TalkBack names and state descriptions, font scaling up to 200%, light/dark contrast, portrait and landscape, and gesture/button navigation insets. Use a bounded content width on tablets rather than stretching form controls edge to edge.

Screen-reader focus must not jump on every second. Announce phase and rep changes judiciously and avoid duplicate full TTS narration plus TalkBack countdown. Offer tones-only guidance where screen-reader speech conflicts. The timer remains queryable as a labelled control/state rather than a constantly interrupting live region.

No important information may rely exclusively on speech, haptics, animation or color. A long name may wrap on the home card and player; it must not push Pause offscreen. Support keyboard IME Next/Done actions in forms. Dynamic type must not overlap the sticky buttons.

## 4. Design acceptance

Capture screenshots for empty home, configured home, editor with unequal reps, hold, each rest type, paused, complete, ended early, TTS unavailable and recovery states. Test both themes, a small phone, a larger phone, landscape and 200% fonts. Inspect visible clipping and touch targets, not just whether compilation succeeds.

No polished mockup image or implemented UI is included in this specification pack. The layouts above are interaction wireframes and the tokens are implementation guidance.
