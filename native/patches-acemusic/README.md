# acemusic.cpp patches

Applied in order by `native/build-android.sh` to the `native/acemusic.cpp`
submodule (never to acestep.cpp; those live in `../patches/`).

## 0001-android-threads-backend-dir-cpu-stages.patch

`src/backend.h` plus the six `backend_release` call sites:

- `ACE_THREADS`: CPU thread count (upstream uses cores / 2).
- `ACE_BACKEND_DIR`: load ggml backend modules only from this folder, so the
  app offers only the backend the user picked (same as acestep.cpp patch 0001).
- `ACE_CPU_STAGES`: comma-separated stage labels (`LM`, `DiT`, `AudioDecoder`,
  ...) that run on the CPU whatever `--device` says. Such a stage gets its own
  CPU lane, so it never shares or frees the GPU/NPU lane of the other stages.
  The app sets `AudioDecoder` by default (Flash's decoder is sin-heavy) and
  `LM` when "LM runs on: CPU" is picked.

## 0002-decoder-progress-and-cancel.patch

`src/audio-decoder.h` and `src/pipeline.h`:

- One line per decoder tile, `[AudioDecoder] Chunk i/n: frames a to b of T, ms`,
  so the app can show decoding progress instead of sitting at the DiT's 100%.
- The decoder polls the job's cancel flag before every tile, so Cancel stops a
  long CPU decode instead of waiting for it to finish.
- With `--low-vram` the pipeline logs `[Pipeline] Stage: AudioDecoder` when the
  DiT is done and the decoder takes its place.

## 0004-decoder-npu-add.patch

`src/audio-decoder.h`: a decoder block that only doubles the frequency adds
the skip through an interleaved view that ggml-hexagon can't add. When the
decoder's device doesn't support that add, the view is copied first
(`ggml_cont`), so the block stays on the NPU. CPU, CUDA and Vulkan keep the
original graph. About 30 more graph tensors at most, well under the 1024 of
`AUDIO_DECODER_GRAPH_NODES` (the graph is about 500).

## 0005-text-encoders-on-cpu-stats-nan-trace.patch

`src/dit.h`, `src/dit-sample.h`, `src/audio-decoder.h`, new `src/tensor-stats.h`:

- On a Hexagon device the two text encoders run on the CPU. The lyric encoder's
  hidden states exceed the F16 range by design, and the HMX matmul writes F16
  output, so they became Inf, then NaN in every latent (silent WAV).
  `ACE_CPU_STAGES=TextEncoder` does it on any device, `ACE_NPU_TEXT_ENCODER=1`
  puts them back on the NPU.
- `[Stats]` lines after each encoder, the first DiT step, the latent, the
  spectrum and the PCM. NaN or Inf before the decoder fails the job at once.
- `ACE_NAN_TRACE=1` (Engine debug field) names the first graph node that yields
  NaN or Inf. It runs node by node, so it is slow and fusions are off.

## 0006-op-check.patch

New `src/op-check.h`, hooks in `src/dit.h`, `src/dit-sample.h` and
`src/audio-decoder.h`: `ACE_OP_CHECK=1` (or `dit`, or `decoder`, in the Engine debug
field) compares every operation of the first DiT evaluation and of one short decoder
window with the CPU, each from the same inputs. `[Check]` lines give the worst SNR per
operation and name every node that is off. Off by default, no effect on the song.

## 0007-op-check-full.patch

`ACE_OP_CHECK=full` (Engine debug field) decodes one whole tile as a render does, node by
node, and on the CPU, then logs the SNR of the audio and of five frequency bands. **The
song opens with that tile twice**, the device's first and the CPU's second, so it is for
debugging only. It also compares the first DiT evaluation, normal against node by node.
Adds about a minute of CPU time and a second copy of the decoder in memory. For every
mode, matmuls are now compared with F32 weights on the CPU and a 45 dB bar.

## 0008-listening-master.patch

New `src/master.h`, hook in `tools/am-server.cpp`. The WAV and MP3 writers hard-clip the
decoder's peaks at full scale. Like the official app, songs now go to -16 LUFS and through
a 4x oversampled soft limiter before they are encoded (a `[Master]` log line gives the
numbers). `ACE_MASTER=0` in the Engine debug field turns it off.

## 0009-hissyfilter.patch

New `src/hissyfilter.h`, ported from HOT-Step-CPP's `engine/src/post/hissyfilter.h` (MIT,
Copyright (c) 2026 Rob (scragnog) and HOT-Step CPP contributors), plus its hook in
`tools/am-server.cpp`. `--hissyfilter <file>` (the GGUF conversion or the official
`hissyfilter.safetensors`; no weights ship) de-hisses each song after the decoder has left
the store and before the 0008 master, in 3 s chunks on the device (the Hexagon NPU on the
phone). It starts again on the CPU when a conv, norm or GELU node lands on the CPU, the
device fails or the output is not finite. `hissyfilter_strength` in the `/synth` body (0 to
1.5, default 1, 0 = off) sets the strength, and a `[Hissyfilter]` line logs the backend,
strength, time per chunk and total. `ACE_HISSYFILTER_CPU=1` in the Engine debug field skips
the NPU, for timing and NPU-vs-CPU checks. The STFT uses a small radix-2 FFT of its own in
place of pocketfft.

