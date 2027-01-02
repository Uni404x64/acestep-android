# SynthKit 404: real AI music, generated on your phone, fully offline

**[Download the latest APK](https://github.com/Uni404x64/acestep-android/releases/latest)** | [Website](https://uni404x64.github.io/synthkit-404/)

Your phone can write songs now. Not "send a prompt to somebody's server and wait in line" songs. Actual full tracks with vocals, generated on the phone itself by the [ACE-Step 1.5](https://github.com/ACE-Step/ACE-Step-1.5) text-to-music model, running on the CPU, the GPU or the Snapdragon NPU.

No account. No subscription. No credits. No cloud. Once the models are on the phone, it works in airplane mode, in a basement, or on a bus with one bar of signal. SynthKit 404 is free and open source, built by one person who wanted this to exist.

## What you get

You describe a song, write lyrics if you want them, and the phone renders it. Then you keep going: rework a track with **Cover**, redo one section with **Repaint**, or keep it playing past its end with **Extend**. Line up 2 to 5 songs in the **Batch queue** and walk away while they render one after another.

Stuck on what to write? **BYOB (bring your own bot)** gives you a prompt to paste into any AI chatbot; paste its answer back and the song settings fill in. There's **LoRA support**, a two-stage draft you can edit before the final render, and a **Library** where you star, rename, re-render, share, or save songs as MP3 or WAV.

It runs on whatever your phone has: CPU, OpenCL (Adreno), Vulkan, or the Snapdragon Hexagon NPU where the app finds one that works. And if you want a second engine, **ACE Music Flash (optional)** runs GGUF files you bring yourself, with an optional de-hiss pass.

## Install

1. Open the [latest release](https://github.com/Uni404x64/acestep-android/releases/latest) on your phone and download the `.apk`. You need a 64-bit ARM phone with Android 10 or newer.
2. Open it. Android asks once to allow installs from your browser.
3. Go to Settings, open Engine and models, and download a pack. **Fast** targets about 3.5 GB of free memory; for **Balanced**, 12 GB of RAM is recommended.
4. Describe a track in Create and tap Generate.

Fair warning: that first model download is big, and the first render makes your phone work like it's doing its taxes. Plug it in, let it cook, and after that it just works.

For automatic updates, add `https://github.com/Uni404x64/acestep-android` to [Obtainium](https://github.com/ImranR98/Obtainium).

By default, songs and models live in the app's own storage, so uninstalling removes them. Use **Save to…** for songs you want to keep, and pick a shared folder in **Settings → Engine and models** (like `Download/SynthKit404/models`) to keep models across reinstalls.

On a PC? The [ACE-Step Installer](https://github.com/Uni404x64/ACE-Step-Installer) sets up ACE-Step 1.5 on Windows and Linux. For offline dictation and voices on Android, see [SpeechKit 404](https://github.com/Uni404x64/parakeet-kokoro-android).

## Add a model

Go to Settings → Engine and models → + Add model and paste a Hugging Face repo (`owner/repo`, `owner/repo @Q8_0`, or its link), or tap Ask an AI to have any chatbot pick the best compatible model for your phone's hardware and the engine you picked (its answer ends in a code block you can copy in one tap). SynthKit works with split GGUF files made for `acestep.cpp` or `acemusic.cpp`. Each model has its own license, so check it before using one.

**Flash de-hiss (optional):** Flash can run Hissyfilter on each song after the decoder. Get the file from [mcnameface/ACE-Music-v1-Flash-hissyfilter](https://huggingface.co/mcnameface/ACE-Music-v1-Flash-hissyfilter) (`hissyfilter.safetensors`) or use the small GGUF conversion made with [HOT-Step-CPP](https://github.com/scragnog/HOT-Step-CPP)'s converter, then paste its link in + Add model or use Import GGUFs in the Flash panel. SynthKit finds it by what's inside and shows a De-hiss strength slider (1 is the release's setting, 0 turns it off). The weights are not included: they're under the ACE Music v1 Flash Community License, for personal use within its terms.

**Fresh engine for every song (both engines):** each song starts on a new engine process, like the first one after opening the app. Batch → **Repeat test** renders one song three times and gives each a fingerprint (Library → More → Details), so you can see whether your phone carries anything over. Turn it off in Settings → Engine and models.

**Flash and your words:** Flash normally rewrites your description before it makes the music. **Keep my description** (Create → Tune, on by default) sends it on word for word, and Batch → **Lock test** makes the same song with and without it so you can hear which you like. Flash has its own BYOB prompt: the chatbot only lists what you asked for, and the app writes the description from that list. Lyrics can go past upstream's 4,096 characters. The sound model itself reads about 6,000 to 8,000 characters of English and about 3,500 of Japanese, Korean or Chinese, and BYOB warns you past that.

**Flash A/B tests:** Create → Tune → Reuse the last song's music renders the newest Flash song's music codes, plan and seeds again, so the LM doesn't run and only the engine side (DiT, decoder, de-hiss, steps, backend) changes. Tune → Nerd knobs has the Flash LM's sampling (temperature, Top-P, Top-K, repetition penalty and its window); the log's `[Sampling]` lines show what ran.

**Flash hybrid renderer (bring your own model):** Flash's music is a stream of 25 Hz semantic codes, 25 integers per second in `[0, 32768)`, and every Flash song now saves them next to itself as `semantic.json` (a flat JSON array, no vocabulary offsets or stop tokens: the same contract as [audio.cpp](https://github.com/0xShug0/audio.cpp)). With **Create → Tune → Renderer → Hybrid**, Flash writes the plan and the codes and stops before its own DiT and decoder, its engine is shut down to free the memory, and audio.cpp's YuE2 renderer turns the codes into 48 kHz stereo with GGUFs you supply in audio.cpp's YuE2 layout: the acoustic renderer (Q4_0, Q8_0 or BF16; RS-FTW single-file exports too) and the VAE (F32 for the cleanest highs, F16 for less memory), plus its four sidecar files. YuE2's own planner (CoT) stays off, your description and lyrics go in as its conditioning, and the song gets the same -16 LUFS master as Flash songs, without the de-hiss pass. Recommended on a phone: CoT off, 12 acoustic steps, guidance 1.0, a Q4_0 renderer with an F32 VAE. **Library → More → Re-render (Hybrid)** renders any saved Flash song's codes this way as a new song called "Title (Hybrid)", without running Flash again. Add the files in Settings → Engine and models → Hybrid renderer (import, or paste a direct link you have). It runs on the CPU for now.

## How it works (for the nerds)

If you just want music, you can stop reading here. If you want to know how a phone pulls this off:

- `native/acestep.cpp` (git submodule) is cross-compiled with the Android NDK into `libace_server.so` (a PIE executable) plus ggml backend modules loaded at runtime: CPU (best variant for the SoC), OpenCL (Adreno), Vulkan.
- Android extracts those to the app's native library directory, the one place an app may execute files from. The app launches the server with `ProcessBuilder`, bound to `127.0.0.1`.
- The Compose UI talks to it with plain HTTP (`/lm`, `/synth`, `/job`, ...). See [docs/api-notes.md](docs/api-notes.md).
- Optional: `native/acemusic.cpp` (git submodule) builds `libam_server.so` against the same ggml tree, for the ACE Music Flash engine.
- Optional: `native/audio.cpp` (git submodule, Apache-2.0, v0.9.9) builds `libaudiocpp_cli.so` with its YuE2 model only, static and CPU only, for the hybrid renderer. The app runs it once per song on the `semantic.json` Flash wrote (`stop_after`-style codes-only Flash run: `native/patches-acemusic/0014-codes-only.patch`).
- Models (GGUF, MIT) download from [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF) when you pick them.

### Building

CI does everything (`.github/workflows/build.yml`): `build-native` builds ace-server, am-server (the optional Flash engine) and the ggml backends, `build-hexagon` builds the NPU backend, `build-apk` signs the APK and, on every push to `main`, publishes release `v0.1.<run>` with the APK and its `.sha256`.

Release signing uses four Actions secrets: `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`. Without them the APK is signed with a debug key that CI keeps cached.

Locally:

```bash
git clone --recurse-submodules https://github.com/Uni404x64/acestep-android
export ANDROID_NDK_HOME=/path/to/ndk/r27c
ENABLE_VULKAN=0 ENABLE_OPENCL=0 bash native/build-android.sh   # CPU only
mkdir -p app/src/main/jniLibs/arm64-v8a
cp native/out/*.so app/src/main/jniLibs/arm64-v8a/
gradle :app:assembleRelease   # Gradle 8.11+, JDK 17
```

## License & Third-Party Notices

The short version: the app's own code is MIT, the APK also carries third-party parts with their own licenses, and no model weights ship inside it. The full list and every required notice are in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md), also inside the app at Settings → Licenses.

- **Source code:** MIT ([`LICENSE`](LICENSE)). That covers the code written for this project only.
- **Release APKs** also bundle compiled third-party components: acestep.cpp, ggml, cpp-httplib, yyjson, minimp3, LLVM libc++, AndroidX/Compose/Media3, OkHttp, Kotlin libraries, and the Qualcomm Hexagon acceleration modules `libggml-hexagon.so` / `libggml-htp-v*.so`, which are compiled in CI with Qualcomm's Hexagon SDK toolchain and are **not** covered by this project's MIT license. Nothing from the Hexagon SDK itself is in this repository.
- **One APK per build:** `v0.1.N` carries every backend: CPU, OpenCL, Vulkan and the Hexagon NPU. Hexagon is offered only on phones where the app's runtime probe finds the NPU.
- **ACE Music Flash (optional):** the open-source `acemusic.cpp` (`am-server`) backend for user-supplied GGUFs (`lm`, `dit`, `decoder`). Weights are not included and have their own license. Model by [ACE Music](https://acemusic.ai). acemusic.cpp is MIT; its adapted reference code is Apache-2.0 and its language detector ports langid.py / py3langid (BSD). The optional Hissyfilter de-hiss pass is ported from HOT-Step-CPP (MIT), itself a port of Apache-2.0 reference code; its weights are not included.
- **Hybrid renderer (optional):** [audio.cpp](https://github.com/0xShug0/audio.cpp) by ShugoAI LLC, Apache-2.0, built from its source with its YuE2 model only. It carries its own ggml (MIT) and small vendored libraries (cJSON, cpp-httplib, libyaml, utf8proc, the llama.cpp tokenizer: MIT; lz4: BSD-2-Clause; sentencepiece: Apache-2.0). Notices and license texts are in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
- **Model weights** are not in the APK. The app downloads them when you ask, from [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF), under their own licenses: ACE-Step 1.5 (MIT) and Qwen3-Embedding-0.6B (Apache 2.0).
- SynthKit 404 is not affiliated with ACE Studio, ACE Music, ShugoAI, the YuE authors or Qualcomm.

### Third-Party Model Weights & Licenses

SynthKit 404 is an open-source, offline, bring-your-own-model inference runner. **It ships zero model weights**, doesn't mirror or redistribute third-party checkpoints, and its MIT license covers only the application code, never weights you import.

Any weights you import keep their original upstream licenses, and you're responsible for getting them lawfully and following their terms. For example, upstream YuE2 weights are non-commercial (CC BY-NC 4.0, and CC BY-NC-SA 4.0 for the RS-FTW variants), and the ACE Music V1 Flash weights are under the ACE Music V1 Flash Community License, with its own attribution and commercial or service restrictions. Nothing in SynthKit 404 grants you rights to third-party weights, commercial or otherwise.
