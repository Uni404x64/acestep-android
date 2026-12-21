# Plan

The master spec lives in the project chat (Uni's [FEATURE] message plus three
addenda, all 2026-12-20). This file tracks where each phase stands, what each
spec item turned into, and what is still open.

## Phase status

- [x] **Phase 1** - release v0.1.3 (2026-12-20) - scaffold, acestep.cpp submodule, NDK
      cross-compile with dynamic backends (CPU variants, OpenCL, Vulkan),
      signed APK + checksum + GitHub Release. The app's one screen probes each
      backend in an isolated subprocess.
- [ ] **Phase 1.5** - OpenCL, only if it misses the Phase 1 timebox.
- [ ] **Phase 2** (CI green, on-device test pending) - ModelManager + HF
      downloader + shared model folder, EngineService, native client, Create
      screen, playback. See "Phase 2 notes" below.
- [ ] **Phase 3** - Library, Stage 1 Draft Editor, Cover/Repaint/Understand,
      LoRA picker.
- [ ] **Phase 4** - Custom / Remote server, UI polish.
- [ ] **Phase 4.5** - Hexagon NPU: separate non-blocking `build-hexagon` job.
- [ ] **Phase 5** (suggested) - Generic JSON-to-Audio HTTP profile.

## Identity

- App: **SynthKit 404**, `io.github.uni404x64.synthkit404`
- Repo: `Uni404x64/acestep-android` (created as `ace-step-mobile`; the rename
  needs Uni, see open items)
- Version: `versionCode = GITHUB_RUN_NUMBER`, `versionName = 0.1.<run>`, tag
  `v0.1.<run>`, non-prerelease release per push to main, one APK + `.sha256`.

## How the engine ships (GGML_BACKEND_DL)

Everything lands in `jniLibs/arm64-v8a`, extracted on install
(`useLegacyPackaging = true`), all 16 KB page aligned:

| File | What |
|---|---|
| `libace_server.so` | ace-server executable |
| `libggml.so`, `libggml-base.so`, `libc++_shared.so` | core + C++ runtime |
| `libggml-cpu-android_armv8.0_1.so` ... `armv9.2_2.so` | CPU variants; ggml loads the best one the SoC supports (dotprod, fp16, i8mm, SVE, SME) |
| `libggml-opencl.so` | Adreno OpenCL kernels; links the phone's own `libOpenCL.so` |
| `libggml-vulkan.so` | cross-vendor GPU |

Verified: the pinned ggml (`9b044a1`) already contains `ggml-opencl` and
`ggml-hexagon`, so `GGML_SOURCE_DIR` stays on acestep.cpp's own ggml (no
custom-op compatibility risk). acestep.cpp's CMake already handles DL mode
(skips linking `MODULE_LIBRARY` backends) and calls `ggml_backend_load_all()`.

Not bundled, on purpose: Qualcomm's prebuilt Adreno binary kernel library
(`GGML_OPENCL_USE_ADRENO_BIN_KERNELS=OFF`), because it is not MIT.

## Runtime guardrails and where they live

| Spec item | Status |
|---|---|
| Default backend CPU, OpenCL / Vulkan opt-in | Done: Settings -> Engine backend |
| CPU threads 4 | `EngineDefaults.CPU_THREADS` -> `ACE_THREADS` (patch 0001) |
| VAE `--vae-chunk 64 --vae-overlap 16` | Done: passed on every launch, editable in Settings |
| Never `--keep-loaded` | Done: EngineController never passes it |
| Isolated backend probe | Done: `BackendProbe`, one subprocess per backend |
| Only enabled backends get loaded | Done: `EngineEnv.backendDir` + `ACE_BACKEND_DIR` (patch 0001) |
| `ADSP_LIBRARY_PATH`, `CDSP_LIBRARY_PATH`, `GGML_HEXAGON_POWER_MODE` | Done in `EngineEnv.environment` (power mode default `balanced`) |
| Per-stage backend (LM on HTP, DiT/VAE on GPU) | Not possible upstream: ace-server has one `--device` for all stages. Needs an upstream change or a patch |
| 16 KB page alignment | Done: `-Wl,-z,max-page-size=16384` + check in the build script |
| `android:largeHeap="true"` | Done. Only grows the app's Java heap; ace-server is a separate native process and does not benefit |
| OkHttp read/write timeout 0 | Done: `AceStepNativeClient` |
| Battery optimization prompt | Done: Settings -> Background renders |
| Shared model folder (survives reinstall) | Done: Models -> "Use Download/SynthKit404" or Pick folder, with All files access |

