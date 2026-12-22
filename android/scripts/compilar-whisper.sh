#!/usr/bin/env bash
# Builds libtitans_whisper.so (whisper.cpp 1.8.4 + keyboard-app/src/main/cpp/whisper-jni.cpp) for arm64-v8a
# and writes it, with its SHA-256, into the ASR inputs folder. Bash version of keyboard-app/preparar-whisper.ps1.
#
# Requirements: Android NDK r28c (28.2.13676358), CMake >= 3.22 and Ninja.
# Usage:
#   ANDROID_NDK=/path/to/ndk/28.2.13676358 bash scripts/compilar-whisper.sh
# Optional: WHISPER_TARBALL=/path/to/whisper.cpp-1.8.4.tar.gz (otherwise it is downloaded from GitHub),
#           TITANS_MODELS_DIR=<folder> (default: android/models).
set -euo pipefail
aqui="$(cd "$(dirname "$0")/.." && pwd)"
raiz="${TITANS_MODELS_DIR:-$aqui/models}"
insumos="$raiz/asr-inputs"
ndk="${ANDROID_NDK:?Set ANDROID_NDK to the Android NDK r28c folder}"
grep -Eq '^Pkg.Revision\s*=\s*28\.2\.13676358$' "$ndk/source.properties" || { echo "Android NDK r28c (28.2.13676358) is required." >&2; exit 1; }
HUELLA_FUENTE=b26f30e52c095ccb75da40b168437736605eb280de57381887bf9e2b65f31e66
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
fuente="${WHISPER_TARBALL:-$tmp/whisper.cpp-1.8.4.tar.gz}"
if [ -z "${WHISPER_TARBALL:-}" ]; then
  curl -fL --retry 3 -o "$fuente" "https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.8.4"
fi
echo "$HUELLA_FUENTE  $fuente" | sha256sum -c - >/dev/null || { echo "SHA-256 mismatch for the whisper.cpp 1.8.4 source." >&2; exit 1; }
tar -xzf "$fuente" -C "$tmp"
# Paths of this machine are not embedded in the binary (the .so contains __FILE__ strings).
rutas="-ffile-prefix-map=$tmp=. -ffile-prefix-map=$aqui=."
cmake -S "$aqui/keyboard-app/src/main/cpp" -B "$tmp/build" -G Ninja \
  "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-31 -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release "-DCMAKE_C_FLAGS=$rutas" "-DCMAKE_CXX_FLAGS=$rutas" "-DWHISPER_SOURCE=$tmp/whisper.cpp-1.8.4"
cmake --build "$tmp/build" --parallel 4
mkdir -p "$insumos/jni/arm64-v8a"
cp "$tmp/build/libtitans_whisper.so" "$insumos/jni/arm64-v8a/libtitans_whisper.so"
sha256sum "$insumos/jni/arm64-v8a/libtitans_whisper.so" | cut -d' ' -f1 > "$insumos/whisper-jni.sha256"
echo "Whisper JNI ready in $insumos/jni/arm64-v8a"
