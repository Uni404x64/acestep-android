#!/usr/bin/env bash
# Cross-compile acestep.cpp's ace-server for Android arm64-v8a.
#
# Usage: native/build-android.sh <cpu|vulkan>
#
# Output: native/out/<variant>/libace_server[_vk].so
#   A stripped, fully static-libc++ PIE executable named like a shared lib so
#   Android's package manager extracts it to nativeLibraryDir, the one place an
#   app (targetSdk >= 29) is allowed to exec() from (SELinux W^X).
#
# Env:
#   ANDROID_NDK_HOME   required, NDK r27+
#   ANDROID_API        default 29 (matches app minSdk)
#   ARM_ARCH           default armv8.2-a+dotprod+fp16 (every phone since ~2019)
#   VULKAN_HEADERS_DIR vulkan variant: prefix holding include/vulkan/vulkan.hpp
#   SPIRV_HEADERS_DIR  vulkan variant: dir holding SPIRV-HeadersConfig.cmake
#   GLSLC              vulkan variant: host glslc binary
#
# Upstream's buildtermux.sh is the starting point: plain CMake, Release.
# Differences from it, and why:
#   - no OpenBLAS (-DGGML_BLAS): not available for the NDK, ggml's NEON kernels
#     cover the CPU path.
#   - BUILD_SHARED_LIBS=OFF + c++_static: one self-contained binary per variant,
#     nothing to dlopen at runtime.
#   - GGML_OPENMP=OFF: avoids shipping libomp.so; ggml's own threadpool is used.
#   - GGML_NATIVE=OFF + explicit ARM_ARCH: CI runs on x86, so tune for the target.
set -euo pipefail

VARIANT="${1:-cpu}"
HERE="$(cd "$(dirname "$0")" && pwd)"
SRC="$HERE/acestep.cpp"
BUILD="$HERE/build/$VARIANT"
OUT="$HERE/out/$VARIANT"
API="${ANDROID_API:-29}"
ARM_ARCH="${ARM_ARCH:-armv8.2-a+dotprod+fp16}"
NDK="${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to an NDK r27+ install}"
JOBS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)"

[ -f "$SRC/CMakeLists.txt" ] || { echo "acestep.cpp submodule missing: git submodule update --init --recursive" >&2; exit 1; }

# Apply local patches (kept tiny, documented in native/patches/README.md).
shopt -s nullglob
for p in "$HERE"/patches/*.patch; do
  if git -C "$SRC" apply --check "$p" 2>/dev/null; then
    echo "[patch] applying $(basename "$p")"
    git -C "$SRC" apply "$p"
  else
    echo "[patch] $(basename "$p") already applied or does not apply, skipping"
  fi
done
shopt -u nullglob

ARGS=(
  -S "$SRC" -B "$BUILD" -G Ninja
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake"
  -DANDROID_ABI=arm64-v8a
  -DANDROID_PLATFORM="android-$API"
  -DANDROID_STL=c++_static
  -DCMAKE_BUILD_TYPE=Release
  -DBUILD_SHARED_LIBS=OFF
  -DGGML_NATIVE=OFF
  -DGGML_CPU_ARM_ARCH="$ARM_ARCH"
  -DGGML_OPENMP=OFF
)

case "$VARIANT" in
  cpu)
    BIN_NAME=libace_server.so
    ;;
  vulkan)
    BIN_NAME=libace_server_vk.so
    : "${VULKAN_HEADERS_DIR:?set VULKAN_HEADERS_DIR}"
    : "${SPIRV_HEADERS_DIR:?set SPIRV_HEADERS_DIR}"
    GLSLC="${GLSLC:-$(command -v glslc || true)}"
    [ -x "$GLSLC" ] || { echo "glslc not found" >&2; exit 1; }
    SYSROOT="$NDK/toolchains/llvm/prebuilt/linux-x86_64/sysroot"
    VK_LIB="$SYSROOT/usr/lib/aarch64-linux-android/$API/libvulkan.so"
    [ -f "$VK_LIB" ] || { echo "libvulkan.so stub not found at $VK_LIB" >&2; exit 1; }
    ARGS+=(
      -DGGML_VULKAN=ON
      -DVulkan_INCLUDE_DIR="$VULKAN_HEADERS_DIR/include"
      -DVulkan_LIBRARY="$VK_LIB"
      -DVulkan_GLSLC_EXECUTABLE="$GLSLC"
      -DSPIRV-Headers_DIR="$SPIRV_HEADERS_DIR"
    )
    ;;
  *)
    echo "unknown variant: $VARIANT (use cpu or vulkan)" >&2; exit 1 ;;
esac

echo "[build] variant=$VARIANT api=$API arch=$ARM_ARCH ndk=$NDK"
cmake "${ARGS[@]}"
cmake --build "$BUILD" --target ace-server -j "$JOBS"

mkdir -p "$OUT"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"
cp "$BUILD/ace-server" "$OUT/$BIN_NAME"
"$STRIP" --strip-unneeded "$OUT/$BIN_NAME"
chmod 755 "$OUT/$BIN_NAME"

# Record what was built so the APK can show it in its About/diagnostics.
{
  echo "variant=$VARIANT"
  echo "acestep_sha=$(git -C "$SRC" rev-parse HEAD)"
  echo "ggml_sha=$(git -C "$SRC/ggml" rev-parse HEAD)"
  echo "android_api=$API"
  echo "arm_arch=$ARM_ARCH"
} > "$OUT/build-info-$VARIANT.txt"

echo "[build] done:"
ls -la "$OUT"
file "$OUT/$BIN_NAME" 2>/dev/null || true
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"
echo "[build] dynamic deps:"
"$READELF" -d "$OUT/$BIN_NAME" | grep NEEDED || true
