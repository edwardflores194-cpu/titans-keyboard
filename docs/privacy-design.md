# Privacy design (for developers)

The user-facing description is [PRIVACY.md](../PRIVACY.md). This page explains how the code keeps those promises, so changes do not break them by accident.

## Principles

1. **Local first.** Dictation, typing tools, prediction, emojis, GIFs and listening work without a network. Internet features are optional and use the user's own keys.
2. **One door for text, one for downloads.** Only `keyboard-app/.../nube/TransporteHttps.kt` sends text (HTTPS only, no redirects, no cache, short timeouts, cancellable). Since 1.4.0 `ConectorHttps` (`GestorParakeet.kt`) downloads the optional models: GET only, no body, keys or cookies, hosts checked on every redirect (`ReglasDescarga`, `ModeloPropio.direccionPermitida`), and only after the "Are you sure?" window. The `keyboard` module has no network code; it asks the host app through `AyudaNube`. Another app that embeds the keyboard without implementing `AyudaNube` stays fully offline.
3. **Explicit text only.** What can leave is the Review-panel text when the user taps AI or Translate, the dictated text for "Fix dictation with AI", the reply idea for "Reply", copied text for the optional enhanced voice and, since 1.5.0, what is said in *Talk to the AI* (with the screen only if asked). Each path has its own guard:
   - `ReglasNube.puedeSalir` — field allowed (not password/sensitive, not private mode, phone not locked, not dictating), 1–4,000 characters, *Use internet* on and a provider ready.
   - `CorreccionDictado` — also blocks text that looks private (`DatosPrivados`, spoken digits, groups of 6+ digits, key-like strings), discards answers that change too much (35 % of words, length ratio, added or removed negations), 18 s limit, cancellable.
   - `AsistenteRespuesta.puedeEnviar` — only the idea, never the copied message; blocks keys and private data.
   - `ReglasVozMejorada` — enhanced voice off by default, max 1,500 characters, never clipboard items marked sensitive or key-like text; any failure falls back to the phone voice.
4. **Never the audio.** Audio buffers stay in memory for recognition and are not written to disk or sent.
5. **Encrypted at rest.** Learned words (`MotorPrediccion`), names and corrections (`MemoriaEscritura`), quick phrases (`FrasesRapidas`), API keys (`AlmacenClaves`) and ChatGPT tokens (`AlmacenPlanCifrado`) use AES-GCM with keys in Android Keystore, in `noBackupFilesDir` or private preferences. `allowBackup="false"` and `xml/exclusion_privacidad.xml` exclude all app data from cloud backup and device transfer.
6. **No logs, no analytics.** There are no `android.util.Log` calls in the app code and no analytics or crash-reporting libraries of our own. ML Kit (1.4.0) brings Google's datatransport; its "cct" backend is removed in `AndroidManifest.xml` (`tools:node="remove"`), so there is no registered sender. `IaTelefonoTest` checks that line; after updating ML Kit, check that the merged manifest has no `backend:` entry.

## Talk to the AI and internet search (1.5.0)

- `ConversacionHablar` opens only if the field is allowed (same rule as the Review) and `AyudaNube.charlaLista()`; `TitansInputMethodService` closes it when that stops being true, and also when the field changes, the keyboard hides or the screen turns off. The conversation, the draft and the screen text live in memory and are cleared in `cerrar()`.
- What was said goes through `OcultarDatos.limpiar` and `ReglasHablar.pareceDatoPrivado` before leaving; `NubeTeclado.pedir` checks again. Literal text ("write…") does not go to any AI when it is written.
- `PantallaHablar` reads with the guide's `LectorPantalla` and its blocks. It needs the Accessibility service, the in-app switch **and** the guide's notice accepted. `ReglasHablar.pideVerPantalla` decides by phrases if the person asked for it: a false positive is possible.
- Screen, draft and web pages are marked as data in `PromptHablar`, their marks are neutralized, and `interpretar(deFuera = true)` does not let them create a card if nobody asked for a text. A trick page can still bend the answer; it cannot act, because the panel only writes through *Insert*.
- *Search the internet*: off by default (`AjustesNube.buscarInternet`, key `buscar_hablar`), turned on through `InterruptorDelicado.BUSCAR_INTERNET`. Only `ReglasHablar.pideBuscar` requests search. `PromptHablar.paraBuscar` also covers phones and email names in everything the person did not just say; `leerConsulta` filters the query written by the model for Ollama. Limits: 3 searches per request where the provider allows it, 45 s each, 75 s in all.
- `FuenteWeb.de` accepts only `http(s)` addresses without disguised hosts, and they open only when tapped.
- *Open microphone* (`AjustesHablar`): off; stops after 20 turns, or about 4 with search, without a touch.
- The *Key only for search* is stored in `AlmacenClaves` with the same encryption. If it fails, the card's key is not used to search, and any answer from that other key is announced.

## AI inside the phone and dictation learning (1.4.0)

