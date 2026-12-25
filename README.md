# Titans Keyboard

**Status: beta (1.6.0-beta).** Android keyboard focused on dictation that works offline, in Spanish and English.
[Español más abajo](#español).

## What it is

Titans Keyboard is an Android input method (keyboard) for Android 12 or newer (arm64 phones and tablets).

- **Offline dictation.** Speech recognition runs on the phone. It uses NVIDIA Canary 180M Flash (Spanish and English). If Canary does not fit in memory, the keyboard uses a lighter engine (Whisper base) on its own. Your microphone audio is never uploaded and never saved.
- **The microphone opens first** (1.4.0): you can speak as soon as you tap it, while the speech engine loads. Optional *Detect language when dictating* (off by default) decides between Spanish and English from your first words, and optional **Parakeet TDT v3** (a separate download of about 490 MB from GitHub, for phones with 8 GB of memory or more) can replace Canary.
- **Dictate "with review" or "direct".** With review, the text appears in a panel first and only goes into the app when you tap *Insert*.
- **Dictation in Spanish that keeps up:** fast speech loses fewer words at the cuts. Spanish suggestions work without typing accents or "ñ".
- **Keyboard styles:** *Classic*, *Clean* (bigger keys, fewer rows), *Split apart* and *Ergonomic split* (tilted halves), plus *Automatic*; and, from 1.5.0, **19 new ones** (12 for a wide screen, 7 for a narrow one), light and dark, tilted, in an arc or with round keys. You choose one for the unfolded screen and another for the folded phone. Split styles keep AI, Emoji, Listen and the mic in the middle. A small bar on top makes the keys taller (remembered folded, unfolded and sideways), and *Key size* sets Small, Normal or Large, height and spacing.
- **Emojis** with search, **your own GIFs** (saved from Android's *Share* menu or from a file; they stay in the app's private folder), **quick phrases**, and **autocomplete that learns how you write**, stored encrypted on the phone. It can also learn from the fixes you make to your dictations (off by default).
- **Listen:** reads the selected text, or the last text you copied, **without internet**, with one of the four *Titans voices* that come inside the app (1.6.0): Aria (the default), Destinny, Atlas and Prometeo. They speak Spanish; text in English is read by your phone's own voice, which also takes over if there is not enough memory.
- **Optional AI on the phone** (1.4.0, off by default, no internet and no keys to use it): *Phone AI* (Gemini Nano through Google's AICore, only on supported phones) and the *On-device model* (Qwen2.5-1.5B, a separate download of about 1.6 GB from Hugging Face, for phones with 8 GB of memory or more). They do *AI*, *Translate* and *Fix dictation with AI* without the text leaving the phone.
- **Optional AI over the internet**, which does nothing until you set it up: *AI* (rewrite), *Translate*, *Fix dictation with AI* and *Reply*. They only use the internet after you paste your own API key (Groq, Cloudflare Workers AI, OpenRouter, Ollama Cloud, Gemini and, from 1.5.0, the paid Claude and OpenAI APIs) or sign in with ChatGPT (experimental). Without a key everything runs with local rules. *Use internet* can be turned off at any time.
- **Talk to the AI** (1.5.0; needs one of the AIs above): tap the golden orb and talk. It answers out loud, writes exactly what you dictate ("write…") or drafts a text ("generate a message…"), and nothing goes into the app until you tap *Insert*; it never sends anything. If you ask about it, and the Screen guide is on, it reads the visible text of your screen. Optional *Search the internet* (off by default) lets ChatGPT, Claude, the OpenAI API, Ollama Cloud or OpenRouter search the web and shows the sources; if it did not search, it says "Not verified".
- **Screen guide** (optional, off until you turn it on in Settings and in Android Accessibility). *Guide me* reads the visible text of the screen, asks the AI you connected for the next step and marks where to tap, telling you out loud; it can also open apps by name, go back or home, scroll and tap the marked button. In *Safe mode* (default) it asks before anything sensitive, and in any mode it never taps passwords, codes, payments, Android settings, permissions or the installer. *Read my screen* works offline; *Translate it* translates the screen. The Accessibility shortcut, or a movable gold bubble (off by default), opens its menu. Since 1.3.0 it works as a conversation ("Done. What's next?") with a gold status label, finds apps in folders, the dock or a work profile, and presses *Search* after typing a search you asked for. Optional **Listen between tasks** (off by default) keeps the microphone open between tasks during a session, with Android's green dot and a "Guide listening" notification with *Stop*.
- **Password manager suggestions and a "Paste code" chip** in the suggestion bar: your password manager draws its own suggestions (the keyboard never receives your password), and a verification code of 4 to 8 digits copied in the last 2 minutes can be pasted with one tap. Nothing is saved or sent.
- **Tidy settings:** sections start folded, explanations sit behind a small "?", and turning on anything sensitive first shows a short "Are you sure?" window with its real risks.
- Interface in Spanish and English (follows the phone language).

What leaves the phone and when is described exactly in [PRIVACY.md](PRIVACY.md). Changes per version: [docs/changelog.md](docs/changelog.md).

## Install the APK (from Releases)

1. Open the [Releases](../../releases) page and download the latest `.apk` (about 450 MB, because the speech models and the voices are inside). Compare its SHA-256 with the one published in the release notes.
2. Open the file on your phone. Android will ask you to allow **"Install unknown apps"** for your browser or file manager. This is normal for any app that does not come from Google Play: you are allowing *that* browser or file app to install apps. You can turn the permission off again afterwards.
3. **Google Play Protect** may show a warning such as "unrecognized app" or offer to scan it. Titans Keyboard is not on Google Play, so Google does not know it. Play Protect cannot tell you whether an app that it does not know is safe or not; the warning does not mean that malware was found. If you trust this source, choose the option to install anyway (usually under *More details*). If you are not sure, do not install it, or build it yourself from this source code.
4. Open **Titans Keyboard**, tap *Enable keyboard* and turn it on in Android's keyboard settings, then choose it as your keyboard. Android shows a standard warning that any keyboard can read what you type: that applies to every keyboard.
5. Allow the microphone when you first dictate.

**If your phone blocks it:**
- *Samsung:* **Auto Blocker** stops apps that do not come from an official store. Settings → Security and privacy → Auto Blocker → off; you can turn it on again after installing.
- *The Screen guide's Accessibility switch is greyed out ("Restricted setting"):* Android does this with apps installed from a file. Settings → Apps → Titans Keyboard → three-dot menu → *Allow restricted settings*. Only the Screen guide and *Look* need it; the keyboard and dictation do not.
- *GrapheneOS* (not tested by us): the keyboard does not need Google Play. *Phone AI* will not be available if the phone has no AICore. If the app closes or dictation does not open, look for the GrapheneOS notification; as a last resort you can try *Exploit protection compatibility mode* for this app only (it lowers that protection). Without the *Network* permission, everything that works offline keeps working.

Updates are installed over the previous version only if they are signed with the same key. The public APK has its own package name (`com.titanskeyboard.app`).

## Build it yourself (developers)

Short version (full guide in [docs/building.md](docs/building.md)):

```bash
cd android
bash scripts/preparar-sdk.sh            # Android SDK (or use your own and local.properties)
bash scripts/descargar-motores.sh       # sherpa-onnx AAR, Whisper, Silero VAD and Canary (checked by SHA-256)
ANDROID_NDK=/path/to/ndk/28.2.13676358 bash scripts/compilar-whisper.sh   # Whisper JNI library
./gradlew :core:test :keyboard:testDebugUnitTest :keyboard-app:testDebugUnitTest
./gradlew :keyboard-app:assembleDebug   # signed with YOUR local debug key
```

The Titans voices are **not** in this repository or in the scripts: an APK that you build reads with the phone's voice.

Release builds are signed only with a key passed in environment variables (`TITANS_KEYSTORE`, `TITANS_KEYSTORE_PASS`, `TITANS_KEY_ALIAS`, `TITANS_KEY_PASS`); without them `assembleRelease` stops with an error. No key is stored in this repository.

## Project status

Beta. It has many automated tests, but real-device coverage is limited (mainly one foldable phone). Speed and battery use of the dictation engine (Canary) and of the Titans voices depend on the phone. The Titans voices (1.6.0) have been heard only on one foldable phone, in an earlier build; those of 1.5.0 (the new styles, *Talk to the AI*, the Claude and OpenAI APIs and the internet search) have only been checked with automated tests and, in part, an emulator, and those of 1.4.0 have been tried very little: see "Less tested" in the [changelog](docs/changelog.md). Please report problems in [Issues](../../issues) and security problems as described in [SECURITY.md](SECURITY.md).

## License

Code: [MIT](LICENSE). Third-party components (speech models, libraries, word lists) keep their own licenses: see [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md). The Canary model is CC-BY-4.0 and the word lists are CC BY-SA 4.0; both require attribution, which is included. The optional downloads (Parakeet, CC-BY-4.0; Qwen2.5, Apache-2.0) are not inside the APK. The ML Kit library used for Phone AI is not open source: it is distributed under Google's ML Kit terms.

**The Titans voices are not under the MIT license.** The voice engine and its models are NeuTTS, by Neuphonic, under the NeuTTS Open License 1.0: commercial use is only allowed below 5 million US dollars of annual revenue. The four voices (Aria, Destinny, Atlas and Prometeo) are part of the app only: **you may not extract them from the APK, copy them, reuse them in another product, or use them to imitate a person or to train another voice.** Details in [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md#titans-voices-160).

---

## Español

**Estado: beta (1.6.0-beta).** Teclado de Android pensado para dictar sin Internet, en español e inglés.

### Qué es

Titans Keyboard es un teclado (método de entrada) para Android 12 o más nuevo (teléfonos y tabletas arm64).

- **Dictado sin Internet.** El reconocimiento de voz corre en el teléfono. Usa NVIDIA Canary 180M Flash (español e inglés). Si Canary no cabe en la memoria, el teclado usa por su cuenta un motor más liviano (Whisper base). El audio del micrófono nunca se sube ni se guarda.
- **El micrófono abre primero** (1.4.0): puedes hablar en cuanto lo tocas, mientras carga el motor de voz. La opción *Detectar idioma al dictar* (apagada de fábrica) decide entre español e inglés con lo primero que dices, y **Parakeet TDT v3** (descarga aparte de unos 490 MB desde GitHub, para teléfonos con 8 GB de memoria o más) puede reemplazar a Canary.
- **Dictar «con revisión» o «directo».** Con revisión, el texto sale primero en un panel y solo entra a la app cuando tocas *Insertar*.
- **Dictado en español que no se queda atrás:** al hablar rápido se pierden menos palabras en los cortes. Las sugerencias en español salen sin escribir tildes ni «ñ».
- **Estilos de teclado:** *Clásico*, *Limpio* (teclas más grandes, menos filas), *Dividido separado* y *Dividido ergonómico* (mitades inclinadas), más *Automático*; y, desde 1.5.0, **19 nuevos** (12 para pantalla ancha y 7 para pantalla angosta), claros y oscuros, inclinados, en arco o con teclas redondas. Escoges uno para la pantalla abierta y otro para el teléfono cerrado. Los divididos llevan siempre IA, Emoji, Escuchar y el micrófono en el centro. Una barrita arriba hace las teclas más altas (se recuerda cerrado, abierto y apaisado) y *Tamaño de las teclas* da Pequeño, Normal o Grande, altura y separación.
- **Emojis** con buscador, **tus propios GIFs** (guardados desde el menú *Compartir* de Android o desde un archivo; se quedan en la carpeta privada de la app), **frases rápidas** y **autocompletar que aprende tu manera de escribir**, guardado cifrado en el teléfono. También puede aprender de lo que corriges en tus dictados (apagado de fábrica).
- **Escuchar:** lee el texto seleccionado, o lo último que copiaste, **sin Internet**, con una de las cuatro *voces Titans* que vienen dentro de la app (1.6.0): Aria (la de fábrica), Destinny, Atlas y Prometeo. Hablan español; lo que está en inglés lo lee la voz de tu teléfono, que también entra si falta memoria.
- **IA opcional dentro del teléfono** (1.4.0, apagada de fábrica; para usarla no hace falta Internet ni claves): *IA del teléfono* (Gemini Nano por AICore de Google, solo en teléfonos compatibles) y *Modelo propio del teléfono* (Qwen2.5-1.5B, descarga aparte de unos 1,6 GB desde Hugging Face, para teléfonos con 8 GB de memoria o más). Hacen *IA*, *Traducir* y *Corregir el dictado con IA* sin que el texto salga del teléfono.
- **IA opcional por Internet**, que no hace nada hasta que la configuras: *IA* (redactar), *Traducir*, *Corregir el dictado con IA* y *Responder*. Solo usan Internet después de que pegues tu propia clave (Groq, Cloudflare Workers AI, OpenRouter, Ollama Cloud, Gemini y, desde 1.5.0, las API de pago de Claude y de OpenAI) o te conectes con ChatGPT (experimental). Sin clave todo funciona con reglas locales. *Usar Internet* se puede apagar cuando quieras.
- **Hablar con la IA** (1.5.0; necesita una de las IAs de arriba): toca el orbe dorado y habla. Te contesta en voz alta, escribe exactamente lo que dictas («escribe…») o te redacta un texto («genera un mensaje…»), y nada entra a la app hasta que tocas *Insertar*; nunca envía nada. Si preguntas por ella, y la Guía de pantalla está encendida, lee el texto visible de tu pantalla. La opción *Buscar en Internet* (apagada de fábrica) deja que ChatGPT, Claude, la API de OpenAI, Ollama Cloud u OpenRouter busquen en la web y te enseña las fuentes; si no buscó, dice «Sin verificar».
- **Guía de pantalla** (opcional, apagada hasta que la enciendes en Ajustes y en Accesibilidad de Android). *Guíame* lee el texto visible de la pantalla, le pide el siguiente paso a la IA que conectaste y te marca dónde tocar, diciéndotelo en voz alta; también puede abrir apps por su nombre, ir atrás o al inicio, desplazar y tocar el botón que marcó. En el *Modo seguro* (de fábrica) pregunta antes de lo delicado, y en ningún modo toca contraseñas, códigos, pagos, los ajustes de Android, permisos ni el instalador. *Lee mi pantalla* funciona sin Internet; *Tradúcelo* traduce la pantalla. El atajo de Accesibilidad, o una burbuja dorada que puedes mover (apagada de fábrica), abren su menú. Desde 1.3.0 funciona como una conversación («Hecho. ¿Qué sigo?») con un letrero dorado que dice qué hace, encuentra apps en carpetas, en la barra de abajo o en el perfil de trabajo, y presiona *Buscar* tras escribir una búsqueda que pediste. La opción **Escuchar entre tareas** (apagada de fábrica) deja el micrófono abierto entre tareas durante una sesión, con el punto verde de Android y la notificación «Guía escuchando» con *Parar*.
- **Sugerencias del gestor de contraseñas y chip «Pegar código»** en la barra: tu gestor dibuja sus propias sugerencias (el teclado nunca recibe tu contraseña) y un código de verificación de 4 a 8 dígitos copiado en los últimos 2 minutos se pega con un toque. No se guarda ni se envía nada.
- **Ajustes ordenados:** las secciones vienen plegadas, las explicaciones están detrás de un «?» pequeño y, al encender algo delicado, primero sale una ventana corta «¿Seguro?» con sus riesgos reales.
- Pantallas en español y en inglés (según el idioma del teléfono). Desde 1.2.0 el español se ve bien también con los idiomas del teléfono en «español, inglés».

Qué sale del teléfono y cuándo, explicado con exactitud: [PRIVACY.md](PRIVACY.md). Cambios de cada versión: [docs/changelog.md](docs/changelog.md).

### Instalar la APK (desde Releases)

1. Abre la página de [Releases](../../releases) y baja la `.apk` más reciente (unos 450 MB, porque trae los modelos de dictado y las voces). Compara su SHA-256 con el que aparece en las notas de la versión.
2. Abre el archivo en el teléfono. Android te pedirá permitir **«Instalar apps desconocidas»** para tu navegador o tu app de archivos. Es normal con cualquier app que no viene de Google Play: le das permiso a *ese* navegador o app de archivos para instalar apps. Puedes quitar el permiso después.
3. **Google Play Protect** puede avisar «app no reconocida» u ofrecer analizarla. Titans Keyboard no está en Google Play, así que Google no la conoce. Play Protect no puede decirte si una app que no conoce es segura o no; el aviso no significa que haya encontrado malware. Si confías en esta fuente, escoge instalar de todos modos (casi siempre en *Más detalles*). Si no estás seguro, no la instales o compílala tú mismo desde este código.
4. Abre **Titans Keyboard**, toca *Habilitar teclado*, actívalo en los ajustes de teclados de Android y escógelo como teclado. Android muestra un aviso estándar de que cualquier teclado puede leer lo que escribes: aplica a todos los teclados.
5. Permite el micrófono la primera vez que dictes.

**Si tu teléfono la bloquea:**
- *Samsung:* el **Bloqueador automático** (Auto Blocker) no deja instalar apps que no vienen de una tienda oficial. Ajustes → Seguridad y privacidad → Bloqueador automático → apagar; puedes encenderlo otra vez después de instalar.
- *El interruptor de Accesibilidad de la Guía de pantalla sale gris («Ajuste restringido»):* Android lo hace con las apps instaladas desde un archivo. Ajustes → Aplicaciones → Titans Keyboard → menú de tres puntos → *Permitir ajustes restringidos*. Solo hace falta para la Guía de pantalla y *Mirar*; el teclado y el dictado no lo necesitan.
- *GrapheneOS* (no lo hemos probado): el teclado no necesita Google Play. La *IA del teléfono* no estará si el teléfono no tiene AICore. Si la app se cierra o el dictado no abre, busca la notificación de GrapheneOS; como último recurso, puedes probar *Exploit protection compatibility mode* solo para esta app (baja esa protección). Sin el permiso de *Red*, todo lo que funciona sin Internet sigue funcionando.

Las actualizaciones se instalan encima solo si están firmadas con la misma llave. La APK pública tiene su propio nombre de paquete (`com.titanskeyboard.app`).

### Compilarla (desarrolladores)

Los pasos están arriba (en inglés) y completos en [docs/building.md](docs/building.md). Los modelos de voz no están en el repositorio: los scripts los bajan de sus fuentes oficiales y Gradle comprueba su huella SHA-256. La firma de lanzamiento solo se toma de variables de entorno; en el repositorio no hay ninguna llave.

### Estado

Beta. Tiene muchas pruebas automáticas, pero pocas pruebas en teléfonos reales (sobre todo un plegable). La velocidad y la batería con el motor de dictado (Canary) y con las voces Titans dependen del teléfono. Las voces Titans (1.6.0) solo se han oído en un teléfono plegable, en una compilación anterior; lo de la 1.5.0 (los estilos nuevos, *Hablar con la IA*, las API de Claude y de OpenAI y la búsqueda en Internet) solo se ha comprobado con pruebas automáticas y, en parte, en un emulador, y lo de la 1.4.0 se ha probado muy poco: mira «Less tested» en el [changelog](docs/changelog.md). Reporta problemas en [Issues](../../issues) y los de seguridad como dice [SECURITY.md](SECURITY.md).

### Licencia

Código: [MIT](LICENSE). Los componentes de terceros (modelos de voz, bibliotecas, listas de palabras) conservan sus licencias: ver [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md). Las descargas opcionales (Parakeet, CC-BY-4.0; Qwen2.5, Apache-2.0) no van dentro de la APK. La biblioteca ML Kit de la IA del teléfono no es de código abierto: se distribuye con los términos de ML Kit de Google.

**Las voces Titans no están bajo la licencia MIT.** El motor de voz y sus modelos son NeuTTS, de Neuphonic, con la NeuTTS Open License 1.0: el uso comercial solo está permitido por debajo de 5 millones de dólares de ingresos al año. Las cuatro voces (Aria, Destinny, Atlas y Prometeo) son solo parte de la app: **no puedes sacarlas de la APK, copiarlas, usarlas en otro producto ni usarlas para imitar a una persona o entrenar otra voz.** Más en [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md#titans-voices-160).
