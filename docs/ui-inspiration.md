# UI inspiration: Uni's 2-step WebUI v8

Source: `Uni404x64's 2step webui (v8).html`, a single-file desktop web UI.
Uni's call: it "works wonders" but isn't built for phones and still had kinks.
So this is a list of what to carry over in spirit, what to change for touch,
and what to leave behind. It is not a port.

## Keep (the parts that make it feel good)

- **Mode tabs across the top of the workspace:** Text -> Music, Repaint, Cover,
  Extend (+ Lego / Complete in the task dropdown). On phone: a segmented
  button row or scrollable chips above the prompt.
- **Tag chips by category** (Genre, Instruments, Mood, Vocal), tap to toggle,
  `+` per category to add a custom tag, favorites, an "AI Suggested" category
  that collects tags it did not know. Active tags get prepended to the
  caption. Great on touch as `FlowRow` chip groups in collapsible sections.
- **Dice buttons** next to Duration, BPM and Seed for one-tap randomize.
- **"Load Random Example"** to get going fast.
- **Format via LLM** button (maps to `POST /lm` with `lm_mode: "format"`).
- **BYOB (Bring Your Own Bot):** copy a parameter-reference prompt, paste the
  JSON any chatbot returns, apply it. Cheap and loved. Fits the spec's
  "Advanced / Raw JSON" accordion. Needs its field names remapped (below).
- **Big Generate button with a live elapsed timer and Cancel** next to it.
- **Library of past songs** with persistent storage (IndexedDB there, Room or
  sidecar JSON files here) and an output panel with the latest batch.
- **Repaint waveform with draggable region handles** showing start, selected
  length and end in seconds. Becomes a full-width waveform with two drag
  handles in Phase 3.
- **Drop zones per mode** with a one-line explanation ("The song to
  reinterpret in a new style", "We'll continue where it left off").
- **Customization:** dark / light ("Flashbang"), theme presets, a BYOB theme
  box, custom colors, **panel opacity** and blur sliders. The spec already
  asks for accent color and panel opacity; keep that scope small.
- **Personality:** progressive humor in toasts (third bad JSON paste:
  "Bro. Your AI is broken."), a first-run choice between eye candy and light
  mode. Keep the voice.

## Change for mobile

- **Four corner panels that slide in on mouse proximity** (Library, Customize,
  Settings, Output) do not exist on touch, and the proximity animation was a
  known jitter source in v8. Map them to a bottom navigation bar
  (Create, Library, Settings) plus bottom sheets for Output and Customize.
- **Settings panel crams generation params, LM settings and task type
  together.** Split: core controls on Create (duration, seed, steps, format),
  LM sampling (temperature, top-p, CFG) under an "Advanced" expander.
- **Animated canvas backgrounds** (Neural Net constellation, Matrix Rain with
  node count, speed, brightness, connection range): GPU and battery cost on a
  phone that is also running inference. Ship a static or very slow gradient by
  default; any animation must pause while a job runs and when the app is in
  the background.
- **Hover states and tooltips** become long-press or helper text.
- **Drag and drop** becomes the system file picker (SAF).

## Leave behind / fix

- v8 talks to the **Python ACE-Step API** (`/release_task`, `/query_result`,
  `/format_input`, `/create_random_sample`, `/v1/audio?path=`). acestep.cpp
  uses `/lm`, `/synth`, `/job`. See docs/api-notes.md.
- **Field names differ:** v8 uses `prompt`, `audio_duration`, `key_scale`,
  `time_signature`, `batch_size`, `audio_format`. acestep.cpp wants `caption`,
  `duration`, `keyscale`, `timesignature`, `synth_batch_size`,
  `output_format`. The BYOB prompt and parser must use the new names (and
  still accept the old ones on paste, for people's saved prompts).
- **FLAC** is offered in v8 but acestep.cpp outputs only mp3 / wav16/24/32.
- **Guidance scale default 7.0** in v8's BYOB snapshot is wrong for turbo
  models here (auto = 1.0). Read defaults from `GET /props` instead.
- The **heartbeat to 127.0.0.1:8765** belonged to the desktop launcher; the
  phone app owns the engine process directly.