## 0010-faster-save.patch

Since 0008 the de-hiss, the master and the encoder all wait for the whole song, which the
app showed as one long "Saving the file". The master's limiter now runs each channel's 1 s
blocks on every core (same output bit for bit). On the CPU the Hissyfilter uses 6 s chunks:
each chunk shares 2 s with its neighbours, so a 3 s chunk moves on by 1 s and a 6 s chunk by
4 s, half the work for the same output. The device keeps 3 s. `ACE_HISSYFILTER_CHUNK=<seconds>`
(3 to 60) sets both. `[Save] de-hissing`, `[Save] mastering`, `[Save] encoding` and
`[Hissyfilter] chunk i/N` lines let the app show which step the song is on.

## 0011-hissy-device-chunks-sampling-log.patch

On the S25's NPU the Hissyfilter took 0.99 s per 3 s chunk, 200 chunks for a 202 s song,
because each chunk moves on by only 1 s. The device now runs 8 s chunks (a 6 s step, about
900 MB, 2.2x less work, same output) and falls back to 3 s chunks, then the CPU. The log
names the first nodes a device graph leaves on the CPU. Each job also logs its language
model sampling per stage (`[Sampling] plan: temperature ..., top_k ..., top_p ...,
repetition_penalty ..., penalty_window ...`), or `[Sampling] none` when the request brings
its music codes.

## 0012-text-limit.patch

`src/prompt.h`, `src/render.h`. Upstream refuses a caption plus lyrics past 4096 characters. That
is a plain `prompt[:4096]` in the reference code, not a size of the model. It is now 12000, a
sanity check. What does run out is the DiT's lyric condition, 2048 tokens (about 6300 to 8500
characters of English, 3400 to 3700 of Japanese, Korean or Chinese), which was cut in silence:
`[Render] WARNING` now says so. Tested with one 5504 character rap, sung to its last line.

## 0013-decoder-f32-kernels-on-cpu.patch

`src/audio-decoder.h`, the same change as `../patches/0005` made for ACE-Step's VAE: on a CPU
backend the decoder's conv kernels stay F32 instead of F16, so they take tinyBLAS and
`../patches/ggml/0004`. GPU and NPU keep F16. 698 MB of weights instead of 353 MB while the
decoder is loaded. On a 2 core x86 PC with this app's ggml settings, 48 real latent frames went
from 88.0 s to 18.9 s (4.6x), output at 68 dB, the F16 rounding. The S25 still needs a run.
`ACE_DECODER_WEIGHTS=f16|f32` forces one; the load log names it.

## 0014-codes-only.patch

`src/request.h`, `src/request.cpp`, `src/pipeline.h`. A request field `render` (default true):
false stops after the music codes, so the DiT and the decoder never load, and each track's
replay carries its plan, score and codes. The app's hybrid renderer uses it: Flash writes the
25 Hz codes (`[0, 32768)`, the same values audio.cpp's `ace_music` exports as `semantic.json`),
the Flash engine is stopped, and audio.cpp's YuE2 renders them. The log says
`[Pipeline] Codes only: song 0, N music codes (S s), no DiT or decoder`.
