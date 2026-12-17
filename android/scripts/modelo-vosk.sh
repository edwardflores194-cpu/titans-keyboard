#!/usr/bin/env bash
# Prepares the small Spanish Vosk model (vosk-model-small-es-0.42, Apache-2.0, by Alpha Cephei)
# in android/models/vosk-es. The model is NOT stored in the repository (about 40 MB).
#
# Usage:
#   bash scripts/modelo-vosk.sh                 # downloads the official zip from alphacephei.com
#   bash scripts/modelo-vosk.sh /path/to/vosk-model-small-es-0.42.zip   # uses a zip you already have
# Optional: VOSK_ZIP_SHA256=<hash> makes the script check the zip before using it.
# Optional: TITANS_MODELS_DIR=<folder> changes the destination root (default: android/models).
set -euo pipefail
NOMBRE="vosk-model-small-es-0.42"
URL="https://alphacephei.com/vosk/models/${NOMBRE}.zip"
aqui="$(cd "$(dirname "$0")/.." && pwd)"
raiz="${TITANS_MODELS_DIR:-$aqui/models}"
destino="$raiz/vosk-es"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

if [ $# -ge 1 ]; then
  archivo="$1"
else
  archivo="$tmp/${NOMBRE}.zip"
  echo "Downloading $URL"
  curl -fL --retry 3 -o "$archivo" "$URL"
fi
if [ -n "${VOSK_ZIP_SHA256:-}" ]; then
  echo "${VOSK_ZIP_SHA256}  $archivo" | sha256sum -c - >/dev/null || { echo "SHA-256 mismatch for the Vosk zip." >&2; exit 1; }
fi
unzip -q "$archivo" -d "$tmp/x"
origen="$(find "$tmp/x" -maxdepth 2 -type f -path '*/am/final.mdl' | head -1)"
[ -n "$origen" ] || { echo "The archive does not contain am/final.mdl." >&2; exit 1; }
origen="$(dirname "$(dirname "$origen")")"
rm -rf "$destino"
mkdir -p "$raiz"
mv "$origen" "$destino"
echo "Vosk model ready in $destino"
