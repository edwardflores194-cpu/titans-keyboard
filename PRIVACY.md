# Privacy · Privacidad

[Español más abajo](#español).

This page describes what the Titans Keyboard app (package `com.titanskeyboard.app`, version 1.0.0-beta) does with your data, based on its source code. If the code and this page ever disagree, that is a bug: please report it.

## Short version

- Typing, offline dictation, emojis, GIFs, autocomplete, quick phrases, local *AI*/*Translate* rules and *Listen* with the phone voice all work **on the phone, without internet**.
- Text only leaves the phone if **you** paste an API key of an AI provider (or sign in with ChatGPT) **and** *Use internet* is on. Then only the specific text described below is sent, directly to the provider you chose, with your own key or account.
- Your **microphone audio never leaves the phone** and is never saved.
- There are **no analytics, no ads, no crash reporting and no accounts** of our own. There is no server of ours: the app does not send anything to the authors.

## What stays on the phone

| Data | Where | Notes |
| --- | --- | --- |
| Microphone audio while dictating | Memory only | Recognized on the phone (Vosk, Whisper, Canary or an optional model you import). Never saved to a file, never uploaded. |
| Words learned from your typing ("my way of writing"), proper names and corrections, quick phrases | App's private storage | Encrypted with AES-GCM using a key kept in Android Keystore. Only words you type with the keys are learned (not dictation, not pasted text); words with digits, `@`, dots, slashes and similar are not learned. You can view and delete them in the app. |
| Your GIFs | App's private folder (no-backup area) | Never added to the gallery. Shared with a chat app only when you tap one, through a temporary read-only permission. |
| Settings, recent emojis | App's private preferences | |
| API keys and ChatGPT sign-in tokens | App's private storage | Encrypted with AES-GCM using a key kept in Android Keystore. Keys are pasted by you; **no key is included in the APK or in this repository**. |

Android backups and device-to-device transfer are disabled for all of this app's data (`allowBackup="false"` and exclusion rules), so it is not copied to cloud backups.

## What can leave the phone, and when

Nothing below happens unless *Use internet* is on **and** at least one provider has a key pasted (or ChatGPT is connected). On a new install *Use internet* and *Fix dictation with AI* come on, but with no key and no ChatGPT nothing is sent.

1. **AI and Translate buttons.** When you tap them, the text in the Review panel (typed, dictated, or the text you had selected in the field, which is copied into the panel when you open it; up to 4,000 characters) is sent to the first provider on your list that answers. Only *Insert* writes the result into the app you are using.
2. **Fix dictation with AI** (on by default; turn it off in *Internet and keys*). When you finish a dictation *with review*, the dictated text in the panel is sent to fix misheard words, punctuation and capitalization. It is **not** sent if it looks like private data (card or account numbers, Social Security numbers, codes of 6 or more digits, keys), if it is longer than 4,000 characters, or in the cases listed under "never". If the AI changes too much, the original text is kept. *Direct* dictation does not go through the AI.
2b. **Improve the spell checker with AI** (from 1.0.3; **on by default**, but nothing is sent unless there is internet **and** an AI key or ChatGPT connected; turn it off in *Internet and keys*; if you already had keys or ChatGPT before 1.0.3, it starts off and the app offers to turn it on once). The spell checker itself works on the phone without internet. When you type a word it thinks is misspelled, the **sentence you are typing** (only the current sentence, up to 200 characters before the cursor), that word and the phone's suggestions for it are sent so the AI can pick the suggestion that fits the sentence. The AI can only reorder those suggestions or propose one similar word; autocorrect on space never uses the AI's answer. It is **not** sent in the cases listed under "never", in username fields or security questions (such as a mother's maiden name), if the sentence looks like private data, if the field does not allow suggestions, or more than 20 times a minute. If the AI takes more than 2 seconds or fails, the phone's suggestions stay.
3. **Reply** (dictate a reply to a copied message). Only your idea for the reply is sent, never the copied message, and not if it looks like private data.
4. **Enhanced voice** (off by default). If you turn it on and tap *Listen* without selecting anything, the text you last copied (up to 1,500 characters) is sent to OpenRouter to turn it into speech. By default the voice model is Google Gemini through OpenRouter; if you change the model, the provider of that model receives the text through OpenRouter. Copied text marked as private by Android, and text that looks like a key or password, is not sent. The audio that comes back is played from memory and not saved.
5. **ChatGPT sign-in** (experimental). Opens OpenAI's sign-in page in your browser; the app receives the sign-in on a one-time local address on the phone (127.0.0.1). The tokens are stored encrypted as described above.
6. **Optional Nemotron model.** The voice lab can open the official download page in your browser; you import the file yourself. The app does not download it on its own.
7. **Screen guide** (from 1.1.0; **off until you turn it on**: you enable it in the keyboard settings *and* turn on its Android Accessibility service by hand). When you ask *Guide me* or *Translate it*, the app reads the **visible text of the current screen** (up to 6,000 characters, with passwords, keys, Social Security and card or account numbers, birth dates and long codes covered first) and sends it, together with your goal, to the AI provider you configured, to learn which button to point at. *Read my screen* uses only the phone's own voice and sends nothing. In *Safe mode* (default) it does not read banking, payment, wallet or crypto apps, system settings, password managers or fields marked private; **in a web browser, pages are still read**. The optional *Open mode* (off by default, with a risk notice and a checkbox) relaxes some of these limits; banking-app screens can then be read and sent. The service cannot tap, swipe or take screenshots; it only writes a web address or a search you said in your goal, into an address or search field. Nothing is stored. It does not work in private mode.

**Who receives the text:** only the provider that answers, with your key: Groq, Cloudflare Workers AI, OpenRouter, Ollama Cloud, Google Gemini, or OpenAI (ChatGPT, requested with `store: false`). Each provider has its own privacy policy. Free tiers may use your text to improve their products (for example, Gemini's free tier). For sensitive text, type it yourself without AI.

## What never leaves the phone

- Microphone audio.
- Anything while the field is a **password**, PIN or other sensitive field, while **private mode** is on, or while the phone is locked.
- What you type in the app you are using (outside the Review panel), except the current sentence when *Improve the spell checker with AI* is on, as described in point 2b.
- Copied text, except with *Enhanced voice* on as described in point 4.
- Your learned words, quick phrases, GIFs and settings.

## Permissions

`RECORD_AUDIO` (dictation), `INTERNET` (only the optional features above; HTTPS only, cleartext traffic is disabled), `VIBRATE` (key feedback). The app does not request contacts, location, storage, phone or notification access.

## Other things to know

- *Listen* uses the text-to-speech engine installed on your phone (for example, Google's or Samsung's). That engine is a separate app with its own policy.
- Like any Android keyboard, Titans Keyboard can see what you type into the apps where you use it. That is how keyboards work; Android warns about it when you enable one.

---

## Español

Esta página explica qué hace la app Titans Keyboard (paquete `com.titanskeyboard.app`, versión 1.0.0-beta) con tus datos, según su código fuente. Si el código y esta página no coinciden, es un error: repórtalo, por favor.

### Resumen

- Escribir, dictar sin Internet, emojis, GIFs, autocompletar, frases rápidas, las reglas locales de *IA* y *Traducir*, y *Escuchar* con la voz del teléfono funcionan **en el teléfono, sin Internet**.
- Un texto solo sale del teléfono si **tú** pegas la clave de un proveedor de IA (o te conectas con ChatGPT) **y** *Usar Internet* está encendido. Entonces solo sale el texto que se explica abajo, directo al proveedor que escogiste, con tu propia clave o cuenta.
- El **audio del micrófono nunca sale del teléfono** y nunca se guarda.
- **Sin analíticas, sin anuncios, sin reportes de fallos y sin cuentas** propias. No hay ningún servidor nuestro: la app no les manda nada a los autores.

### Lo que se queda en el teléfono

| Dato | Dónde | Notas |
| --- | --- | --- |
| Audio del micrófono al dictar | Solo en memoria | Se reconoce en el teléfono (Vosk, Whisper, Canary o un modelo opcional que tú importes). Nunca se guarda en un archivo ni se sube. |
| Palabras aprendidas de lo que tecleas («mi manera de escribir»), nombres propios y correcciones, frases rápidas | Almacenamiento privado de la app | Cifradas con AES-GCM con una llave guardada en Android Keystore. Solo se aprende lo que escribes con las teclas (lo dictado y lo pegado no se aprenden); no se aprenden palabras con cifras, `@`, puntos, barras y parecidos. Puedes verlas y borrarlas en la app. |
| Tus GIFs | Carpeta privada de la app (zona sin copia de seguridad) | Nunca van a la galería. Se comparten con la app del chat solo cuando tocas uno, con un permiso temporal de solo lectura. |
| Ajustes, emojis recientes | Preferencias privadas de la app | |
| Claves de API y fichas de ChatGPT | Almacenamiento privado de la app | Cifradas con AES-GCM con una llave guardada en Android Keystore. Las claves las pegas tú; **ninguna clave viene en la APK ni en este repositorio**. |

Las copias de seguridad de Android y el paso de datos a otro teléfono están desactivados para todos los datos de la app (`allowBackup="false"` y reglas de exclusión), así que no se copian a la nube.

### Lo que puede salir del teléfono, y cuándo

Nada de esto pasa a menos que *Usar Internet* esté encendido **y** haya al menos un proveedor con clave (o ChatGPT conectado). En una instalación nueva *Usar Internet* y *Corregir el dictado con IA* vienen encendidos, pero sin clave y sin ChatGPT no sale nada.

1. **Botones IA y Traducir.** Al tocarlos, el texto del panel de Revisión (escrito, dictado, o el que tenías seleccionado en el campo, que se copia al panel al abrirlo; hasta 4.000 caracteres) va al primer proveedor de tu lista que conteste. Solo *Insertar* escribe el resultado en la app que estás usando.
2. **Corregir el dictado con IA** (viene encendido; se apaga en *Internet y claves*). Al terminar un dictado *con revisión*, el texto dictado del panel sale para arreglar palabras mal oídas, puntuación y mayúsculas. **No** sale si parece un dato privado (números de tarjeta o cuenta, Seguro Social, códigos de 6 cifras o más, claves), si pasa de 4.000 caracteres, ni en los casos de la lista de «nunca». Si la IA cambia demasiado, se queda el texto original. El dictado *directo* no pasa por la IA.
2b. **Mejorar el corrector con IA** (desde la 1.0.3; **viene encendido**, pero no sale nada si no hay Internet **y** una clave de IA o ChatGPT conectado; se apaga en *Internet y claves*; si ya tenías claves o ChatGPT antes de la 1.0.3, empieza apagado y la app te ofrece encenderlo una vez). El corrector funciona en el teléfono sin Internet. Cuando escribes una palabra que parece mal escrita, sale **la oración que estás escribiendo** (solo la oración en curso, hasta 200 caracteres antes del cursor), esa palabra y las sugerencias del teléfono, para que la IA escoja la que encaja con la oración. La IA solo puede reordenar esas sugerencias o proponer una palabra parecida; la autocorrección al dar espacio nunca usa su respuesta. **No** sale en los casos de la lista de «nunca», en campos de usuario ni en preguntas de seguridad (como el apellido de soltera de la madre), si la oración parece un dato privado, si el campo no permite sugerencias, ni más de 20 veces por minuto. Si la IA tarda más de 2 segundos o falla, se quedan las sugerencias del teléfono.
3. **Responder** (dictar la respuesta a un mensaje copiado). Solo sale tu idea para la respuesta, nunca el mensaje copiado, y no sale si parece un dato privado.
4. **Voz mejorada** (viene apagada). Si la enciendes y tocas *Escuchar* sin seleccionar nada, el último texto que copiaste (hasta 1.500 caracteres) va a OpenRouter para convertirlo en voz. De fábrica el modelo de voz es Google Gemini vía OpenRouter; si cambias el modelo, lo recibe el proveedor de ese modelo a través de OpenRouter. No se envía lo copiado que Android marca como privado ni lo que parezca una clave o contraseña. El audio que regresa se oye desde la memoria y no se guarda.
5. **Conexión con ChatGPT** (experimental). Abre en tu navegador la página de inicio de sesión de OpenAI; la app recibe el regreso en una dirección local de un solo uso dentro del teléfono (127.0.0.1). Las fichas se guardan cifradas como se dijo arriba.
6. **Modelo opcional Nemotron.** El laboratorio de voz puede abrir en tu navegador la página oficial de descarga; tú importas el archivo. La app no lo baja por su cuenta.
7. **Guía de pantalla** (desde 1.1.0; **apagada hasta que la enciendas**: la activas en los ajustes del teclado *y* enciendes a mano su servicio de Accesibilidad de Android). Cuando pides *Guíame* o *Tradúcelo*, la app lee el **texto visible de la pantalla actual** (hasta 6.000 caracteres, tapando antes contraseñas, claves, Seguro Social, números de cuenta o tarjeta, fechas de nacimiento y códigos largos) y lo envía, junto con tu meta, al proveedor de IA que configuraste, para saber qué botón señalar. *Lee mi pantalla* usa solo la voz del teléfono y no envía nada. En el *Modo seguro* (de fábrica) no lee apps de bancos, pagos, billeteras o cripto, ajustes del sistema, administradores de contraseñas ni campos privados; **en un navegador web las páginas sí se leen**. El *Modo abierto* opcional (apagado de fábrica, con aviso de riesgo y casilla) relaja algunos límites; entonces pueden leerse y enviarse pantallas de apps de bancos. El servicio no puede tocar, deslizar ni tomar capturas; solo escribe una dirección web o una búsqueda que dijiste en tu meta, en un campo de dirección o de búsqueda. No guarda nada. No funciona en modo privado.

**Quién recibe el texto:** solo el proveedor que contesta, con tu clave: Groq, Cloudflare Workers AI, OpenRouter, Ollama Cloud, Google Gemini u OpenAI (ChatGPT, pedido con `store: false`). Cada proveedor tiene su propia política de privacidad. Los planes gratis pueden usar tu texto para mejorar sus productos (por ejemplo, el plan gratis de Gemini). Para textos delicados, escríbelos tú sin IA.

### Lo que nunca sale del teléfono

- El audio del micrófono.
- Nada mientras el campo es de **contraseña**, PIN u otro dato sensible, mientras está el **modo privado** o con el teléfono bloqueado.
- Lo que escribes en la app que estás usando (fuera del panel de Revisión), salvo la oración en curso cuando *Mejorar el corrector con IA* está encendido, como dice el punto 2b.
- Lo copiado, salvo con *Voz mejorada* encendida como dice el punto 4.
- Tus palabras aprendidas, frases rápidas, GIFs y ajustes.

### Permisos

`RECORD_AUDIO` (dictar), `INTERNET` (solo para lo opcional de arriba; solo HTTPS, el tráfico sin cifrar está desactivado), `VIBRATE` (vibración de las teclas). La app no pide contactos, ubicación, almacenamiento, teléfono ni acceso a notificaciones.

### Otras cosas que conviene saber

- *Escuchar* usa el motor de voz instalado en tu teléfono (por ejemplo, el de Google o el de Samsung). Ese motor es otra app con su propia política.
- Como cualquier teclado de Android, Titans Keyboard ve lo que escribes en las apps donde lo usas. Así funcionan los teclados; Android lo avisa al activarlo.
