# ACE-Step Mobile

Offline music generation on Android. One APK bundles
[acestep.cpp](https://github.com/ServeurpersoCom/acestep.cpp) (ACE-Step 1.5 in
C++17/GGML) and talks to it over localhost HTTP. No Python, no PyTorch, no JNI.

Status: **Phase 1** (build pipeline). The app currently opens to an engine
check that proves the bundled engine runs on your phone. Generation lands in
Phase 2. See [docs/PLAN.md](docs/PLAN.md).

## How it works

- `native/acestep.cpp` (git submodule) is cross-compiled with the Android NDK
  into a PIE executable shipped as `libace_server.so` (CPU) and
  `libace_server_vk.so` (Vulkan, experimental).
- Android extracts those to the app's native library directory, the one place
  an app may execute files from. The app launches the server with
  `ProcessBuilder`, bound to `127.0.0.1`.
- The Compose UI talks to it with plain HTTP (`/lm`, `/synth`, `/job`, ...).
  See [docs/api-notes.md](docs/api-notes.md).
- Models (GGUF, MIT) download from
  [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF)
  on first run (Phase 2).

## Requirements

- arm64 Android 10+ (API 29). 12 GB RAM recommended for the Balanced pack;
  the Fast pack targets about 3.5 GB free.

## Building

CI does everything (`.github/workflows/build.yml`): native builds for CPU and
Vulkan, then a signed release APK plus `.sha256`. Run it with "Publish a
GitHub Release" ticked, or push a `v*` tag, to get a release.

Locally:

```bash
git clone --recurse-submodules https://github.com/Uni404x64/ace-step-mobile
export ANDROID_NDK_HOME=/path/to/ndk/r27c
bash native/build-android.sh cpu
mkdir -p app/src/main/jniLibs/arm64-v8a
cp native/out/cpu/libace_server.so app/src/main/jniLibs/arm64-v8a/
gradle :app:assembleRelease   # Gradle 8.11+, JDK 17
```

## License

MIT. acestep.cpp and the default models are MIT as well. Keep it that way:
only MIT-compatible code gets bundled.
