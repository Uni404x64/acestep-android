#!/usr/bin/env bash
# Cross-compile acestep.cpp's ace-server and its ggml backends for Android
# arm64-v8a, with dynamic backend loading (GGML_BACKEND_DL).
#
# Usage: native/build-android.sh
#
# Output (native/out/), everything goes into app/src/main/jniLibs/arm64-v8a/:
#   libaudiocpp_cli.so        audio.cpp's CLI, YuE2 only (the hybrid renderer), static
#   libace_server.so          ace-server, a PIE executable named like a lib so
#                             Android extracts it to nativeLibraryDir, the one
#                             place an app (targetSdk >= 29) may exec() from.
#   libggml.so libggml-base.so  ggml core
#   libggml-cpu-android_*.so  CPU variants (armv8.0 .. armv9.2); ggml scores
#                             them at runtime and loads the best one the SoC
#                             supports (dotprod, fp16, i8mm, SVE, SME)
#   libggml-vulkan.so         when ENABLE_VULKAN=1
#   libggml-opencl.so         when ENABLE_OPENCL=1 (Adreno kernels)
#   libc++_shared.so          the NDK C++ runtime shared by all of the above
#   build-info.txt            what was built, for the app's diagnostics
#
# A backend whose driver is missing (libOpenCL.so on non-Snapdragon phones)
# fails to dlopen and is skipped; it never takes the CPU path down.
#
# Env:
#   ANDROID_NDK_HOME   required, NDK r27+
#   ANDROID_API        default 29 (matches app minSdk)
#   ENABLE_VULKAN      1/0, default 1. Needs VULKAN_HEADERS_DIR,
#                      SPIRV_HEADERS_DIR (dir with SPIRV-HeadersConfig.cmake), GLSLC
#   ENABLE_OPENCL      1/0, default 1. Fetches OpenCL-Headers and builds the
#                      OpenCL ICD loader to link against (not shipped: phones
#                      provide their own libOpenCL.so)
#
# Starting point was upstream's buildtermux.sh (plain CMake Release). Changes:
#   - no OpenBLAS: not available for the NDK; ggml's NEON kernels cover CPU
#   - GGML_OPENMP=OFF: no libomp to ship; ggml's own threadpool is used
#   - GGML_NATIVE=OFF + GGML_CPU_ALL_VARIANTS: CI is x86, tune per target SoC
#   - 16 KB page alignment for Android 15+ devices
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/acestep.cpp"
BUILD="$HERE/build/android"
OUT="$HERE/out"
DEPS="$HERE/deps"
API="${ANDROID_API:-29}"
NDK="${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to an NDK r27+ install}"
ENABLE_VULKAN="${ENABLE_VULKAN:-1}"
ENABLE_OPENCL="${ENABLE_OPENCL:-1}"
JOBS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)"
TOOLCHAIN="$NDK/build/cmake/android.toolchain.cmake"
LLVM="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
SYSROOT="$LLVM/sysroot"

[ -f "$SRC/CMakeLists.txt" ] || { echo "acestep.cpp submodule missing: git submodule update --init --recursive" >&2; exit 1; }

