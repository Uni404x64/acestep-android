# Local patches to acestep.cpp

`native/build-android.sh` applies every `*.patch` here (with `git apply`) to
`native/acestep.cpp` before configuring, and fails loudly if one stops
applying after a submodule bump. Keep each patch tiny and listed below.

## 0001-android-env-threads-and-backend-dir.patch

Two env vars read in `src/backend.h`, both no-ops when unset:

- `ACE_THREADS=N`: CPU thread count. Upstream hardcodes
  `hardware_concurrency() / 2` and has no flag. The app passes 4 by default
  (big.LITTLE: stay off efficiency cores, limit heat).
- `ACE_BACKEND_DIR=<dir>`: load ggml backend modules only from this folder
  (`ggml_backend_load_all_from_path`) instead of everything next to the
  executable. The app fills it with symlinks to just the backends the user
  enabled, so a GPU/NPU driver that is switched off is never dlopen'd.

Both are candidates to upstream as proper CLI flags.

## 0002-cpu-stages-env.patch

`ACE_CPU_STAGES=<labels>` (comma-separated `backend_init` labels such as
`VAE,VAE-Enc`): those stages get a private CPU backend instead of the shared
GPU/NPU one, and it is freed on release. Stages hand each other host float
buffers, so mixing devices is safe. The app sets `VAE,VAE-Enc` when a GPU or
NPU backend is picked (Phone Settings → Engine → "Run the audio decoder (VAE)
on CPU"), because the VAE is the most precision-sensitive stage and cheap on
CPU. No-op when unset.

## 0003-decode-telemetry.patch

Diagnostics only, in `src/pipeline-synth-ops.cpp`. After the DiT finishes
(`ops_dit_generate`) and after each VAE decode (`ops_vae_decode`), ace-server
prints one line of buffer stats:

```
[Telemetry] DiT latents: n=... min=... max=... rms=... nan=... inf=...
[Telemetry] VAE audio batch0: n=... min=... max=... rms=... nan=... inf=...
```

A silent render then shows which stage went wrong: NaN/Inf or all-zero
latents point at the DiT, clean latents with dead audio point at the VAE.
Costs one pass over each buffer. Drop it once the NPU path is settled.

## 0004-stage-devices-env.patch

Generalizes 0002. `ACE_STAGE_DEVICES=<Label=Device,...>` (e.g.
`VAE=Vulkan0,VAE-Enc=Vulkan0,LM=CPU`) gives a stage a private backend on
any ggml device, with its own CPU fallback for ops that device lacks.
`ACE_CPU_STAGES` still works as shorthand for `Label=CPU`. A device that is
missing or fails to init logs a warning and the stage runs on CPU instead
of aborting. Private backends never touch the shared cache and are freed on
release. The app uses it for the hybrid route: DiT on the Hexagon NPU
(`--device HTP0`), VAE on the Adreno via Vulkan. Stages hand each other host
float buffers and the DiT is unloaded before the VAE loads, so the two
devices never hold models at the same time.
