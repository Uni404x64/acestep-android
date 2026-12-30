# SynthKit 404: offline AI music generator for Android

**[Download the latest APK](https://github.com/Uni404x64/acestep-android/releases/latest)** | [Website](https://uni404x64.github.io/synthkit-404/)

Describe a song, add lyrics if you want, and your phone generates it. SynthKit 404 is a free, open-source Android app that runs the [ACE-Step 1.5](https://github.com/ACE-Step/ACE-Step-1.5) text-to-music model on the device itself. There's no account, no subscription, no credits and no cloud: once the models are downloaded, it works in airplane mode.

## What it does

- **Text to music:** describe the style, write lyrics or go instrumental, and set the length, tempo, key and language, or leave them on automatic.
- **Cover, Repaint and Extend:** rework a track, redo one section, or continue past its end.
- **Batch queue:** line up 2 to 5 songs and let them render one after another.
- **BYOB (bring your own bot):** copy a prompt into any AI chatbot, paste its answer back, and the song settings fill in.
- **LoRA support** and a two-stage draft you can edit before the final render.
- **Library:** star, rename, re-render, share, or save songs as MP3 or WAV.
- **Runs on what the phone has:** CPU, OpenCL (Adreno), Vulkan, or the Snapdragon Hexagon NPU where the app finds one that works.
- **ACE Music Flash (optional):** a second engine for GGUF files you bring yourself.

## Install

1. Open the [latest release](https://github.com/Uni404x64/acestep-android/releases/latest) on your phone and download the `.apk`. You need a 64-bit ARM phone with Android 10 or newer.
2. Open it. Android asks once to allow installs from your browser.
3. Go to Settings, open Models, and download a pack. **Fast** targets about 3.5 GB of free memory; for **Balanced**, 12 GB of RAM is recommended.
4. Describe a track in Create and tap Generate.

For automatic updates, add `https://github.com/Uni404x64/acestep-android` to [Obtainium](https://github.com/ImranR98/Obtainium).

By default, songs and models live in the app's own storage, so uninstalling removes them. Use **Save to…** for songs you want to keep, and pick a shared folder in **Settings → Models** (like `Download/SynthKit404/models`) to keep models across reinstalls.

On a PC? The [ACE-Step Installer](https://github.com/Uni404x64/ACE-Step-Installer) sets up ACE-Step 1.5 on Windows and Linux. For offline dictation and voices on Android, see [SpeechKit 404](https://github.com/Uni404x64/parakeet-kokoro-android).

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

## Custom catalogs (bring your own GGUF sources)

The built-in catalog lists the MIT models from Serveurperso/ACE-Step-1.5-GGUF. To add your own sources, such as a community fine-tune or a mirror, put a `catalog.json` in the model folder, or use **Settings → Models → Model catalog → Custom catalog**, which has Edit JSON, Import (from a file or an https link), Copy template and Reset.

- **Where it lives:** next to the GGUFs, in whichever model folder is in use. With a shared folder like `Download/SynthKit404/models` it survives reinstalls. The app reads it again on start, on a folder switch, and on every save, import or reset.
- **How it merges:** by `id`. A new id adds an entry. A built-in id (a built-in file's name without `.gguf`, like `acestep-v15-turbo-Q8_0`) overrides that file's `url`, `filename`, `size_bytes`, `sha256`, `license_label` or `recommended`, and `"disabled": true` hides it. Nothing is deleted.
- **If it's broken:** the app shows the line or field that's wrong and uses the built-in catalog until it's fixed.

Fields (`schema_version` is `1`):

| Field | Required | Notes |
|---|---|---|
| `id` | yes | Letters, digits, `.`, `_`, `-` |
| `engine` | new entries | `acestep` (ACE-Step 1.5) or `acemusic` (ACE Music Flash) |
| `role` | new entries | `acestep`: `text_encoder`, `lm`, `dit`, `vae`. `acemusic`: `lm`, `dit`, `decoder` |
| `filename` | new entries | A plain file name ending in `.gguf` |
| `url` | no | `https://` only; `null` = you copy the file into the folder yourself |
| `group`, `variant`, `quant` | no | Where it shows in the list; taken from the file name when left out |
| `size_bytes`, `sha256` | no | The download's size and checksum; without them the server's length is used and nothing is checked |
| `license_label` | no | Shown on the row; default `Custom` |
| `recommended`, `disabled` | no | `true` or `false` |

`packs` (optional) bundles entries for one download: `{ "id", "label", "note", "entries": [ids] }`. Pack entries can be your ids or built-in ids.

```json
{
  "schema_version": 1,
  "entries": [
    {
      "id": "my-finetune-dit-q8",
      "engine": "acestep",
      "role": "dit",
      "group": "Community",
      "variant": "My fine-tune",
      "quant": "Q8_0",
      "filename": "my-finetune-dit-Q8_0.gguf",
      "url": "https://huggingface.co/owner/repo/resolve/main/model.gguf"
    }
  ],
  "packs": [
    { "id": "my-pack", "label": "My pack", "entries": ["my-finetune-dit-q8", "Qwen3-Embedding-0.6B-Q8_0", "vae-BF16"] }
  ]
}
```

The engines find each file's role from the GGUF itself, so a renamed file still lands in its slot. Downloaded custom files show up in Pick models, under On this phone (with Delete), and on Engine and speed for ACE Music Flash. Check the license of anything you add: the app downloads what you point it at and doesn't check licenses.

## Building

CI does everything (`.github/workflows/build.yml`): `build-native` builds
ace-server, am-server (the optional Flash engine) and the ggml backends,
`build-hexagon` builds the NPU backend, `build-apk` signs the APK and, on every push to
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
  Settings → Licenses).
- **One APK per build:** `v0.1.N` carries every backend: CPU, OpenCL, Vulkan
  and the Hexagon NPU. The app's own code is MIT; the APK as a whole also
  bundles the Qualcomm Hexagon runtime libraries above. Hexagon is offered only
  on phones where the app's runtime probe finds the NPU.
- **ACE Music Flash (optional):** Includes the optional open-source `acemusic.cpp` (`am-server`) backend for user-supplied GGUFs (`lm`, `dit`, `decoder`). Weights are not included and have their own license. Model by [ACE Music](https://acemusic.ai). acemusic.cpp is MIT; its adapted reference code is Apache-2.0 and its language detector ports langid.py / py3langid (BSD).
- **Model weights** are not in the APK. The app downloads them when you ask,
  from [Serveurperso/ACE-Step-1.5-GGUF](https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF),
  under their own licenses: ACE-Step 1.5 (MIT) and Qwen3-Embedding-0.6B
  (Apache 2.0).
- SynthKit 404 is not affiliated with ACE Studio, ACE Music or Qualcomm.
