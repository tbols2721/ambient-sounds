# Interface: quiet cockpit

The design uses a restrained graphite and crimson palette, original line icons, and a single clear transport action. Its goal is a low-friction UI, not a simulated vehicle instrument cluster. No logos, copied dashboards, animated gauges, moving backgrounds, or fabricated measurements.

## Interaction

- The large central Play/Stop action starts or ends playback using the existing service. The remembered selection and levels stay local; opening the app never starts audio.
- Three compact category cards open the native Train, Aircraft, or Noise library. Only actual available sounds appear: 737 and A320 recorded cabin loops, Deep and Smooth original continuous rails, and white/pink/brown noise. Modal entries identify recorded loop length or continuous generation; exact credits and evidence are in [audio library](audio-library.md). The selected sound remains above the transport; modal entries have native checked-state controls. The catalog uses the existing stable sound IDs, and new source-verified entries can be added without a new main-screen row.
- Pin the current sound with the star at the top. One explicitly pinned favorite appears as a top shortcut; tapping it selects the sound without starting a stopped session. Pinning another sound replaces that favorite. Tap the filled star to remove it. The optional favorite uses a separate local preference; old selections and levels are unchanged, and unavailable or malformed favorite IDs produce no shortcut.
- Volume and bass use native seek controls and show their actual saved numbers. Bass is still limited to the existing +0–4 dB range.
- Sleep timer is a native spinner. The countdown appears only while a timer is active. Stop clears the session countdown; a saved duration remains available for the next session.
- Audio interruption options remain available below the core controls. Their behavior remains unchanged; a change applies on the next playback session.
- Use the app in portrait at both compact and 393dp phone widths, landscape, and at larger Android font settings. The layout stacks at narrow widths or large text, and uses two columns when wide enough. At larger text settings the category cards become full-width rows instead of splitting words into orphan letters or shrinking fonts. The fixed dark palette is intentional and remains independent of the system light/dark setting.

## Accessibility and restraint

Native buttons, radio buttons with checked state, sliders and a spinner retain platform accessibility semantics. Decorative icons and status dots are not separate interaction targets. The primary button and selectable controls have minimum 48 dp hit targets. The app uses a static state and countdown; no gratuitous animation or flashing. Text contrast and active controls have deterministic palette checks, with actual emulator accessibility-tree checks and screenshot review. This is not a claim of full TalkBack, switch-access, or WCAG conformance; those require direct assistive-technology testing.

During asynchronous preparation the state says Preparing sound; if an active switch fails, the service keeps the previous sound playing and the UI follows the actual reverted selection. A failed initial preparation remains idle. No medical or ADHD treatment effect is claimed. The app cannot guarantee hearing-safe sound pressure or that external warnings remain audible. No network, microphone, account, or analytics are added.

## Evidence

The pre-redesign UI was captured on an isolated Android API 35 emulator from the exact prior app source (public test-only baseline branch, [run 53148664870](https://github.com/tbols2721/ambient-sounds/actions/runs/53148664870)). It showed a large mint transport and five vertically stacked radio rows, with mix controls below the first screen on a 320×640 image. The redesign makes those selections compact and prioritizes the current sound and control hierarchy. The final acceptance requires actual ready, library, favorite, playing, levels, timer, landscape, larger-font, and system light/dark screenshots, plus ordinary and signed emulator playback and retention checks.

References: [Android accessibility principles](https://developer.android.com/guide/topics/ui/accessibility/principles), [Android configuration changes](https://developer.android.com/guide/topics/resources/runtime-changes), [Android contrast recommendations](https://developer.android.com/design/ui/mobile/guides/foundations/accessibility).
