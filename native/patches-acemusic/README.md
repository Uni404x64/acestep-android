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
