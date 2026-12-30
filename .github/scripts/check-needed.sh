#!/usr/bin/env bash
# Every host library's NEEDED entries must resolve inside the APK's lib dir
# or to Android system / vendor libraries. Usage: check-needed.sh <jniLibs dir>
set -euo pipefail
dest=$1
system="libc.so libm.so libdl.so liblog.so libandroid.so libvulkan.so libOpenCL.so libz.so libcdsprpc.so"
missing=0
for f in "$dest"/*.so; do
  case "$(basename "$f")" in libggml-htp-v*) continue;; esac  # DSP-side skels
  for n in $(readelf -d "$f" 2>/dev/null | sed -n 's/.*Shared library: \[\(.*\)\]/\1/p'); do
    if [ ! -f "$dest/$n" ] && ! echo " $system " | grep -q " $n "; then
      echo "::error::$(basename "$f") needs $n, which is not bundled"; missing=1
    fi
  done
done
[ "$missing" = 0 ] || exit 1
echo "All NEEDED libraries resolve in $dest."
