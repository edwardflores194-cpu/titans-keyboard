# Android project

Gradle project for Titans Keyboard. Modules:

- `core/` — pure Kotlin (no Android): the microphone/audio coordinator shared by the keyboard, with JUnit 5 tests.
- `keyboard/` — Android library: the input method service (keys, split keyboard, emojis, GIFs, dictation, review panel, local writing memory).
- `keyboard-app/` — the installable app (`com.titanskeyboard.app`): settings screens, offline speech engines (Whisper, Canary through sherpa-onnx), optional AI providers.

How to build, test and sign: see [`../docs/building.md`](../docs/building.md).
