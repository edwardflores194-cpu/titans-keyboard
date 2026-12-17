#!/usr/bin/env bash
# Downloads the offline speech-recognition inputs that :keyboard-app packages into the APK.
# None of these files are stored in the repository. Everything comes from the official public releases
# and Gradle checks the SHA-256 of every file again before building (see keyboard-app/build.gradle.kts).
#
# Result (default root: android/models, change it with TITANS_MODELS_DIR):
#   models/asr-inputs/sherpa-onnx-2.0.4.aar
#   models/asr-inputs/asr/ggml-base-q5_1.bin          (Whisper base, Q5_1, MIT)
#   models/asr-inputs/asr/silero_vad.onnx              (Silero VAD, MIT)
#   models/asr-inputs/asr/canary/{encoder.int8.onnx,decoder.int8.onnx,tokens.txt}
#                                                      (NVIDIA Canary 180M Flash, CC-BY-4.0, ONNX by sherpa-onnx)
#   models/vosk-es/                                    (run scripts/modelo-vosk.sh)
# The Whisper JNI library (jni/arm64-v8a/libtitans_whisper.so + whisper-jni.sha256) must be compiled:
# see scripts/compilar-whisper.sh.
set -euo pipefail
aqui="$(cd "$(dirname "$0")/.." && pwd)"
raiz="${TITANS_MODELS_DIR:-$aqui/models}"
insumos="$raiz/asr-inputs"
mkdir -p "$insumos/asr/canary"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

bajar() { # url destino sha256
  local url="$1" destino="$2" huella="$3"
  if [ -f "$destino" ] && echo "$huella  $destino" | sha256sum -c - >/dev/null 2>&1; then
    echo "OK (already there) $destino"; return
  fi
  echo "Downloading $url"
  curl -fL --retry 3 -o "$destino.part" "$url"
  echo "$huella  $destino.part" | sha256sum -c - >/dev/null || { echo "SHA-256 mismatch: $url" >&2; rm -f "$destino.part"; exit 1; }
  mv "$destino.part" "$destino"
}

bajar "https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar" \
  "$insumos/sherpa-onnx-2.0.4.aar" 1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc
bajar "https://huggingface.co/ggerganov/whisper.cpp/resolve/c521a4b02f422512d734391fdf08bb08c0862f68/ggml-base-q5_1.bin" \
  "$insumos/asr/ggml-base-q5_1.bin" 422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898
bajar "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx" \
  "$insumos/asr/silero_vad.onnx" 9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6

declare -A CANARY=(
  [encoder.int8.onnx]=7a75b4e2a5857a6dcc0819503bbe3fad66943db4a3ccf21d3f27c633667d303f
  [decoder.int8.onnx]=e41a2ab9c0c2fe81a1e8ade5a45fb02a74bc4db7d1f91b89a54a25e2cf79cba2
  [tokens.txt]=2dae6fc7815f9640645e0c765522b278ee0cef49b482d91f6913e334628d3e77
)
falta=0
for f in "${!CANARY[@]}"; do
  echo "${CANARY[$f]}  $insumos/asr/canary/$f" | sha256sum -c - >/dev/null 2>&1 || falta=1
done
if [ "$falta" = 1 ]; then
  paquete="sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8"
  echo "Downloading $paquete (about 150 MB)"
  curl -fL --retry 3 -o "$tmp/canary.tar.bz2" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$paquete.tar.bz2"
  tar -xjf "$tmp/canary.tar.bz2" -C "$tmp"
  for f in "${!CANARY[@]}"; do
    echo "${CANARY[$f]}  $tmp/$paquete/$f" | sha256sum -c - >/dev/null || { echo "SHA-256 mismatch: canary/$f" >&2; exit 1; }
    cp "$tmp/$paquete/$f" "$insumos/asr/canary/$f"
  done
fi
echo "ASR inputs ready in $insumos"
[ -f "$insumos/jni/arm64-v8a/libtitans_whisper.so" ] || echo "Still missing: the Whisper JNI library. Run scripts/compilar-whisper.sh."
[ -f "$raiz/vosk-es/am/final.mdl" ] || echo "Still missing: the Vosk model. Run scripts/modelo-vosk.sh."
