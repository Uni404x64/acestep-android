#!/usr/bin/env bash
# License audit of the Hexagon build, run inside the Snapdragon toolchain
# container right after build-hexagon.sh. Collects (1) the license / EULA
# text files that ship in the container's Hexagon SDK, tools and NDK,
# (2) what the built libraries link against, (3) the headers of the
# SDK-generated FastRPC stub/skel sources, (4) the skel link commands, and
# (5) copyright strings inside the built skels. Output: native/audit-hexagon/
# (an Actions artifact, never committed).
set -uo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
BUILD="$HERE/build/hexagon"
OUTLIB="$HERE/out-hexagon"
A="$HERE/audit-hexagon"
rm -rf "$A" && mkdir -p "$A/licenses"

SDK="${HEXAGON_SDK_ROOT:-$(ls -d /opt/hexagon/* 2>/dev/null | sort -V | tail -1)}"
NDK="${ANDROID_NDK_ROOT:-$(ls -d /opt/android-ndk* 2>/dev/null | sort -V | tail -1)}"
READELF="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf"

{
  echo "== container"
  cat /etc/os-release 2>/dev/null | head -3
  echo "SDK=$SDK"; echo "NDK=$NDK"
  ls /opt 2>/dev/null
  echo; echo "== SDK top level"; ls -la "$SDK" 2>/dev/null
  echo; echo "== hexagon_sdk.json"; cat "$SDK/hexagon_sdk.json" 2>/dev/null | head -60
} > "$A/00-container.txt"

# 1. License-like files in the SDK, tools and other /opt trees (names only, then copies of the text ones).
find /opt -maxdepth 6 -type f \( -iname '*licen*' -o -iname '*eula*' -o -iname '*notice*' -o -iname '*copying*' \
  -o -iname '*terms*' -o -iname 'readme*' -o -iname '*.license' \) 2>/dev/null | sort > "$A/01-license-files.txt"
wc -l < "$A/01-license-files.txt" > "$A/01-count.txt"
i=0
while IFS= read -r f; do
  case "$f" in *.txt|*.md|*.htm|*.html|*LICENSE*|*license*|*EULA*|*eula*|*NOTICE*|*notice*|*COPYING*) ;; *) continue;; esac
  [ "$(stat -c %s "$f" 2>/dev/null || echo 0)" -lt 2000000 ] || continue
  i=$((i+1))
  dest="$A/licenses/$(printf %03d $i)_$(echo "$f" | sed 's#^/opt/##; s#/#__#g')"
  cp "$f" "$dest" 2>/dev/null || true
  [ $i -ge 150 ] && break
done < "$A/01-license-files.txt"

