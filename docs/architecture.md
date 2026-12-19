# Architecture (short)

Gradle modules in `android/`:

| Module | Type | What it contains |
| --- | --- | --- |
| `core` | Kotlin/JVM | `CoordinadorAudio`: decides who may use the microphone (keyboard dictation, other recognizers) and hands it over safely. Compiled into the app as source. |
| `keyboard` | Android library | The input method itself. No network code: anything online is asked of the host app through the `AyudaNube` interface. |
| `keyboard-app` | Android app (`com.titanskeyboard.app`) | Settings screens, offline engines (Whisper, Canary), the optional internet providers, keys storage, GIF import, voice lab. |

## Keyboard (`keyboard`)

- `TitansInputMethodService` — the `InputMethodService`: fields, language, private mode, dictation sessions, tools.
- `TecladoVista`, `Teclas`, `DisposicionTeclado`, `TecladoDividido` — key layouts and drawing, including the split layout (Automatic ≥ 600 dp, Always, Never). Since 1.0.2 each split half is anchored to its outer screen edge (near the thumbs) and is 85 % of its side's width (`TecladoDividido.reparto`, keys ≈ 15 % narrower, same height); the 76 dp centre column stays centred and the leftover space stays empty between each half and the column. The reduction is limited so a letter key never drops below 40 dp wide; narrow phones with "Always" keep the old full-width halves. A phone held sideways (≥ 600 dp wide) also counts as a wide screen in Automatic mode, so it gets the same narrower halves.
- `MargenSeguro` (1.0.1) — keeps the whole keyboard window clear of the Android navigation/gesture bar, side navigation bars, display cutouts and rounded screen corners (Android 15 draws the keyboard window edge to edge when targeting SDK 35). `ProporcionesTeclado` also caps key height by screen height so open foldables and tablets in landscape do not lose half the screen; screens up to 520 dp tall (large phones in landscape) use the compact sizes. Known limitation: when a rounded corner asks for it (mostly with the navigation bar hidden), the bottom row is narrowed by up to 12 dp per side, and that side padding does not respond to touch.
- Dictation: `CapturaDictado` (AudioRecord), `SesionDictado`, `SeguimientoDictado`, `MotorLocal` (engine choice and fallback), `VoskDictado` / `ModeloVoskEspanol`. Modes: *direct* (inserts as you speak) or *with review* (`PanelRevision`).
- Review panel: `PanelRevision`, `TextoEnRevision`; local tools `RedaccionLocal`, `TraductorLocal`, `FrasesBilingues`; AI correction rules `CorreccionDictado`; reply helper `AsistenteRespuesta`.
- Writing memory: `ManeraDeEscribir` + `MotorPrediccion` (learned words, encrypted), `MemoriaEscritura` (names and corrections, encrypted), `DiccionarioEscritura` + `assets/diccionario` (wordfreq lists), `Prediccion`.
- Word correction (since 1.0.3, offline, no AI): `CorrectorPalabras` (pure Kotlin: `LexicoCorrector` index, `CorrectorPalabras.corregir`, `SesionCorrector` for undo), wired in `MotorPrediccion` / `Prediccion.conCorreccion` and `TitansInputMethodService` (suggestion bar, autocorrect on space, undo with backspace), switch in `AjustesCorrector`. See [word-correction.md](word-correction.md).
- Emojis and GIFs: `PanelEmojis`, `CatalogoEmojis`, `MisGifs`, `ProveedorGifs` (non-exported `ContentProvider`, authority `${applicationId}.misgifs`).
- Listening: `LecturaCopiada`, `LectorLocal` (phone TTS), `VozMejorada` (rules for the optional cloud voice).
- Sensitive fields: `EditorActivo` and `PoliticaEditor` (input type and field hints in Spanish and English) decide when tools, learning and internet are blocked.
- Screen guide (`guia/`, Accessibility service `GuiaAccesibilidad`): `LectorPantalla` + `PoliticaPantalla` (what may be read, Safe/Open mode), `PromptGuia` (prompt and strict JSON parsing of the AI's step), `BucleGuia` (steps, limits, "yes" confirmation), `AccionesGuia` (`PoliticaAcciones` decides LIBRE / PREGUNTAR / BLOQUEADO for each tap, app opening, back, home and scroll; `RitmoAcciones` rate limits), `ControlGuia` (glue and phone voice). Since 1.2.0 the Accessibility shortcut and the floating `BurbujaGuia` (drawn in code, no images) open `MenuDorado`; `EscucharMetaActivity` listens for the goal with the offline dictation. Pure rules for the shortcut, bubble and menu are in `AtajoGuia.kt`. The service has no gesture or screenshot capability (`res/xml/guia_accesibilidad.xml`).
- Autofill (1.2.0): `TitansInputMethodService` requests Android inline suggestions (`supportsInlineSuggestions` in `res/xml/titans_keyboard.xml`) that the password manager renders itself; `ReglasAutollenado` decides where suggestions and the *Paste code* chip may appear, `CodigoCopiado` validates a copied 4–8 digit code (2-minute window, never if marked sensitive) and `PortapapelesCodigo` is the only clipboard read for it.
- UI language: Android resources in `values` (Spanish), `values-es` (a copy of every string that has an English translation, so Spanish wins when the phone lists Spanish then English) and `values-en`; texts made in code use `Interfaz.t(es, en)`.

## App (`keyboard-app`)

- `MotoresAplicacion` — the `Application`: provides the segmented engines (`ReconocedorSegmentado` with Whisper JNI or sherpa-onnx Canary, `DetectorSilero` for voice activity) and implements `AyudaNube`.
- `nube/` — optional internet: `ProveedorNube` (Groq, Cloudflare Workers AI, OpenRouter, Ollama Cloud, Gemini, ChatGPT), `CadenaNube` (tries them in the user's order), `TransporteHttps` (the only place that opens connections: HTTPS only, no redirects, no cache, timeouts), `AlmacenClaves` (AES-GCM with Android Keystore), `PlanChatGpt`/`PlanTeclado` (experimental ChatGPT sign-in with PKCE and a one-time local callback), `VozNube` (optional enhanced voice), `AjustesNube` (switches and one-time migrations).
- Screens: `InicioActivity`, `PreferenciasActivity`, `InternetActivity`, `MisGifsActivity`, `LaboratorioActivity` (voice lab), `EscucharActivity` ("Listen with Titans" in the text-selection menu).
- Folded settings (1.2.0): `PantallaTeclado` builds folded sections, the "?" help and the shared "Are you sure?" window; `Plegado.kt` holds the pure state (`EstadoPlegado`, `ClavesPlegado`) and the table of sensitive switches (`InterruptorDelicado`) with the risk texts each one shows.

## Tests

Pure-Kotlin rules are tested with JUnit (no device). Some tests read source and resource files to guard privacy promises (for example, that no text claims something false about what leaves the phone). Real-device behaviour (speed, battery, TalkBack, foldables) is not covered by automated tests.