# Local patches (tiny, documented in native/patches/README.md).
shopt -s nullglob
for p in "$HERE"/patches/*.patch; do
  if git -C "$SRC" apply --check "$p" 2>/dev/null; then
    echo "[patch] applying $(basename "$p")"
    git -C "$SRC" apply "$p"
  elif git -C "$SRC" apply --reverse --check "$p" 2>/dev/null; then
    echo "[patch] $(basename "$p") already applied"
  else
    echo "[patch] $(basename "$p") does not apply to this acestep.cpp; update it" >&2
    exit 1
  fi
done
# Patches to the ggml submodule inside acestep.cpp (native/patches/ggml/).
for p in "$HERE"/patches/ggml/*.patch; do
  if git -C "$SRC/ggml" apply --check "$p" 2>/dev/null; then
    echo "[patch] applying ggml/$(basename "$p")"
    git -C "$SRC/ggml" apply "$p"
  elif git -C "$SRC/ggml" apply --reverse --check "$p" 2>/dev/null; then
    echo "[patch] ggml/$(basename "$p") already applied"
  else
    echo "[patch] ggml/$(basename "$p") does not apply to this ggml; update it" >&2
    exit 1
  fi
done
shopt -u nullglob

PAGE_FLAGS="-Wl,-z,max-page-size=16384"
ARGS=(
  -S "$SRC" -B "$BUILD" -G Ninja
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN"
  -DANDROID_ABI=arm64-v8a
  -DANDROID_PLATFORM="android-$API"
  -DANDROID_STL=c++_shared
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
  -DCMAKE_BUILD_TYPE=Release
  -DCMAKE_EXE_LINKER_FLAGS="$PAGE_FLAGS"
  -DCMAKE_SHARED_LINKER_FLAGS="$PAGE_FLAGS"
  -DCMAKE_MODULE_LINKER_FLAGS="$PAGE_FLAGS"
  -DBUILD_SHARED_LIBS=ON
  -DGGML_BACKEND_DL=ON
  -DGGML_CPU_ALL_VARIANTS=ON
  -DGGML_NATIVE=OFF
  -DGGML_OPENMP=OFF
  # tinyBLAS for F32 GEMMs (the CPU VAE convs); patches/ggml/0001 keeps every
  # other type on the path it used before.
  -DGGML_LLAMAFILE=ON
)
BACKENDS="CPU"

if [ "$ENABLE_VULKAN" = "1" ]; then
  : "${VULKAN_HEADERS_DIR:?set VULKAN_HEADERS_DIR}"
  : "${SPIRV_HEADERS_DIR:?set SPIRV_HEADERS_DIR}"
  GLSLC="${GLSLC:-$(command -v glslc || true)}"
  [ -x "$GLSLC" ] || { echo "glslc not found" >&2; exit 1; }
  VK_LIB="$SYSROOT/usr/lib/aarch64-linux-android/$API/libvulkan.so"
  [ -f "$VK_LIB" ] || { echo "libvulkan.so stub not found at $VK_LIB" >&2; exit 1; }
  ARGS+=(
    -DGGML_VULKAN=ON
    -DVulkan_INCLUDE_DIR="$VULKAN_HEADERS_DIR/include"
    -DVulkan_LIBRARY="$VK_LIB"
    -DVulkan_GLSLC_EXECUTABLE="$GLSLC"
    -DSPIRV-Headers_DIR="$SPIRV_HEADERS_DIR"
  )
  BACKENDS="$BACKENDS Vulkan"
fi

if [ "$ENABLE_OPENCL" = "1" ]; then
  # Same recipe as llama.cpp's docs/backend/OPENCL.md for Android: Khronos
  # headers + the ICD loader built with the NDK, only to link against.
  mkdir -p "$DEPS"
  [ -d "$DEPS/OpenCL-Headers" ] || git clone --depth 1 https://github.com/KhronosGroup/OpenCL-Headers "$DEPS/OpenCL-Headers"
  [ -d "$DEPS/OpenCL-ICD-Loader" ] || git clone --depth 1 https://github.com/KhronosGroup/OpenCL-ICD-Loader "$DEPS/OpenCL-ICD-Loader"
  cmake -S "$DEPS/OpenCL-ICD-Loader" -B "$DEPS/OpenCL-ICD-Loader/build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM="android-$API" \
    -DANDROID_STL=c++_shared -DCMAKE_BUILD_TYPE=Release -DBUILD_TESTING=OFF \
    -DOPENCL_ICD_LOADER_HEADERS_DIR="$DEPS/OpenCL-Headers"
  cmake --build "$DEPS/OpenCL-ICD-Loader/build" -j "$JOBS"
  ARGS+=(
    -DGGML_OPENCL=ON
    -DGGML_OPENCL_USE_ADRENO_KERNELS=ON
    # Qualcomm's prebuilt binary kernel library is not MIT: keep it out.
    -DGGML_OPENCL_USE_ADRENO_BIN_KERNELS=OFF
    -DGGML_OPENCL_ADRENO_BIN_KERNELS_FETCH=OFF
    -DOpenCL_INCLUDE_DIR="$DEPS/OpenCL-Headers"
    -DOpenCL_LIBRARY="$DEPS/OpenCL-ICD-Loader/build/libOpenCL.so"
  )
  BACKENDS="$BACKENDS OpenCL"
fi

echo "[build] api=$API backends=[$BACKENDS] ndk=$NDK"
cmake "${ARGS[@]}"

# Build ace-server plus every backend module (the DL backends are not link
# dependencies of ace-server, so name them explicitly). Skips tests and the
# other CLI tools.
TARGETS=(ace-server)
while IFS= read -r t; do TARGETS+=("$t"); done < <(
  ninja -C "$BUILD" -t targets all | sed -nE 's#^(ggml-(cpu[^:/]*|vulkan|opencl)): .*#\1#p' | sort -u
)
echo "[build] targets: ${TARGETS[*]}"
cmake --build "$BUILD" --target "${TARGETS[@]}" -j "$JOBS"

# --- acemusic.cpp (Flash): am-server only, against the same ggml tree ----
# acemusic.cpp pins the same ggml commit as acestep.cpp and both build with
# GGML_MAX_NAME=128, so am-server runs on the libggml*.so and backend modules
# built above. Its own patches live in patches-acemusic/ (never patches/).
AM="$HERE/acemusic.cpp"
AM_BUILD="$HERE/build/android-acemusic"
[ -f "$AM/CMakeLists.txt" ] || { echo "acemusic.cpp submodule missing: git submodule update --init native/acemusic.cpp" >&2; exit 1; }
shopt -s nullglob
for p in "$HERE"/patches-acemusic/*.patch; do
  if git -C "$AM" apply --check "$p" 2>/dev/null; then
    echo "[patch] applying acemusic/$(basename "$p")"
    git -C "$AM" apply "$p"
  elif git -C "$AM" apply --reverse --check "$p" 2>/dev/null; then
    echo "[patch] acemusic/$(basename "$p") already applied"
  else
    echo "[patch] acemusic/$(basename "$p") does not apply to this acemusic.cpp; update it" >&2
    exit 1
  fi
done
shopt -u nullglob
AM_ARGS=("${ARGS[@]}")
AM_ARGS[1]="$AM"
AM_ARGS[3]="$AM_BUILD"
AM_ARGS+=(-DGGML_SOURCE_DIR="$SRC/ggml")
cmake "${AM_ARGS[@]}"
cmake --build "$AM_BUILD" --target am-server -j "$JOBS"

# --- audio.cpp (Apache-2.0): audiocpp_cli with YuE2 alone, the hybrid renderer ----
# Flash writes the 25 Hz music codes (patches-acemusic/0014); audio.cpp's YuE2 renders
# them with the person's own YuE2 GGUFs. It carries its own ggml, so it builds static
# and CPU only (no backend modules to share); its own submodules aren't needed.
AC="$HERE/audio.cpp"
AC_BUILD="$HERE/build/android-audiocpp"
[ -f "$AC/CMakeLists.txt" ] || { echo "audio.cpp submodule missing: git submodule update --init native/audio.cpp" >&2; exit 1; }
cmake -S "$AC" -B "$AC_BUILD" -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$TOOLCHAIN" \
  -DANDROID_ABI=arm64-v8a \
  -DANDROID_PLATFORM="android-$API" \
  -DANDROID_STL=c++_shared \
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_EXE_LINKER_FLAGS="$PAGE_FLAGS" \
  -DBUILD_SHARED_LIBS=OFF \
  -DAUDIOCPP_MODEL_SET=custom \
  -DAUDIOCPP_MODELS=yue2 \
  -DAUDIOCPP_DEPLOYMENT_BUILD=ON \
  -DENGINE_ENABLE_VULKAN=OFF \
  -DENGINE_ENABLE_OPENMP=OFF \
  -DGGML_OPENMP=OFF \
  -DENGINE_ENABLE_NATIVE_CPU=OFF \
  -DGGML_NATIVE=OFF \
  -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16
cmake --build "$AC_BUILD" --target audiocpp_cli -j "$JOBS"

rm -rf "$OUT" && mkdir -p "$OUT"
cp "$BUILD/ace-server" "$OUT/libace_server.so"
cp "$AC_BUILD/bin/audiocpp_cli" "$OUT/libaudiocpp_cli.so"
cp "$AM_BUILD/am-server" "$OUT/libam_server.so"
cp "$BUILD"/libggml*.so "$OUT/"
cp "$SYSROOT/usr/lib/aarch64-linux-android/libc++_shared.so" "$OUT/"
for f in "$OUT"/*.so; do "$LLVM/bin/llvm-strip" --strip-unneeded "$f"; done
chmod 755 "$OUT/libace_server.so" "$OUT/libam_server.so" "$OUT/libaudiocpp_cli.so"

# Every ELF must be 16 KB aligned (Android 15+ 16 KB page devices).
bad=0
for f in "$OUT"/*.so; do
  # awk must read all input: LLVM tools exit 74 on a broken pipe (pipefail)
  align=$("$LLVM/bin/llvm-readelf" -lW "$f" | awk '$1=="LOAD" && !seen {print $NF; seen=1}')
  if [ "$align" != "0x4000" ] && [ "$align" != "0x10000" ]; then
    echo "[align] $(basename "$f") LOAD align $align (want 0x4000)" >&2; bad=1
  fi
done
[ "$bad" = 0 ] || { echo "16 KB alignment check failed" >&2; exit 1; }

{
  echo "acestep_sha=$(git -C "$SRC" rev-parse HEAD)"
  echo "ggml_sha=$(git -C "$SRC/ggml" rev-parse HEAD)"
  echo "acemusic_sha=$(git -C "$AM" rev-parse HEAD)"
  echo "acemusic_ggml_sha=$(git -C "$AM" ls-tree HEAD ggml | awk '{print $3}')"
  echo "audiocpp_sha=$(git -C "$AC" rev-parse HEAD)"
  echo "android_api=$API"
  echo "backends=$BACKENDS"
  echo "patches=$(cd "$HERE/patches" && ls *.patch ggml/*.patch 2>/dev/null | tr '\n' ' ')"
  echo "patches_acemusic=$(cd "$HERE/patches-acemusic" && ls *.patch 2>/dev/null | tr '\n' ' ')"
} > "$OUT/build-info.txt"

echo "[build] done:"
ls -la "$OUT"
cat "$OUT/build-info.txt"
echo "[build] am-server needs:"
"$LLVM/bin/llvm-readelf" -d "$OUT/libam_server.so" | grep NEEDED || true
echo "[build] audiocpp_cli needs:"
"$LLVM/bin/llvm-readelf" -d "$OUT/libaudiocpp_cli.so" | grep NEEDED || true
echo "[build] ace-server needs:"
"$LLVM/bin/llvm-readelf" -d "$OUT/libace_server.so" | grep NEEDED || true
