# Plan

The master spec lives in the project chat (Uni's [FEATURE] message plus three
addenda, all 2026-12-20). This file tracks where each phase stands, what each
spec item turned into, and what is still open.

## Phase status

- [ ] **Phase 1** (in progress) - scaffold, acestep.cpp submodule, NDK
      cross-compile with dynamic backends (CPU variants, OpenCL, Vulkan),
      signed APK + checksum + GitHub Release. The app's one screen probes each
      backend in an isolated subprocess.
- [ ] **Phase 1.5** - OpenCL, only if it misses the Phase 1 timebox.
- [ ] **Phase 2** - ModelManager + HF downloader + shared model folder,
      EngineService, native client, Create screen, playback.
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
| Default backend CPU, OpenCL / Vulkan opt-in | `EngineDefaults.BACKEND`; Settings toggles in Phase 2 |
| CPU threads 4 | `EngineDefaults.CPU_THREADS` -> `ACE_THREADS` (patch 0001) |
| VAE `--vae-chunk 64 --vae-overlap 16` | `EngineDefaults`; passed by EngineService in Phase 2 |
| Never `--keep-loaded` | Phase 2 EngineService |
| Isolated backend probe | Done: `BackendProbe`, one subprocess per backend |
| Only enabled backends get loaded | Done: `EngineEnv.backendDir` + `ACE_BACKEND_DIR` (patch 0001) |
| `ADSP_LIBRARY_PATH`, `CDSP_LIBRARY_PATH`, `GGML_HEXAGON_POWER_MODE` | Done in `EngineEnv.environment` (power mode default `balanced`) |
| Per-stage backend (LM on HTP, DiT/VAE on GPU) | Not possible upstream: ace-server has one `--device` for all stages. Needs an upstream change or a patch |
| 16 KB page alignment | Done: `-Wl,-z,max-page-size=16384` + check in the build script |
| `android:largeHeap="true"` | Done. Only grows the app's Java heap; ace-server is a separate native process and does not benefit |
| OkHttp read/write timeout 0 | Phase 2 `MusicEngineClient` |
| Battery optimization prompt | Phase 2 Settings (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) |
| Shared model folder (survives reinstall) | Phase 2 ModelManager, SAF folder picker |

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
