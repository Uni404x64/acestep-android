# Plan

The master spec lives in the project chat (Uni's [FEATURE] message,
2026-12-20). This file tracks where each phase stands and the decisions that
are still open.

## Phase status

- [ ] **Phase 1** (in progress) - repo scaffold, acestep.cpp submodule, NDK cross-compile
      CI (CPU + Vulkan), signed APK with checksum. The app's only screen is an
      engine check that runs each bundled binary and lists the compute devices
      ggml finds.
- [ ] **Phase 2** - ModelManager + HF downloader, EngineService, native client,
      Create screen, playback.
- [ ] **Phase 3** - Library, Stage 1 Draft Editor, Cover/Repaint/Understand,
      LoRA picker.
- [ ] **Phase 4** - Custom / Remote server, UI polish.

## How the engine ships

Two executables, both packaged as `lib*.so` in `jniLibs/arm64-v8a` and
extracted on install (`useLegacyPackaging = true`):

| File | Backends | Role |
|---|---|---|
| `libace_server.so` | CPU (NEON, dotprod, fp16) | default |
| `libace_server_vk.so` | CPU + Vulkan | opt-in experimental |

Two binaries instead of one so a bad mobile Vulkan driver can never take the
CPU path down with it (ggml initializes every compiled backend at startup).
The cost is APK size. Both are fully static apart from Android system libs.

## Verified against upstream source (spec's mandatory first step)

See docs/api-notes.md. Highlights:

- `/job` **does exist** (async: submit returns an id, poll `GET /job`,
  fetch with `&result=1`, cancel with `POST /job?cancel=1`). The spec's queue
  design is correct as written.
- `/synth` returns `multipart/mixed` (audio + raw f32 latent per track).
- No `--threads` flag upstream. No FLAC output.

## Open decisions for Uni (asked at the Phase 1 report)

These came from the coordinator's review of the spec; none is adopted yet.

1. **Default backend:** CPU default, Vulkan opt-in "Experimental" with the
   auto-fallback to CPU already in the spec.
2. **VAE tiling default:** spec says `--vae-chunk 64 --vae-overlap 16`;
   upstream default is 1024 / 64. Suggestion: start at 256 / 32 and add a
   one-tap benchmark in Settings to tune it per phone.
3. **Model picker:** read the HF repo file list live instead of hardcoding
   names like `sftturbo50` / `xl-turbo`, with the Fast and Balanced packs as
   presets on top.
4. **Generic JSON-to-Audio HTTP profile:** move from Phase 4 to a Phase 5 so
   Phase 4 can ship.
5. **CPU thread count control:** needs a small `--threads` patch to ace-server.
6. **Repo visibility:** private now. Obtainium and public releases need it
   public.