## Verified against upstream source

See docs/api-notes.md. `/job` exists (async poll + cancel), `/synth` returns
`multipart/mixed`, no FLAC output, no `--threads` flag (patched via env).

## Open items for Uni

1. Rename the repo to `acestep-android` in GitHub Settings (the API rename was
   refused from here).
2. Add the four `ANDROID_KEYSTORE_*` Actions secrets (also refused from here);
   until then releases are signed with a cached debug key.
3. Public or private? Obtainium needs public releases.
4. Model picker reads the HF file list live (suggested), vs hardcoded names.

## Phase 2 notes

- **Engine:** `EngineController` launches `libace_server.so` on a free
  loopback port with only the chosen backend loadable (`ACE_BACKEND_DIR`), so
  CPU mode never touches a GPU driver. No `--device` flag: with CPU + one GPU
  module present, ace-server picks the GPU. Settings changes restart it on the
  next render. Output goes to a 400-line ring buffer (app paths replaced by
  `<app>`) shown in Diagnostics.
- **Service:** `EngineService` is a foreground service (dataSync, or
  mediaProcessing on Android 15+) plus a partial wake lock, held while a
  render or download runs. It stays up across back-to-back queued renders.
- **Queue:** one worker. One-shot flow `/lm` (generate) -> `/synth` with the
  LM's enriched request. Progress comes from log lines (`[LM-Phase2] ... total
  codes` against duration x 5 Hz, `[DiT] Step x/y`). Cancel asks the server,
  then kills the process after 5 s. A dead engine marks the job failed with
  the log tail and offers Retry and Retry on CPU.
- **Tracks:** `files/library/<timestamp>/` holds `track.mp3|wav`,
  `request.json`, `stage1.json` (LM output with audio codes, for Phase 3
  re-render), `latent.vae`, `meta.json`.
- **Models:** file list, sizes and SHA-256 come live from the Hub API. Fast
  pack 3.53 GB, Balanced 4.79 GB. Downloads are `<name>.part` + HTTP Range
  resume, free-space check (+256 MB margin), SHA-256 verify, then rename.
- **Shared folder:** ace-server opens models by path, so a shared folder needs
  All files access (`MANAGE_EXTERNAL_STORAGE`). Fine for a sideloaded or
  Obtainium app; Play Store would reject it.
- **Not tested on a device yet.** Things to check first: OpenCL loading from
  `/vendor/lib64` in the subprocess, the symlinked backend folder, a full
  render on CPU, and model reads from the shared folder.

## UI overhaul (2026-12-21, Uni's v8-style spec)

Replaces the Phase 2 placeholder screens; the backend (EngineService,
ModelStore/Downloader, AceStepNativeClient, GenerationQueue, playback) is
unchanged apart from extra real request fields.

- **Layout:** docked corner buttons (🎵 Library, 🎨 Customize, ⚙ Settings,
  📊 Output), center workspace card, one overlay panel at a time over a scrim.
  Bottom bar hides while the keyboard is open. No hover anywhere.
- **Theme:** v8 presets (Midnight, Matrix, Ember, Vaporwave, Ocean, Mono,
  Blood Moon, Sonnet, Opus) + BYOB custom theme, Dark / Flashbang, panel
  opacity, custom colors. `ui/theme/Theme.kt`.
- **Background:** Neural Net / Matrix Rain on a Compose Canvas, ~30 fps cap,
  frozen during renders and whenever the app isn't resumed. Blur goes on the
  canvas layer only (Android 12+), never on panels.
- **Format button:** real. It calls `/lm` with `lm_mode: "format"`, which
  upstream documents as caption + lyrics -> metadata + lyrics, and folds the
  result back into the workspace.
- **Gen settings:** only AceRequest fields: duration, bpm, seed,
  inference_steps, guidance_scale, lm_cfg_scale, output_format,
  vocal_language, keyscale, timesignature, lm_temperature, lm_top_p. Not
  shipped (no ace-server equivalent or RAM risk): FLAC, batch size, CoT
  caption/language toggles, random example.
- **BYOB:** prompt documents exactly those fields; parser strips fences,
  accepts `tags` as array or string (novel tags go to "AI Suggested"), maps
  old v8 names (`audio_duration`, `key_scale`, `time_signature`,
  `audio_format`, `steps`), ignores unknown keys.
- **Persistence:** workspace (prompt, lyrics, tags, gen settings, tag
  library) saved with a 400 ms debounce; UI prefs saved on change.
- **Repaint / Cover / Extend:** layout and file picker only; generating in
  those modes says it lands in Phase 3.

## BYOB v2 (2026-12-21, Uni's spec)

- Copied prompt is Uni's ACE-Step 1.5 template verbatim. With Include
  Settings ON it appends CURRENT WORKSPACE STATE as typed JSON (tags, prompt,
  lyrics, audio_duration, bpm, key_scale, time_signature, vocal_language;
  null = auto) and never any engine field.
- Field formats checked in native/acestep.cpp: metadata-fsm.h builds the LM's
  value trees from timesignature "2|3|4|6" (numerator only), keyscale
  "<Note><#|b> <major|minor>", language ISO codes plus "unknown"; bpm 30-300.
  The applier converts "4/4", "f#m", "English" etc. to those.
- Extractor: first fenced block anywhere, else first { to last }; repairs
  trailing commas, comments, raw newlines in strings, curly quotes.
- Applier: key aliases (caption/style/description, duration, key/keyscale,
  time_sig, language, camelCase), clamps, explicit null/""/"auto" clears;
  Include Settings ON leaves omitted keys alone, OFF + a prompt clears omitted
  bpm/key/meter/language/tags. Engine fields only when named.
- AI Suggested capped at 25 non-favorites (oldest non-active evicted), Clear
  button on its header.
- app/src/test/.../ByobTest.kt covers the spec's verification list and runs
  in CI before assembling.

## Phase 4.5: Snapdragon acceleration pack (2026-12-21)

- CI job `build-hexagon` (non-blocking) runs native/build-hexagon.sh inside
  Qualcomm's toolchain image ghcr.io/snapdragon-toolchain/arm64-android:v0.8,
  pinned to the digest in upstream llama.cpp's ggml-hexagon/toolchain.json
  (NDK r29, Hexagon SDK 6.7, tools 21). It builds only libggml-hexagon.so
  and the libggml-htp-v73..v85.so skels from the same pinned ggml, plus that
  NDK's libc++_shared.so (newer, backward compatible). build-apk merges
  them when present and checks every NEEDED entry resolves.
- OpenCL stays in build-native with Adreno source kernels; the Qualcomm
  binary kernels stay off (MIT-clean repo).
- Runtime env: ADSP/CDSP_LIBRARY_PATH = nativeDir;/vendor/dsp/cdsp;
  /system/lib/rfsa/adsp;/system/vendor/lib/rfsa/adsp;/dsp,
  GGML_HEXAGON_POWER_MODE (default high_performance) and GGML_HEXAGON_HOSTBUF
  from Engine settings.
- ace-server has a single --device for every stage, so no NPU-LM + GPU-DiT
  hybrid. The pinned ggml-hexagon has HTP kernels for Q8_0, Q4_0 and
  K-quants (repack for Q4_K/Q5_K/Q6_K); the repo's only "NPU-native" DiT is
  turbo Q8_0 (no Q4_0 DiT exists there).
- Licensing note: the HTP skels are built with Qualcomm's Hexagon SDK
  toolchain; nothing from the SDK is committed to this repo.
