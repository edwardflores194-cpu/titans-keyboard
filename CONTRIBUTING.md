# Contributing · Cómo contribuir

Thanks for helping! · ¡Gracias por ayudar!

- **Bugs and ideas:** open an Issue. Say your phone model, Android version, app version and the steps to reproduce. Never paste API keys, passwords or private messages.
- **Pull requests:** keep them small and focused. Run the tests before sending (see [docs/building.md](docs/building.md)):
  `./gradlew :core:test :keyboard:testDebugUnitTest :keyboard:lintDebug :keyboard-app:testDebugUnitTest :keyboard-app:lintDebug`
- **Privacy rules are part of the code.** If a change affects what can leave the phone, update [PRIVACY.md](PRIVACY.md), the in-app notices and the tests together (see [docs/privacy-design.md](docs/privacy-design.md)). New network calls must go through `TransporteHttps` and stay optional.
- **Do not commit** keystores, API keys, `local.properties`, speech models or APKs (they are in `.gitignore`).
- **Languages:** the app ships Spanish (`values`) and English (`values-en`); add both when you add a text. Code comments are mostly in Spanish; English is welcome.
- By contributing you agree that your contribution is licensed under the MIT license of this project.

En español: abre un Issue para errores o ideas (sin claves ni datos privados), manda cambios pequeños con las pruebas pasando, y si tocas lo que sale del teléfono actualiza PRIVACY.md, los avisos de la app y las pruebas a la vez.
