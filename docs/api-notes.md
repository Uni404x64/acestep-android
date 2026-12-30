# ace-server API, as verified from source

Read from `native/acestep.cpp/tools/ace-server.cpp` and `src/request.h` at
submodule commit `dea01b4` (2026-12-14). Re-check this file whenever the
submodule moves. Anything below that disagrees with an older README wins.

## CLI

```
ace-server --models <dir> [options]
  --adapters <dir>     LoRA adapters dir (PEFT folders or single .safetensors)
  --device <name>      CPU, Vulkan0, ... (default: best available)
  --keep-loaded        keep models resident between requests (NEVER on mobile)
  --vae-chunk <N>      latent frames per VAE tile (default 1024)
  --vae-overlap <N>    overlap frames per side   (default 64)
  --host <addr>        default 127.0.0.1
  --port <N>           default 8080 (the log prints the requested port, so pick
                       a free one in Kotlin and pass it; port 0 is not reported)
  --max-batch <N>      LM batch limit, clamped 1..9 (default 1)
  --max-seq <N>        KV cache size (default 8192)
  --no-fsm  --no-fa  --no-batch-cfg  --clamp-fp16   debug toggles
```

- Exits 1 with usage on unknown flags or no args. The first stderr line of the
  usage is `acestep.cpp <sha> (<date>)`.
- `--device <unknown>` prints `--device X not found. Available: CPU Vulkan0`
  and exits 1. The Phase 1 engine check uses that as a free device probe.
- Exits 1 at startup if `--models` holds no GGUF. Endpoints whose models are
  missing still register and answer 501.
- Default memory policy is `EVICT_STRICT`: at most one model module resident;
  each job loads, runs, frees. That is what keeps peak RAM phone-sized.
- **No `--threads` flag.** CPU threads = `hardware_concurrency() / 2`
  (`src/backend.h`). Our patch 0001 adds env `ACE_THREADS` and
  `ACE_BACKEND_DIR` (see native/patches/README.md).
- **One `--device` for every stage.** LM, DiT and VAE all run on the same
  backend; per-stage placement would need an upstream change.
- Handles SIGINT/SIGTERM: finishes the running job, drops pending, exits.

## Async job model (confirmed: /job exists)

Every compute endpoint returns `{"id":"<16 hex>"}` immediately and queues the
work on one FIFO worker thread. The client polls:

| Call | Result |
|---|---|
| `GET /job?id=X` | `{"status":"running"\|"done"\|"failed"\|"cancelled"}` |
| `GET /job?id=X&result=1` | result body with its own Content-Type; 404 until done |
| `POST /job?id=X&cancel=1` | sets the cancel flag on a running job |

Max 32 jobs kept; oldest finished ones are evicted, so fetch results promptly.
`GET /logs` is an SSE stream of server stderr (useful for the diagnostic
console and for progress lines).

## Endpoints

| Endpoint | Request | Result (via /job) | Needs |
|---|---|---|---|
| `GET /health` | | `{"status":"ok"}` | |
| `GET /props` | | version, `models{lm,embedding,dit,vae}`, `adapters`, `cli.max_batch`, `default` (full AceRequest), `presets{turbo,sft}` | |
| `POST /lm` | AceRequest JSON or array (`lm_mode`: generate, inspire, format) | JSON array of enriched AceRequests (with `audio_codes` in generate mode) | LM |
| `POST /synth` | AceRequest JSON/array, or multipart/form-data with request JSON plus source audio or `src_latents` | `multipart/mixed; boundary=ace-batch-boundary`: per track one audio part (`audio/mpeg` or `audio/wav`) then one `latent` part (`application/octet-stream`, raw f32 [T*64]) | DiT + text enc + VAE |
| `POST /understand` | multipart: `audio` or `src_latents`, optional `request` JSON | multipart/mixed: JSON part, optional latent part | LM + DiT + VAE |
| `POST /vae` | multipart: audio (encode) or `src_latents` (decode) | raw latent bytes, or audio | VAE |
| `GET /` | | embedded upstream web UI (gzip) | |

Multipart/mixed parsing: split on `--ace-batch-boundary`, each part has
headers, blank line, body, trailing CRLF; closing delimiter has `--` suffix.

Latents are raw little-endian f32, 64 channels, time-major, no header, at most
15000 frames.

## AceRequest fields (src/request.h)

Text: `caption`, `lyrics`. Metadata (0/"" = unset, LM fills it):
`bpm`, `duration`, `keyscale`, `timesignature`, `vocal_language`.
Generation: `lm_batch_size`, `synth_batch_size`, `seed` (-1 random).
LM: `lm_temperature` .85, `lm_cfg_scale` 2.0, `lm_top_p` .9, `lm_top_k` 0,
`lm_negative_prompt`, `lm_seed`, `use_cot_caption`, `lm_mode`, `lm_model`.
Codes: `audio_codes` (comma-separated ints; empty = text2music).
DiT: `inference_steps` (0 auto: turbo 8, sft 50), `guidance_scale` (0 auto),
`shift` (0 auto), `solver` (euler, sde, dpm3m, stork4), `stork_substeps`,
`custom_timesteps`, `dcw_scaler`, `dcw_high_scaler`, `dcw_mode`.
Cover/repaint: `audio_cover_strength` 1.0, `cover_noise_strength` 0,
`repainting_start` 0, `repainting_end` -1, `task_type` (text2music, cover,
cover-nofsq, repaint, lego, extract, complete), `track`.
Post: `latent_shift`, `latent_rescale`, `peak_clip` 10, `mp3_bitrate` 128.
Output: `output_format` = `mp3` | `wav16` | `wav24` | `wav32` (no FLAC).
Models: `synth_model`, `lm_model`, `vae`, `adapter`, `adapter_scale`.

## Two-stage flow mapping

Stage 1 = `POST /lm` (generate) -> poll -> array of AceRequests with
`audio_codes`. That JSON is exactly what the Stage 1 Draft Editor edits.
Stage 2 = `POST /synth` with the (edited) AceRequest -> poll -> multipart audio
plus latent. Re-render from the library = re-POST the saved AceRequest to
`/synth`; the LM pass is skipped because `audio_codes` is already filled.