# 2. Linkage of what we ship.
{
  for f in "$OUTLIB"/*.so; do
    echo "== $(basename "$f")"
    "$READELF" -h "$f" 2>/dev/null | grep -E 'Machine|Type'
    "$READELF" -d "$f" 2>/dev/null | grep -E 'NEEDED|SONAME' || echo "(no dynamic section)"
    echo
  done
} > "$A/02-readelf.txt"

# 3. Headers of FastRPC/IDL generated sources (qaic output) and the IDL itself.
{
  for f in $(find "$BUILD" -name 'htp_iface_stub.c' -o -name 'htp_iface_skel.c' -o -name 'htp_iface.h' 2>/dev/null | sort | head -6); do
    echo "== $f"; head -40 "$f"; echo
  done
} > "$A/03-generated-headers.txt"

# 4. How the skels were linked: which SDK libraries go into them.
{
  for d in $(find "$BUILD" -type d -name 'htp-v*-build' 2>/dev/null | sort); do
    echo "== $d"
    (cd "$d" && ninja -t commands 2>/dev/null | grep -E '\-shared|\-o [^ ]*libggml-htp' | tail -3)
    echo
  done
  echo "== link.txt files"
  find "$BUILD" -name link.txt -path '*htp*' 2>/dev/null | head -5 | while read -r l; do echo "-- $l"; cat "$l"; echo; done
} > "$A/04-skel-link.txt"

# 5. Copyright / license strings embedded in the skels and host lib.
{
  for f in "$OUTLIB"/libggml-htp-v79.so "$OUTLIB"/libggml-hexagon.so; do
    echo "== $(basename "$f")"
    strings -n 8 "$f" 2>/dev/null | grep -iE 'copyright|qualcomm|license|confidential|proprietary' | sort -u | head -40
    echo
  done
} > "$A/05-strings.txt"

ls -la "$A" "$A/licenses" | head -200

# 6. Targeted reads: SDK readme / notices, licensing headers of the SDK
#    headers our generated code includes, the generated stub/skel heads,
#    and the Hexagon toolchain's target C library.
TOOLS="${HEXAGON_TOOLS_ROOT:-$SDK/tools/HEXAGON_Tools/21.0.04}"
{
  echo "== tools available: strings=$(command -v strings || echo none) file=$(command -v file || echo none)"
  echo; echo "== $SDK/readme.txt"; cat "$SDK/readme.txt"
  echo; echo "== any license/eula/terms file anywhere under the SDK (depth 12)"
  find "$SDK" -maxdepth 12 -type f \( -iname '*licen*' -o -iname '*eula*' -o -iname '*terms*' -o -iname '*agreement*' \) 2>/dev/null | head -50
  echo; echo "== Hexagon Tools NOTICE.txt: first 120 lines"; head -120 "$TOOLS/NOTICE.txt"
  echo; echo "== NOTICE.txt section titles / Qualcomm mentions"
  grep -n -iE '^(=+|-{5,}|[A-Za-z0-9 ._/+-]{3,60}:?$)|qualcomm|proprietary|confidential|redistribut' "$TOOLS/NOTICE.txt" | head -150
  for h in incs/remote.h incs/AEEStdDef.h incs/stddef/AEEStdDef.h incs/AEEStdErr.h incs/HAP_farf.h incs/HAP_power.h incs/HAP_compute_res.h incs/dspqueue.h incs/rpcmem.h incs/qurt.h incs/stddef/AEEStdErr.h; do
    [ -f "$SDK/$h" ] || continue
    echo; echo "== head of $SDK/$h"; head -40 "$SDK/$h"
  done
  echo; echo "== which SDK headers carry which license words (incs/, counts)"
  for w in "Confidential" "All Rights Reserved" "BSD" "Redistribution and use" "SPDX-License-Identifier"; do
    echo "$w: $(grep -rl "$w" "$SDK/incs" 2>/dev/null | wc -l)"
  done
  grep -rh "SPDX-License-Identifier" "$SDK/incs" 2>/dev/null | sort | uniq -c | head
  echo; echo "== generated stub/skel heads"
  for f in $(find "$BUILD" -name 'htp_iface_stub.c' -o -name 'htp_iface_skel.c' 2>/dev/null | sort | head -2); do echo "-- $f"; head -15 "$f"; done
  echo; echo "== Hexagon target libs dir and docs"
  ls "$TOOLS/Tools/target/hexagon/lib" 2>/dev/null | head -40
  ls "$TOOLS/Tools/target/hexagon/lib/v79/G0/pic" 2>/dev/null | head -40
  find "$TOOLS" -maxdepth 4 -iname '*licen*' -o -maxdepth 4 -iname '*notice*' 2>/dev/null | head
  echo; echo "== strings in shipped skel (copyright/license)"
  if command -v strings >/dev/null; then strings -n 8 "$OUTLIB/libggml-htp-v79.so" | grep -iE 'copyright|qualcomm|licen|confidential|proprietary|picolibc|musl|newlib' | sort -u | head -40
  else python3 - "$OUTLIB/libggml-htp-v79.so" <<'PY'
import re,sys
d=open(sys.argv[1],'rb').read()
for m in sorted(set(re.findall(rb'[\x20-\x7e]{8,}',d))):
    if re.search(rb'(?i)copyright|qualcomm|licen|confidential|proprietary|picolibc|musl|newlib',m): print(m.decode())
PY
  fi
} > "$A/06-targeted.txt" 2>&1

# Artifacts may not be downloadable from where the audit is read, so print
# the evidence to the job log as well.
for f in "$A"/0*.txt; do echo; echo "######## $(basename "$f")"; cat "$f"; done
echo; echo "######## license texts"
for f in "$A"/licenses/*; do
  echo; echo "======== $(basename "$f") ($(wc -c < "$f") bytes)"
  # Text only, capped per file.
  case "$(basename "$f")" in *NOTICE*|*notice*) echo "(large notice file: see 06-targeted.txt)";; *) head -c 30000 "$f";; esac
done
