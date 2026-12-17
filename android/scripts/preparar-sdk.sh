#!/usr/bin/env bash
# Baja las herramientas de Android (solo de dl.google.com) y escribe local.properties.
set -euo pipefail
SDK="${ANDROID_SDK_ROOT:-$HOME/android-sdk}"
AQUI="$(cd "$(dirname "$0")/.." && pwd)"
VERSION_CLT="13114758"
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  mkdir -p "$SDK/cmdline-tools"
  TMP="$(mktemp -d)"
  curl -fsSL -o "$TMP/clt.zip" "https://dl.google.com/android/repository/commandlinetools-linux-${VERSION_CLT}_latest.zip"
  unzip -q "$TMP/clt.zip" -d "$TMP"
  rm -rf "$SDK/cmdline-tools/latest"
  mv "$TMP/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$TMP"
fi
SDKM="$SDK/cmdline-tools/latest/bin/sdkmanager"
PROXY_OPTS=()
if [ -n "${HTTPS_PROXY:-}" ]; then
  HP="${HTTPS_PROXY#*://}"; HP="${HP%/}"
  PROXY_OPTS=(--proxy=http --proxy_host="${HP%:*}" --proxy_port="${HP##*:}")
fi
yes | "$SDKM" --sdk_root="$SDK" "${PROXY_OPTS[@]}" --licenses >/dev/null || true
"$SDKM" --sdk_root="$SDK" "${PROXY_OPTS[@]}" "platforms;android-35" "build-tools;35.0.0" "platform-tools"
printf 'sdk.dir=%s\n' "$SDK" > "$AQUI/local.properties"
echo "SDK listo en $SDK"
