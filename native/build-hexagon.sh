#!/usr/bin/env bash
# Build ggml's Hexagon NPU backend for Android arm64-v8a, inside Qualcomm's
# Snapdragon cross-compile container (ghcr.io/snapdragon-toolchain/
# arm64-android, which carries the Android NDK, Hexagon SDK and tools).
#
# Output (native/out-hexagon/):
#   libggml-hexagon.so        host-side ggml backend (dynamic, GGML_BACKEND_DL)
#   libggml-htp-v73..v85.so   HTP skeletons that FastRPC loads onto the cDSP;
#                             the matching one for the SoC is picked at runtime
#   libc++_shared.so          this NDK's C++ runtime. It is newer than the one
#                             build-native uses, and libc++_shared is backward
#                             compatible, so the APK ships this one.
#   build-info-hexagon.txt
#
# Same acestep.cpp/ggml source commit as build-native, so libggml-hexagon.so
# loads against the libggml-base.so that build-native ships. Only the
# Hexagon files are taken from here.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
GGML="$HERE/acestep.cpp/ggml"
BUILD="$HERE/build/hexagon"
OUT="$HERE/out-hexagon"
API="${ANDROID_API:-29}"
JOBS="$(getconf _NPROCESSORS_ONLN 2>/dev/null || echo 4)"

echo "[env] container toolchain:"
env | grep -E '^(ANDROID|HEXAGON|OPENCL|NDK)' | sort || true
ls -d /opt/* 2>/dev/null || true

NDK="${ANDROID_NDK_ROOT:-${ANDROID_NDK_HOME:-}}"
[ -n "$NDK" ] && [ -d "$NDK" ] || NDK="$(ls -d /opt/android-ndk* 2>/dev/null | sort -V | tail -1)"
[ -d "$NDK" ] || { echo "no Android NDK found in the container" >&2; exit 1; }
SDK="${HEXAGON_SDK_ROOT:-}"
[ -n "$SDK" ] && [ -d "$SDK" ] || SDK="$(ls -d /opt/hexagon/* 2>/dev/null | sort -V | tail -1)"
[ -d "$SDK" ] || { echo "no Hexagon SDK found in the container" >&2; exit 1; }
TOOLS="${HEXAGON_TOOLS_ROOT:-}"
echo "[env] NDK=$NDK"
echo "[env] HEXAGON_SDK_ROOT=$SDK"
echo "[env] HEXAGON_TOOLS_ROOT=${TOOLS:-<from hexagon_sdk.json>}"

# The same ggml patches build-android.sh applies (native/patches/ggml/).
shopt -s nullglob
for p in "$HERE"/patches/ggml/*.patch; do
  if git -C "$GGML" apply --check "$p" 2>/dev/null; then
    echo "[patch] applying ggml/$(basename "$p")"
    git -C "$GGML" apply "$p"
  elif git -C "$GGML" apply --reverse --check "$p" 2>/dev/null; then
    echo "[patch] ggml/$(basename "$p") already applied"
  else
    echo "[patch] ggml/$(basename "$p") does not apply to this ggml; update it" >&2
    exit 1
  fi
done
shopt -u nullglob

LLVM="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
PAGE_FLAGS="-Wl,-z,max-page-size=16384"
ARGS=(
  -S "$GGML" -B "$BUILD" -G Ninja
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake"
  -DANDROID_ABI=arm64-v8a
  -DANDROID_PLATFORM="android-$API"
  -DANDROID_STL=c++_shared
  -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
  -DCMAKE_BUILD_TYPE=Release
  -DCMAKE_SHARED_LINKER_FLAGS="$PAGE_FLAGS"
  -DBUILD_SHARED_LIBS=ON
  -DGGML_BACKEND_DL=ON
  -DGGML_NATIVE=OFF
  -DGGML_OPENMP=OFF
  -DGGML_LLAMAFILE=OFF
  -DGGML_OPENCL=OFF
  -DGGML_VULKAN=OFF
  -DGGML_HEXAGON=ON
  -DGGML_BUILD_TESTS=OFF
  -DGGML_BUILD_EXAMPLES=OFF
  -DHEXAGON_SDK_ROOT="$SDK"
  -DPREBUILT_LIB_DIR=android_aarch64
)
[ -n "$TOOLS" ] && ARGS+=(-DHEXAGON_TOOLS_ROOT="$TOOLS")

cmake "${ARGS[@]}"
# The HTP skels are ExternalProjects (htp-v73 ... htp-v85) that hang off the
# default target, not off ggml-hexagon, so build both explicitly.
SKELS=()
while IFS= read -r t; do SKELS+=("$t"); done < <(ninja -C "$BUILD" -t targets all | sed -nE 's#^(htp-v[0-9]+): .*#\1#p' | sort -u)
echo "[build] skel targets: ${SKELS[*]:-none}"
cmake --build "$BUILD" --target ggml-hexagon "${SKELS[@]}" -j "$JOBS"

rm -rf "$OUT" && mkdir -p "$OUT"
find "$BUILD" -name 'libggml-hexagon.so' -exec cp {} "$OUT/" \;
find "$BUILD" -name 'libggml-htp-v*.so' -exec cp {} "$OUT/" \;
cp "$LLVM/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so" "$OUT/"
"$LLVM/bin/llvm-strip" --strip-unneeded "$OUT/libggml-hexagon.so" "$OUT/libc++_shared.so"

ls "$OUT"/libggml-htp-v*.so >/dev/null 2>&1 || { echo "no HTP skeletons were built" >&2; exit 1; }
[ -f "$OUT/libggml-hexagon.so" ] || { echo "libggml-hexagon.so was not built" >&2; exit 1; }

# Host libs must be 16 KB aligned. The HTP skels are Hexagon DSP ELFs that
# never get mapped by the Android linker, so they are listed, not checked.
bad=0
for f in "$OUT/libggml-hexagon.so" "$OUT/libc++_shared.so"; do
  align=$("$LLVM/bin/llvm-readelf" -lW "$f" | awk '$1=="LOAD" && !seen {print $NF; seen=1}')
  if [ "$align" != "0x4000" ] && [ "$align" != "0x10000" ]; then
    echo "[align] $(basename "$f") LOAD align $align (want 0x4000)" >&2; bad=1
  fi
done
[ "$bad" = 0 ] || { echo "16 KB alignment check failed" >&2; exit 1; }

{
  echo "ggml_sha=$(git -C "$GGML" rev-parse HEAD 2>/dev/null || echo unknown)"
  echo "ndk=$(basename "$NDK")"
  echo "hexagon_sdk=$(basename "$SDK")"
  echo "htp=$(cd "$OUT" && ls libggml-htp-v*.so | sed -E 's/libggml-htp-(v[0-9]+)\.so/\1/' | tr '\n' ' ')"
} > "$OUT/build-info-hexagon.txt"

echo "[build] done:"
ls -la "$OUT"
cat "$OUT/build-info-hexagon.txt"
echo "[build] libggml-hexagon.so needs:"
"$LLVM/bin/llvm-readelf" -d "$OUT/libggml-hexagon.so" | grep NEEDED || true
