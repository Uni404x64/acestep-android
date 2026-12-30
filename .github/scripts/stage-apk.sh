#!/usr/bin/env bash
# Copy a built APK into dist/ under its release name, write its .sha256, and
# report name/sha/size/cert to $GITHUB_OUTPUT and the job summary.
# Usage: stage-apk.sh <apk> <release name> <summary title>
set -euo pipefail
apk=$1; name=$2; title=$3
# The license notices must be inside every APK.
unzip -l "$apk" | grep -q 'assets/THIRD_PARTY_NOTICES.md' \
  || { echo "::error::assets/THIRD_PARTY_NOTICES.md missing from $name"; exit 1; }
mkdir -p dist
cp "$apk" "dist/$name"
(cd dist && sha256sum "$name" > "$name.sha256")
sha=$(cut -d' ' -f1 "dist/$name.sha256")
size=$(du -h "dist/$name" | cut -f1)
bt=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
cert=$("$bt/apksigner" verify --print-certs "dist/$name" | sed -n 's/.*certificate SHA-256 digest: //p' | head -1)
{
  echo "name=$name"
  echo "sha=$sha"
  echo "size=$size"
  echo "cert=$cert"
} >> "$GITHUB_OUTPUT"
{
  echo "### $title"
  echo "- \`$name\` ($size)"
  echo "- SHA-256: \`$sha\`"
  echo "- Signed with: ${SIGNING:-unknown} (cert SHA-256 \`$cert\`)"
} >> "$GITHUB_STEP_SUMMARY"