- `IaTelefono` and `IaModeloLocal` have no network code (tests read the sources to check it). They pass the same guards as the internet providers, plus a second private-data check for dictation in `NubeTeclado.pedir`. With *Use internet* off, only these two can answer.
- AICore is not asked anything until the user turns *Phone AI* on or opens *Internet and keys*.
- The chain falls through from an on-phone AI to an internet provider if *Use internet* is on. That is why the texts say "the next one on your list".
- `AprendizajeDictado` learns only from the Review of a dictation, with `TitansInputMethodService.puedeAprenderDictado()` checked before inserting, and stores pairs in the encrypted Memory file.

## Screen guide and autofill (1.2.0)

- The guide's actions are decided on the phone by `PoliticaAcciones`, never by the AI: password/PIN/code screens, money, Android settings, permissions, the installer, password managers, uninstall and the keyboard's own app are always blocked; sensitive verbs need a spoken "yes" in Safe mode. The accessibility config keeps `canPerformGestures="false"` and `canTakeScreenshot="false"`; `AtajoGuiaTest` checks that the keyboard manifest has no exported receiver and no permission beyond `VIBRATE` and the three used by *Listen between tasks*.
- Password-manager suggestions are `InlineSuggestion` views rendered by the manager; the keyboard never gets their content.
- The *Paste code* chip reads the clipboard only through `PortapapelesCodigo.leer`: description first (sensitive flag and timestamp), text only if it passes, and only a 4–8 digit code is kept, in memory, until it is pasted, the field changes, the keyboard hides or 2 minutes pass. It is never written to preferences, memory, logs or any AI request.

## Listen between tasks (1.3.0)

- Off by default (`AjustesGuia.escuchaViva`, key `guia_escucha_viva`); turned on only through the "Are you sure?" window (`InterruptorDelicado.ESCUCHA_VIVA`). `AjustesGuia.migrar130` (key `guia_migrado_1_3_0`) runs once and turns it and Open mode off when updating to 1.3.0.
- `ServicioOidoVivo` is a non-exported foreground service of type `microphone`, started from a non-exported transparent activity right after the shortcut tap and stopped on every session close (`ControlGuia.trasCierre`). `START_NOT_STICKY`: if Android kills it, the session ends. A start watchdog (3 s) and a session number keep a late service from touching a newer session.
- When the microphone may open is decided by pure rules (`OidoVivo.paso`): only when the guide waits for the person and the phone voice is quiet (`PausaEco`), never while thinking or acting, never in "type and say continue", and it yields to the keyboard's own dictation. Two failed turns, our recording silenced by Android (`OtroMicrofono`) or only digital silence at the start (`SilencioDigital`) close the session.
- During a live session `PuenteGuia.delicadoPregunta` is on: `PoliticaAcciones` asks for a "yes" on sensitive steps even in Open mode, and `VentanaSi` only accepts a spoken "yes" that starts within 8 s after the question, in the same session. Audio stays in memory with the same offline engine as dictation (`MotorDeGuia`); the recognized text goes through `ControlGuia.guiar` like any other goal.

## Defaults on a new install

- *Use internet*: on when nothing is saved and there are no keys or tokens (`AjustesNube.usarInternet`). With no key pasted and ChatGPT not connected, `NubeTeclado.encendida()` is false and nothing is sent.
- *Fix dictation with AI*: on (`AjustesNube.corregirDictado`), effective only with *Use internet* and a ready provider, or with an on-phone AI turned on and ready.
- *Phone AI*, *On-device model* (`AjustesNube.activo`: only a saved "1" turns them on), *Parakeet*, *Detect language when dictating* and *Learn from my dictation corrections*: off. `AjustesNube.migrarTelefono` (key `migrado_1_4_0`) runs once and only sets their place in the list.
- *Enhanced voice*, *Open microphone* and *Search the internet* (1.5.0): off. *Claude* enters first and *OpenAI API* last in the *Text* list (`AjustesNube.orden`, also in a saved order until the user moves something); without a key they are skipped.
- *Enhanced voice* only reads an answer of *Talk to the AI* if it came from an internet AI and the conversation did not use the screen.
- *Autofill passwords and codes*: on (`AjustesAutollenado`). Screen guide: off until both its Android Accessibility service (turned on by hand) and its in-app switch (`AjustesGuia.guiaEncendida`, default off, turned on through the "Are you sure?" window) are on. Guide bubble: off. Open mode: off. *Listen between tasks*: off. `AjustesGuia.migrar` (key `guia_migrado_1_2_0`) runs once: it turns the switch, the seen warning and Open mode off when updating from 1.1.x, without touching the Accessibility service. Open mode acceptance is stored per "major.minor" version (`ReglasModoAbierto.versionMayor`).
- `AjustesNube.migrar` / `migrar0210`: one-time migrations. If keys or ChatGPT tokens are already saved when they run and the user never set these switches, the new options start "off" and a notice offers to turn them on. On a fresh install nothing is saved yet, so they change nothing and the defaults above apply.

## Guarding the texts

Some unit tests read the resources and this documentation to make sure no text over-promises (for example `NubeTest.losTextosDePrivacidadNoPrometenDeMas` and `nadieDiceApagadoDeFabrica`). When you change what can leave the phone, update `PRIVACY.md`, the in-app notices (`res/values*/internet.xml`, `strings.xml`) and these tests together.
