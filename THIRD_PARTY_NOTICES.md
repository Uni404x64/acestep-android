# Third-Party Notices — SynthKit 404

SynthKit 404's own source code is licensed under the MIT License (see `LICENSE`,
Copyright (c) 2026 Uni404x64). That license covers only the code written for this
project. The components listed below are third-party works. Each stays under its
own license, and none of them is relicensed by this project. Release APKs also
contain native libraries compiled in CI from third-party source with third-party
toolchains (listed below); those binaries are covered by the licenses of the
sources and toolchain runtimes they were built from, not by this project's MIT
license.

Model weights are not part of the APK. The app downloads them at the user's
request, from the URLs shown in the app, under the model licenses listed at the
end of this file.

This file is generated from the repository root and bundled into the APK as
`assets/THIRD_PARTY_NOTICES.md` (Phone Settings → Setup → Licenses & Third-Party
Notices).

---

## 1. Native engine and vendored C/C++ libraries (in every APK)

### acestep.cpp
- Upstream: https://github.com/ServeurpersoCom/acestep.cpp
- License: MIT — Copyright (c) 2023-2026 The acestep.cpp authors
- Shipped as: `libace_server.so` (the `ace-server` executable). Includes
  acestep.cpp's own MP3 encoder (`mp3/`), WAV reader, resampler and tokenizer
  code, all MIT. Two small local patches (`native/patches/`) are MIT too.
- Also embedded inside `libace_server.so`: acestep.cpp's prebuilt web UI bundle
  (`tools/public/index.html.gz`). SynthKit 404 never serves or shows it (the
  server listens on 127.0.0.1 only), but it is in the binary. Its runtime
  dependencies are listed under "Embedded web UI" below.

### acemusic.cpp (optional ACE Music Flash engine)
- Upstream: https://github.com/ServeurpersoCom/acemusic.cpp
- License: MIT — Copyright (c) 2023-2026 The acemusic.cpp authors
- Shipped as: `libam_server.so` (the `am-server` executable), built against the
  same ggml tree as acestep.cpp. One small local patch (`native/patches-acemusic/`,
  MIT) adds the thread count, backend folder and CPU-stage switches.
- Adapted reference code in `src/` is under the Apache License 2.0 (upstream file
  `src/ACE-Music-V1-Flash.LICENSE`); its full text is in section 5.
- The language detector (`src/langid.h`) ports the classifier of langid.py
  (Copyright (c) 2011 Marco Lui, BSD 2-Clause) with the model of py3langid 0.3.0
  (Copyright (c) 2021 Adrien Barbaresi, BSD 3-Clause); its tables live in the
  user's DiT GGUF. BSD texts are in section 5.
- Also embedded: acemusic.cpp's prebuilt web UI bundle (Svelte, @lucide/svelte,
  yaml, vite-plugin-singlefile), never served or shown by SynthKit 404.
