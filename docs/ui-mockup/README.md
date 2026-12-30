# SynthKit 404 UI mockup

`synthkit404-ui-v0.1.48.html` is a static, non-working copy of the app's
Compose UI as of v0.1.48: every tab, Phone sub-screen, sheet, the player and
the dialogs, with the real labels and defaults. One file, no build step, no
network.

- Open it in any browser (phone or PC). On a PC the mockup controls sit next
  to the phone; on a phone tap the ⚙ button to flip states (Flash engine,
  Hexagon, rendering, draft waiting, models missing, light mode) and open
  every sheet and dialog.
- Each element has an `id` and a `data-c` naming the composable it comes
  from (`data-src` names the Kotlin file). Keep the ids when moving things
  so edits map back to code. Leave notes as `<!-- UNI: ... -->`.
- Sample data (song titles, sizes, seeds) is marked `data-mock`.
