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

## 0005-vae-f32-weights-on-cpu.patch

Speed, in `src/vae.h`. When the VAE stage runs on a CPU backend, its conv
and transposed-conv weights are kept in F32 instead of F16 (about 320 MB
instead of 160 MB). Every conv GEMM then runs F32 x F32, which with
`patches/ggml/0001` goes through tinyBLAS instead of converting the im2col
patches to F16 and taking ggml's row-by-row `vec_dot_f16`. GPU/NPU VAE
backends keep F16. `ACE_VAE_WEIGHTS=f16|f32` forces either one (A/B on the
phone via Engine → Debug). The load log says which: `conv weights f32`.

Measured on a synthetic VAE (random weights, real graph, 64 latent frames,
4 threads): x86 PC 79.5 → 57.5 ms/frame; under an ARMv8.6+i8mm emulator the
same build did 2.8x less work. Output matches the F16 run at 72 dB SNR (the
difference is F16 weight rounding). Real S25 speed still needs a phone run.

## 0006-lm-no-hidden-clamp.patch

Quality, in `src/qwen3-lm.h`. Removes the four `ggml_clamp(hidden, ±65504)`
calls that `--clamp-fp16` added to the 5Hz LM's residual stream (after
attention and after the FFN, in both the single and the batched forward).
Qwen3 carries "massive activations" past 65504 in a few residual channels;
clipping them wrecks attention, so the LM never emits EOS (runs to its token
cap) and the codes decode to near-silence. Uni's S25 sweep showed it on CPU
and HTP0 alike: T12 (clamp off) stopped cleanly at 299 codes, rms 0.18; T15
(clamp on) ran to the 401 cap, rms 0.0012. ggml_clamp on CPU is a plain
elementwise clamp, so the clip itself is the cause, not a backend bug. The V
clamp before the F16 KV cache stays (V never reaches those values), and the
condition encoder's clamp is untouched. The app also turns the setting off
once on update (settings v5).

## ggml/0001-llamafile-f32-only-on-arm.patch

Applied inside the `ggml` submodule. Upstream switches llamafile (tinyBLAS)
off on SVE / i8mm CPUs, and this build had `GGML_LLAMAFILE` off anyway. With
`-DGGML_LLAMAFILE=ON` (build-android.sh) and this patch, ARM builds use
tinyBLAS for F32 x F32 matmuls only; quantized and F16 matmuls keep the path
they used before. Only F32 matmuls change (tinyBLAS, still F32 math), so the
DiT and LM keep their numerics.

## ggml/0003-hexagon-sin-op.patch

`GGML_OP_SIN` on the Hexagon NPU, for F32 and F16, around the HVX sine that
ROPE and TIMESTEP_EMBEDDING already use. Flash's audio decoder has 32 SIN ops
(its snake activations) and was otherwise all on ggml-hexagon, so each one sent
the activations back to the CPU. It changes the HTP opcode list, so
`libggml-hexagon.so` and the `libggml-htp-v*.so` skels must come from one
build: `build-hexagon.sh` applies `patches/ggml/` too, and the Hexagon cache key
includes them.

## ggml/0004-cpu-conv2d-winograd.patch

Speed, `GGML_OP_CONV_2D` on the CPU only (`ggml_conv_2d_direct`). Flash's audio decoder is 98%
CONV_2D there. Kernels 3 wide in F32 go through Winograd F(4, 3) along the width, half the
multiplies; kernels with up to 4 output channels add scaled source rows instead of building
im2col patches; im2col itself copies whole rows, 16 patches at a time (bit-identical).
Against a double-precision reference the new paths are at 127 dB or better, on x86 and as
ARMv8.6 code under qemu (F16 kernels: 74 dB). `ACE_CONV_WINOGRAD=0` turns Winograd off.
ACE-Step's VAE has 7 and 1 wide kernels: only its last conv (2 outputs) and im2col change path.
