# SynthKit 404

Offline music generation on Android. One APK bundles
[acestep.cpp](https://github.com/ServeurpersoCom/acestep.cpp) (ACE-Step 1.5 in
C++17/GGML) and talks to it over localhost HTTP. No Python, no PyTorch, no JNI.

Pick a model pack in 📱 Phone → Models, describe a track in Create and hit
Generate. Everything renders on the phone: CPU, OpenCL, Vulkan, or the
Snapdragon Hexagon NPU where the app's probe finds one. Also in the box:
Library with re-render and per-song logs, Cover / Repaint / Extend, LoRA,
BYOB (paste JSON from any chatbot), a 2-5 song batch queue, and the optional
ACE Music Flash engine for GGUFs you bring yourself.

## How it works

- `native/acestep.cpp` (git submodule) is cross-compiled with the Android NDK
  into `libace_server.so` (a PIE executable) plus ggml backend modules loaded
  at runtime: CPU (best variant for the SoC), OpenCL (Adreno), Vulkan.
- Android extracts those to the app's native library directory, the one place
  an app may execute files from. The app launches the server with
  `ProcessBuilder`, bound to `127.0.0.1`.
- The Compose UI talks to it with plain HTTP (`/lm`, `/synth`, `/job`, ...).
  See [docs/api-notes.md](docs/api-notes.md).
- Optional: `native/acemusic.cpp` (git submodule) builds `libam_server.so`
  against the same ggml tree, for the ACE Music Flash engine.
- Models (GGUF, MIT) download from
  [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF)
  when you pick them.

## Requirements

- arm64 Android 10+ (API 29). 12 GB RAM recommended for the Balanced pack;
  the Fast pack targets about 3.5 GB free.

## Building

CI does everything (`.github/workflows/build.yml`): `build-native` builds
ace-server and the backends, `build-apk` signs the APK and, on every push to
`main`, publishes release `v0.1.<run>` with the APK and its `.sha256`.

Release signing uses four Actions secrets: `ANDROID_KEYSTORE_BASE64`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
Without them the APK is signed with a debug key that CI keeps cached.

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

- **Source code:** MIT ([`LICENSE`](LICENSE)). That covers the code written
  for this project only.
- **Release APKs** also bundle compiled third-party components: acestep.cpp,
  ggml, cpp-httplib, yyjson, minimp3, LLVM libc++, AndroidX/Compose/Media3,
  OkHttp, Kotlin libraries, and the
  Qualcomm Hexagon acceleration modules `libggml-hexagon.so` /
  `libggml-htp-v*.so`, which are compiled in CI with Qualcomm's Hexagon SDK
  toolchain and are **not** covered by this project's MIT license. Nothing
  from the Hexagon SDK itself is in this repository.
  Full list, licenses and required notices:
  [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md) (also inside the app:
  📱 Phone Settings → Setup → Licenses & Third-Party Notices).
- **One APK per build:** `v0.1.N` carries every backend: CPU, OpenCL, Vulkan
  and the Hexagon NPU. The app's own code is MIT; the APK as a whole also
  bundles the Qualcomm Hexagon runtime libraries above. Hexagon is offered only
  on phones where the app's runtime probe finds the NPU. Earlier builds also
  had a separate `npu-v0.1.N` prerelease; that split is gone, so an Obtainium
  `npu` filter or prerelease tracking can be removed.
- **ACE Music Flash (optional):** Includes the optional open-source `acemusic.cpp` (`am-server`) backend for user-supplied GGUFs (`lm`, `dit`, `decoder`). Weights are not included and have their own license. Model by [ACE Music](https://acemusic.ai). acemusic.cpp is MIT; its adapted reference code is Apache-2.0 and its language detector ports langid.py / py3langid (BSD).
- **Model weights** are not in the APK. The app downloads them when you ask,
  from [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF),
  under their own licenses: ACE-Step 1.5 (MIT) and Qwen3-Embedding-0.6B
  (Apache 2.0).
