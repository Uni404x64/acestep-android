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
