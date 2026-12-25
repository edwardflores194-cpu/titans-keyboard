# Building Titans Keyboard

Code comments and identifiers are mostly in Spanish; this guide is in English.

## Requirements

- JDK 17.
- Android SDK with `platforms;android-35` and `build-tools;35.0.0` (`android/scripts/preparar-sdk.sh` installs them from `dl.google.com` and writes `android/local.properties`; or point `local.properties`/`ANDROID_HOME` to your own SDK). Note: `preparar-sdk.sh` accepts the Android SDK licenses for you (`sdkmanager --licenses`); read them first if that matters to you.
- Gradle 8.14.3 (use the wrapper: `./gradlew`). Dependency verification is on (`android/gradle/verification-metadata.xml`); do not disable it. After adding a dependency, run `./gradlew --write-verification-metadata sha256 <tasks>`, review the diff and compare the new checksums with the official repository.
- For a full APK: about 1 GB of free disk for the speech models, plus Android NDK r28c (28.2.13676358), CMake ≥ 3.22 and Ninja to compile the Whisper JNI library.

## Speech models and native inputs (not in the repository)

The APK packages offline speech engines that weigh several hundred MB, so they are downloaded from their official sources and checked by SHA-256 (the expected hashes are in `android/keyboard-app/build.gradle.kts`). Default location: `android/models/` (ignored by Git).

```bash
cd android
bash scripts/descargar-motores.sh   # -> models/asr-inputs/{sherpa-onnx-2.0.4.aar, asr/ggml-base-q5_1.bin, asr/silero_vad.onnx, asr/canary/*}
ANDROID_NDK=/path/to/ndk/28.2.13676358 bash scripts/compilar-whisper.sh
                                    # -> models/asr-inputs/jni/arm64-v8a/libtitans_whisper.so + whisper-jni.sha256
```

| File | Source |
| --- | --- |
| `sherpa-onnx-2.0.4.aar` | https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar |
| `asr/ggml-base-q5_1.bin` | https://huggingface.co/ggerganov/whisper.cpp (pinned revision `c521a4b0…`) |
| `asr/silero_vad.onnx` | https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx |
| `asr/canary/{encoder.int8.onnx, decoder.int8.onnx, tokens.txt}` | `sherpa-onnx-nemo-canary-180m-flash-en-es-de-fr-int8.tar.bz2` from the same `asr-models` release |
| `jni/arm64-v8a/libtitans_whisper.so` | Built from whisper.cpp 1.8.4 + `keyboard-app/src/main/cpp/whisper-jni.cpp` |

The optional models that the app downloads on request (Parakeet, Qwen2.5) are **not** build inputs and must not be packaged. `scripts/modelo-propio-sha256.ps1` checks the pinned size and SHA-256 of the Qwen file on a Windows PC.

Since 1.4.0 the Whisper library must include the language functions (`versionIdioma`, `idioma`): build it again with `compilar-whisper.sh`. With an older `libtitans_whisper.so` everything works except *Detect language when dictating*, and Settings says so.

Other locations: `-PtitansAsrInputs=/abs/path`, or `TITANS_MODELS_DIR` for the scripts. On Windows, `keyboard-app/preparar-whisper.ps1` does the same as `compilar-whisper.sh`.

The Gradle build checks the hashes of everything above. Without these inputs the `:keyboard-app` build stops with a clear message. **Do not ship an APK built without the models: dictation would not work.**

## Titans voices (1.6.0, optional input)

The four voices, the NeuTTS models and their native libraries are **not** in this repository and there is no script to get them: they are not under this project's license (see [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md#titans-voices-160)). The official APK is built with `-PtitansVocesInputs=/abs/path`, a folder with `assets/neutts/` and `jniLibs/arm64-v8a/`; Gradle checks the SHA-256 of every file and that the usage-report library is not there. Without it the build prints a warning and the app works, reading with the phone's voice. Do not commit those files (`.gitignore` and `VocesTitansTest` guard against it).

`titans.voz.Neutts` and `titans.voz.Oido` must keep their names and signatures: the compiled bridge looks them up.

## Tests and lint

```bash
cd android
./gradlew :core:test :keyboard:testDebugUnitTest :keyboard:lintDebug
./gradlew :keyboard-app:testDebugUnitTest :keyboard-app:lintDebug
```

`:core` and `:keyboard` do not need the models. **`:keyboard-app` (tests and lint included) needs both inputs**, because its build runs `verificarMotoresLocales` first: run `descargar-motores.sh` (`models/asr-inputs`, including the sherpa-onnx AAR it compiles against) and `compilar-whisper.sh` (`libtitans_whisper.so`). The unit tests themselves do not load the models. One optional test uses a real package: `-PtitansPruebaParakeet=/path/to/package.tar.bz2` (checks the pinned Parakeet hashes end to end).

## APK

```bash
./gradlew :keyboard-app:assembleDebug     # development build, signed with your own local debug key
```

The debug build is marked `debuggable=false` on purpose. Output: `android/keyboard-app/build/outputs/apk/debug/`. Only `arm64-v8a` is packaged.

### Release signing

The release build reads the key **only** from environment variables:

| Variable | Meaning |
| --- | --- |
| `TITANS_KEYSTORE` | Path to the keystore file (keep it outside the repository) |
| `TITANS_KEYSTORE_PASS` | Keystore password |
| `TITANS_KEY_ALIAS` | Key alias |
| `TITANS_KEY_PASS` | Key password |

```bash
TITANS_KEYSTORE=/secure/titans-release.jks TITANS_KEYSTORE_PASS=… TITANS_KEY_ALIAS=… TITANS_KEY_PASS=… \
  ./gradlew :keyboard-app:assembleRelease
apksigner verify --print-certs keyboard-app/build/outputs/apk/release/keyboard-app-release.apk
```

If any variable is missing, `assembleRelease` fails before building. It never falls back to a debug key. To get an **unsigned** APK on purpose (for example, to build on one machine and sign on another), skip that check with `-x :keyboard-app:comprobarFirmaLanzamiento`; the output is `keyboard-app-release-unsigned.apk`, already zip-aligned, and Android will not install it until you sign it with `apksigner` as shown below. Keep the release key and its passwords backed up safely: an app signed with a different key cannot be installed over this one.

### Re-signing a debug build with the release key

If the APK was built on another machine (for example a CI or cloud build without the release key), `assembleDebug` signs it with *that machine's* throwaway debug key. Such an APK installs on a clean phone but **cannot update** an install signed with the release key. To publish it, sign it again with the release key; `apksigner` replaces the existing signature:

```bash
apksigner sign --ks /secure/titans-release.jks --ks-key-alias <alias> \
  --out Titans-Keyboard-<version>.apk keyboard-app/build/outputs/apk/debug/keyboard-app-debug.apk
apksigner verify --print-certs Titans-Keyboard-<version>.apk
```

The debug build already has `debuggable=false` and is zip-aligned, so no other step is needed.

Before publishing an APK, publish its SHA-256 and signing-certificate fingerprint in the release notes so users can check them.