- Model by ACE Music (https://acemusic.ai). Flash weights are not included and
  have their own license (ACE Music v1 Flash Community License Agreement); the
  user brings them.

### ggml
- Upstream: https://github.com/ggml-org/ggml (pinned as a submodule of acestep.cpp)
- License: MIT — Copyright (c) 2023-2026 The ggml authors
- Shipped as: `libggml.so`, `libggml-base.so`, `libggml-cpu-android_*.so`,
  `libggml-opencl.so`, `libggml-vulkan.so`, `libggml-hexagon.so` and the
  `libggml-htp-v*.so` NPU kernels (see section 2 for the Qualcomm toolchain part).
- The OpenCL backend is built with ggml's own Adreno-optimized OpenCL C kernels
  (source, MIT). Qualcomm's separately licensed "Adreno binary kernel library"
  (`GGML_OPENCL_USE_ADRENO_BIN_KERNELS`) is **not** used or downloaded.

### cpp-httplib (vendored in acestep.cpp)
- Upstream: https://github.com/yhirose/cpp-httplib — version 0.44.0
- License: MIT — Copyright (c) 2017 yhirose (header: Copyright (c) 2026 Yuji Hirose)

### yyjson (vendored in acestep.cpp)
- Upstream: https://github.com/ibireme/yyjson — version 0.12.0
- License: MIT — Copyright (c) 2020 YaoYuan <ibireme@gmail.com>

### minimp3 (vendored in acestep.cpp, MP3 decoding)
- Upstream: https://github.com/lieff/minimp3
- License: CC0 1.0 (public domain dedication). No attribution required; listed for completeness.

### MP3 encoding
- acestep.cpp's own encoder (`mp3/mp3enc*.h`), MIT. It is **not** LAME and links
  no LGPL code (it only mentions LAME's psychoacoustic approach in comments).

### LLVM libc++ (`libc++_shared.so`, from the Android NDK)
- Upstream: https://llvm.org — shipped from Android NDK r29
- License: Apache License 2.0 with LLVM Exceptions — Copyright (c) LLVM Project contributors

### Khronos headers used at build time
- OpenCL-Headers (https://github.com/KhronosGroup/OpenCL-Headers) — Apache License 2.0,
  Copyright (c) The Khronos Group Inc.
- OpenCL-ICD-Loader (https://github.com/KhronosGroup/OpenCL-ICD-Loader) — Apache License 2.0.
  Built only to link against; **not shipped**. At runtime `libggml-opencl.so` loads the
  phone's own `libOpenCL.so` from `/vendor`.
- Vulkan-Headers (https://github.com/KhronosGroup/Vulkan-Headers) — Apache License 2.0
  (parts MIT), Copyright (c) The Khronos Group Inc.
- SPIRV-Headers (https://github.com/KhronosGroup/SPIRV-Headers) — MIT-style Khronos license,
  Copyright (c) The Khronos Group Inc.
- `libggml-vulkan.so` uses the phone's system `libvulkan.so`; no Vulkan loader is shipped.

### Embedded web UI (inside `libace_server.so`, unused by the app)
Runtime packages bundled into acestep.cpp's single-file web UI:
- Svelte 5 — MIT — Copyright (c) 2016-2026 Svelte contributors
- @lucide/svelte (Lucide icons) — ISC — Copyright (c) Lucide Contributors
  (portions derived from Feather, MIT, Copyright (c) 2013-2023 Cole Bemis)
- yaml — ISC — Copyright Eemeli Aro
- clsx — MIT — Copyright (c) Luke Edwards
- esm-env — MIT — Copyright (c) Ben McCann
- devalue — MIT — Copyright (c) Rich Harris

---

## 2. Qualcomm Snapdragon acceleration components

Every release APK (one APK per build since the NPU split was dropped) contains these files;
the app loads them only on phones where its probe finds a Hexagon NPU. They are **not covered by SynthKit 404's MIT license**:

- `libggml-hexagon.so` — ggml's Hexagon backend (MIT source), compiled for Android
  with the Android NDK. It includes FastRPC stub code generated by Qualcomm's `qaic`
  IDL compiler from ggml's MIT `htp_iface.idl`, and is compiled against Qualcomm
  Hexagon SDK headers.
- `libggml-htp-v73.so`, `libggml-htp-v75.so`, `libggml-htp-v79.so`, `libggml-htp-v81.so`,
  `libggml-htp-v85.so` — ggml's NPU kernels (MIT source) compiled for the Qualcomm
  Hexagon DSP with the Qualcomm Hexagon Tools 21.0.04 compiler and linked against the
  Hexagon toolchain's C runtime (`-lc`). They run only on the Hexagon NPU of
  Snapdragon devices.

Built in CI inside `ghcr.io/snapdragon-toolchain/arm64-android:v0.8`
(sha256:e39e5e9c0957550a92c0de756b7556d81196c7c7f7328ed80de252bfb4878adf), which
contains the Qualcomm Hexagon SDK 6.7.0.1 and Hexagon Tools 21.0.04. Same recipe and
image as upstream llama.cpp's public `android-arm64-snapdragon` release builds.

Terms that apply to these components:
- Portions are Copyright (c) Qualcomm Technologies, Inc. and/or its affiliates, and
  are subject to Qualcomm's terms for the Hexagon SDK and Hexagon Tools.
- No part of the Hexagon SDK or Hexagon Tools (headers, libraries, tools, installers)
  is included in this repository or redistributed on its own. Only the compiled
  ggml components above ship, inside the APK.
- They are intended only for use with Qualcomm Snapdragon hardware, via the phone's
  own FastRPC driver (`libcdsprpc.so`) and DSP runtime, which the app does not ship.
- Do not reverse engineer, decompile or disassemble the Qualcomm-derived parts of
  these binaries except as allowed by applicable law.
- Qualcomm, Snapdragon, Hexagon and Adreno are trademarks of Qualcomm Incorporated.
  SynthKit 404 is not affiliated with, sponsored or endorsed by Qualcomm.
- These components are provided "AS IS", without warranty of any kind.

---

## 3. Android / Kotlin libraries (in every APK)

All Apache License 2.0 unless noted. Copyright (c) The Android Open Source Project
(AndroidX, Jetpack Compose, Media3), JetBrains s.r.o. and contributors (Kotlin,
kotlinx), Square, Inc. (OkHttp, Okio).

| Library | Version | License |
|---|---|---|
| Kotlin standard library | 2.1.0 | Apache 2.0 |
| kotlinx-coroutines-android | 1.9.0 | Apache 2.0 |
| kotlinx-serialization-json | 1.7.3 | Apache 2.0 |
| AndroidX Core KTX | 1.15.0 | Apache 2.0 |
| AndroidX Lifecycle (runtime, compose, viewmodel, service) | 2.8.7 | Apache 2.0 |
| AndroidX Activity Compose | 1.9.3 | Apache 2.0 |
| AndroidX Navigation Compose | 2.8.5 | Apache 2.0 |
| Jetpack Compose (BOM 2024.12.01: UI, Material 3, Material Icons Extended) | BOM | Apache 2.0 |
| AndroidX Media3 ExoPlayer, Media3 Session | 1.5.1 | Apache 2.0 |
| OkHttp | 4.12.0 | Apache 2.0 |
| Okio (via OkHttp) | 3.x | Apache 2.0 |

Plus their transitive AndroidX dependencies (all Apache 2.0). JUnit 4.13.2 (EPL 1.0)
is used only for tests and is not in the APK.

---

## 4. AI models (downloaded separately by the user, NOT in the APK)

Downloaded at runtime from https://huggingface.co/Serveurperso/ACE-Step-1.5-GGUF
(GGUF conversions published under MIT, base model ACE-Step/Ace-Step1.5).

| Model files | Upstream | License |
|---|---|---|
| `acestep-v15-*` DiT checkpoints, `vae-BF16` | ACE-Step 1.5 (https://huggingface.co/ACE-Step/Ace-Step1.5) | MIT |
| `acestep-5Hz-lm-*` (0.6B / 1.7B / 4B LM) | ACE-Step 1.5, Qwen3-based | MIT (as published by ACE-Step) |
| `Qwen3-Embedding-0.6B-*` text encoder | Qwen/Qwen3-Embedding-0.6B (https://huggingface.co/Qwen/Qwen3-Embedding-0.6B) | **Apache 2.0** (not MIT) — Copyright (c) Alibaba Cloud / Qwen Team |

**ACE Music Flash (optional engine):** no Flash weights are included or downloaded
by the app. Users import their own `lm`, `dit` and `decoder` GGUFs; those weights
are under ACE Music's own license (ACE Music v1 Flash Community License Agreement,
https://huggingface.co/ACE-Music/ACE-Music-V1-Flash). Model by ACE Music,
https://acemusic.ai.

Audio you generate with these models is subject to the model licenses and to the
law where you use it; SynthKit 404 makes no claim on it.

---

## 5. Full license texts

### MIT License (acestep.cpp, acemusic.cpp, ggml, cpp-httplib, yyjson, Svelte, clsx, esm-env, devalue, ACE-Step 1.5, SynthKit 404)

Permission is hereby granted, free of charge, to any person obtaining a copy of this
software and associated documentation files (the "Software"), to deal in the Software
without restriction, including without limitation the rights to use, copy, modify,
merge, publish, distribute, sublicense, and/or sell copies of the Software, and to
permit persons to whom the Software is furnished to do so, subject to the following
conditions:

The above copyright notice and this permission notice shall be included in all copies
or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT
HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE
OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

### ISC License (@lucide/svelte, yaml)

Permission to use, copy, modify, and/or distribute this software for any purpose with
or without fee is hereby granted, provided that the above copyright notice and this
permission notice appear in all copies.

THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD
TO THIS SOFTWARE INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN
NO EVENT SHALL THE AUTHOR BE LIABLE FOR ANY SPECIAL, DIRECT, INDIRECT, OR
CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR
PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

### Apache License 2.0 (acemusic.cpp adapted reference code, AndroidX, Compose, Media3, Kotlin, kotlinx, OkHttp, Okio, Khronos headers, Qwen3-Embedding; with LLVM Exceptions for libc++)

Licensed under the Apache License, Version 2.0 (the "License"); you may not use these
files except in compliance with the License. You may obtain a copy of the License at
https://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software distributed under
the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF
ANY KIND, either express or implied. See the License for the specific language
governing permissions and limitations under the License.

LLVM Exceptions to the Apache 2.0 License: As an exception, if, as a result of your
compiling your source code, portions of this Software are embedded into an Object
form of such source code, you may redistribute such embedded portions in such Object
form without complying with the conditions of Sections 4(a), 4(b) and 4(d) of the
License. In addition, if you combine or link compiled forms of this Software with
software that is licensed under the GPLv2 ("Combined Software") and if a court of
competent jurisdiction determines that the patent provision (Section 3), the
indemnity provision (Section 9) or other Section of the License conflicts with the
conditions of the GPLv2, you may retroactively and prospectively choose to deem
waived or otherwise exclude such Section(s) of the License, but only in their
entirety and only with respect to the Combined Software.

### CC0 1.0 (minimp3)

The author(s) have dedicated all copyright and related and neighboring rights to
minimp3 to the public domain worldwide (https://creativecommons.org/publicdomain/zero/1.0/).

### BSD 2-Clause License (langid.py)

Copyright (c) 2011 Marco Lui. All rights reserved.

Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

### BSD 3-Clause License (py3langid)

Copyright (c) 2021 Adrien Barbaresi. All rights reserved.

Redistribution and use in source and binary forms, with or without modification,
are permitted provided that the following conditions are met:

1. Redistributions of source code must retain the above copyright notice, this
   list of conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright notice,
   this list of conditions and the following disclaimer in the documentation
   and/or other materials provided with the distribution.
3. Neither the name of the copyright holder nor the names of its contributors
   may be used to endorse or promote products derived from this software without
   specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR
ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
(INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
(INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
