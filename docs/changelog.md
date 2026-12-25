# Changelog

Only user-visible changes. What leaves the phone is described in [PRIVACY.md](../PRIVACY.md).

## 1.6.0-beta (versionCode 10)

This is a **beta**. Read "Not tested" below.

**Updating from 1.5.0:** *Listen* now reads with Aria, also if you had chosen a voice of your phone. Dictation uses Canary, also if you had chosen Vosk, Whisper or Nemotron. The update deletes from the phone the Vosk model (about 60 MB) and, if you had imported it, Nemotron. The first time a voice speaks, about 80 MB are set up on the phone. As in every minor version, *Open mode* turns off and has to be accepted again.

**Titans voices** (new)
- Four voices that speak on the phone, without internet: **Aria** (the default), **Destinny**, **Atlas** and **Prometeo**. Choose one in *Settings → Voice for Listen*, or with *Voice* in the Review.
- They read everything the keyboard says aloud: *Listen*, the Review, "Listen with Titans", the Screen guide and *Talk to the AI*. Normal or Fast speed, besides the reading speed.
- They speak Spanish. English text is read by your phone's own voice, which also takes over if there is little memory or space, or if the voice fails.
- They are not under the MIT license and may not be extracted or reused. The engine is NeuTTS, whose license limits commercial use. See [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md#titans-voices-160).

**Dictation**
- Canary is the only engine that comes in the app and there is nothing to choose. On phones with little memory (less than about 6 GB) or if Canary does not open, the keyboard uses Whisper on its own and tries Canary again after 10 minutes. That includes the case where loading Canary closed the keyboard: the next dictation uses Whisper instead of closing it again. If you had chosen Canary on a phone with little memory, that is kept. *Parakeet* is still an optional download.

**Talk to the AI**
- Waits 1.5 seconds of silence instead of 2 before answering, asks ChatGPT to think less so it answers sooner, and shows in small print how long each part took.

**Removed**
- *Enhanced voice* (OpenRouter) and the choice of phone voice; the Vosk engine; the *Local engine* and *Engine for Spanish* settings; the *Voice Lab* and the Nemotron import.

**Permissions and size:** no new permissions. About 450 MB (about 40 MB more: the voices add about 90 and what was removed took about 50).

**Not tested in this beta**
- This public version has not been tried on a phone. The voices were heard on one foldable phone in an earlier build; the changes of this version (Aria by default, the new settings screen, the clean-up when updating) have only been checked with automated tests.
- Phones with little memory, where dictation now uses Whisper instead of Vosk.
- Speed, heat and battery of the voices on other phones. On a slow phone there can be silences between sentences.

## 1.5.0-beta (versionCode 9)

This is a **beta**. Read "Not tested" below before relying on the new parts.

**Updating from 1.4.0:** your keyboard style is kept, on both screens, until you choose another. The small bar on top now makes the keys taller instead of lifting the keyboard; if you had raised it, you start with that height, up to 40 dp. *Open microphone* and *Search the internet* are off. *Claude* is added at the top of your *Text* list and *OpenAI API* at the end; without a key they are skipped. As in every minor version, *Open mode* turns off and has to be accepted again.

**Keyboard styles**
- 19 new styles: 12 for a wide screen (A to M, no L) and 7 for a narrow one (1 to 7), light and dark, tilted, in an arc or with round keys. Settings has one section for the unfolded screen and another for the folded phone, and the keyboard switches when you fold or unfold. The styles from before are still there.
- The new styles have no number row unless you turn it on in *Key size*. "Half folded" styles (G and M) are chosen by hand: the keyboard does not detect the hinge.
- The touch goes to the key you see, also when it is tilted. A touch in a gap goes to the nearest key.
- The small bar makes the keys grow and the bottom row stays where it is. Double tap: default height.
- The new styles also stay clear of Android's bar, the camera cutout and rounded corners, and key labels shrink to fit if Android's font size is very large.
- New app icon.

**Talk to the AI** (new)
- A golden orb next to the microphone (in the middle column in split styles). Tap it and talk; it answers in writing and out loud, and then asks "Anything else?". Tap the orb to finish talking, cancel or interrupt. It needs an AI: one with your key, ChatGPT, or one inside the phone.
- "Write…" puts on a card exactly what you said, with no AI. "Generate a message…" asks the AI to draft it with only what you said, and *Use my words* puts your own words back. Nothing goes into the app until you tap *Insert* (or say "insert it"), and it never sends anything.
- "I heard: …" shows what dictation understood, so you can tell a hearing mistake from an AI mistake.
- It can use the visible text of your screen if you ask about it or tap *Look*, and only with the Screen guide on. It does not see photos or videos.
- *Open microphone* (off; turning it on shows an "Are you sure?" window): it listens again by itself after each answer.

**Search the internet** (new, off; turning it on shows an "Are you sure?" window)
- Inside *Talk to the AI*, when you ask to check, research or look something up. The answer shows its sources, which open in your browser. If nothing was searched, it starts with "Not verified". ChatGPT, Claude, OpenAI API, Ollama Cloud and OpenRouter can search; most of them charge for each search.
- *Talk and search* (Internet and keys) is a separate order for *Talk to the AI*. The order of *Text* (dictation, AI, Translate) does not change with it.
- *Key only for search* (optional): a second key of the same provider, to keep that spending apart and give it its own limit. If it fails, the keyboard says so, once per conversation, before another key answers.

**New AI providers** (your own key, paid): *Claude (Anthropic API)* and *OpenAI API* (not the ChatGPT plan). Saving a key shows an "Are you sure?" window. If the credit runs out, the next AI answers and you are told once.

**Fixes**
- *Phone AI* shows "The download requires Wi‑Fi." while the model is missing.
- If the system takes the network permission away from the app (GrapheneOS and similar), AI requests now count as "no internet" instead of risking an unexpected error.

**Permissions and size:** no new permissions, libraries or models. About the same size (about 410 MB).

**Not tested in this beta**
- None of the new parts has been tried on a real phone in this public version. In a previous build, the new styles and the orb were seen in an Android 13 emulator with a pretend AI; the *Look* and *Use my words* buttons, the sources and the new settings screens have not been seen drawn at all.
- No real call to Claude, OpenAI API or any search service has been made: formats follow their public documentation (checked on 22 December 2026) and the answers used in the tests are invented. Prices, limits and speed can differ.
- Typing comfort in the new styles, TalkBack with tilted keys, battery and heat with the orb, Bluetooth headphones, and real back-and-forth conversation.
- What the AI does with its instructions (not inventing details, not putting private names in a search) is not guaranteed.
- GrapheneOS and phones that use 16 KB memory pages. The Vosk library is still built for 4 KB pages, so on those phones the Spanish Vosk engine may not open; choose Whisper or Canary in *Local engine*.

## 1.4.0-beta (versionCode 8)

This is a **beta**. Read "Less tested" below before relying on the new parts.

**Updating from 1.3.0:** nothing new turns on by itself and nothing is downloaded by itself. *Phone AI*, *On-device model*, *Parakeet*, *Detect language when dictating* and *Learn from my dictation corrections* are off until you turn them on. If you already had keys or ChatGPT connected, or had reordered the list, *Phone AI* and *On-device model* appear at the end of your AI list; on a new install they appear first (also off). As in every minor version, *Open mode* turns off and has to be accepted again.

**Dictation**
- The microphone opens first and the speech engine loads while you are already talking, so the first words are not lost. Finishing before the engine has loaded now waits for it and gives you the text.
- *Detect language when dictating* (new, off): decides between Spanish and English from the first two seconds and tells Canary. If it is not sure, the keyboard language is used. Decided once per dictation; only with Canary.
- *Parakeet* (new, optional download of about 490 MB, about 670 MB on the phone): NVIDIA Parakeet TDT 0.6B v3 for Spanish and English. Needs a phone with 8 GB of memory or more. The download can be paused and resumed and is checked by SHA-256; if you leave the screen, it only continues by itself on a connection that is not metered. If there is not enough free memory, dictation uses the usual engine and says so.
- *Learn from my dictation corrections* (new, off; turning it on shows an "Are you sure?" window): if you fix the same misheard word twice in the Review, it becomes a rule. A change made by *Fix dictation with AI* that you insert counts too. Everything is encrypted on the phone and can be deleted in *Memory*. The rules apply if *Apply my corrections automatically when dictating* is on.

**AI inside the phone** (new, off)
- *Phone AI*: Gemini Nano through Google's AICore, on phones that have it. A folded *Google details (AICore)* section shows the raw state and the last Android error code.
- *On-device model*: Qwen2.5-1.5B-Instruct run by MediaPipe, an optional download of about 1.6 GB checked by SHA-256. Needs a phone with 8 GB of memory or more; it takes about 2 GB of memory while in use and is released after 10 minutes without use or when memory runs low.
- Both can answer *AI*, *Translate* and *Fix dictation with AI* without internet. If one fails, is still opening or takes too long, the next one on your list is used; if that one is an internet provider, the text goes to it. They are not used for the spell checker or the Screen guide.
- Broken letters such as "usÃ³" in an AI answer are repaired to "usó"; an answer that cannot be repaired is discarded and the next AI is used.

**Translate and AI list**
- *Translate* now opens a row with *Correct*, *English* and *Spanish*, and the keyboard's own microphone dictates into it. Only *Insert* writes into the app. Text that looks private is translated with the local rules, without any AI.
- *Move up* and *Move down* are always visible on each AI card, without opening it.
- The Review waits up to 18 seconds (before 15) for the AI to fix a dictation. You can still insert without waiting.

**Listen**
- *Voice for Listen*: choose the phone voice for Spanish and for English, with a sample and an *Install voice* button. Without a choice, Android's system voice for that language is used (before, the first one in alphabetical order).

**Permissions and size**
- New permissions: `com.google.android.apps.aicore.service.BIND_SERVICE` (added by Google's ML Kit library for *Phone AI*) and `ACCESS_NETWORK_STATE` (ML Kit, and to avoid resuming a model download on mobile data). The component ML Kit uses to send usage statistics to Google is removed (see PRIVACY.md).
- The APK grows by about 36 MB, mostly the MediaPipe engine.

**Less tested in this beta**
- *Parakeet*, above all on phones with little free memory. Its memory limits are estimates.
- *On-device model*: memory use, heat and battery have not been measured. It has been downloaded and used on one phone.
- *Detect language when dictating*: accuracy with real voices, and mixing both languages in one sentence, which it does not handle well.
- *Phone AI* depends on the phone: many do not have it, on some Google's download never finishes, and Android may refuse to run it from a keyboard (the details section then shows code 30).
- Opening the microphone before the engine: with Bluetooth headphones, the Screen guide could hear the end of its own beep or voice.
- The removal of ML Kit's statistics sender was checked in the APK, not by watching a phone's network traffic.

New components: ML Kit GenAI Prompt API and MediaPipe Tasks GenAI, with their dependencies (see THIRD_PARTY_LICENSES.md).

## 1.3.0-beta (versionCode 7)

**Updating from 1.2.0:** *Listen between tasks* and *Open mode* are off after the update (a one-time migration, key `guia_migrado_1_3_0`). The Screen guide's own switch, its warning and the Android Accessibility service are left as you had them. Three new permissions are declared for *Listen between tasks* (see below); they are only used while that option is on and a session is open.

**Keyboard styles and size**
- *Keyboard style* replaces *Split keyboard*: *Classic*, *Clean* (thinner toolbar, bigger keys, no number or editing rows unless you bring them back), *Split apart* (two halves against the edges) and *Ergonomic split* (smaller halves tilted 6°), plus *Automatic* (Classic on a narrow screen, Split apart on a wide one, as before). Your old *Split keyboard* choice is carried over. On a screen under 500 dp wide a split style is shown as Clean, because the halves would get tiny keys.
- In both split styles the centre column always has four round buttons: AI, Emoji, Listen and the microphone.
- A small bar on top of the keyboard moves it up or down. Press and drag it (or use its accessibility actions); a double tap, or *Put the keyboard back in place* in Settings, returns it to where it was. The height is saved separately for the phone folded, unfolded and sideways.
- *Key size*: Small, Normal or Large, plus fine-tuning of height and spacing.
- Classic and Clean are no longer capped at 740 dp wide (up to 1100 dp), and keys are taller on tall, narrow screens. The usable width now subtracts what Android covers on the sides.

**Spanish suggestions and dictation**
- Suggestions in Spanish no longer need accents or "ñ" to match, learn word pairs per spelling (*esta*/*está*, *si*/*sí*), preload both dictionaries and still work if the encrypted memory cannot be read (they just don't use it).
- *Engine for Spanish* (new, *Automatic* by default): when you dictate in Spanish it uses Canary if the phone has plenty of memory (about 6 GB or more), even if *Local engine* is set to another one; otherwise, or if Canary fails, your *Local engine*. English is unchanged. Everything stays on the phone.
- Faster speech: fewer lost words at the cuts (no detector reset, cuts on short pauses, overlap without repeated words).
- *Suggestion diagnostics* (folded in Settings): counts how often suggestions appeared and, if not, why (by language and reason). Only numbers, on the phone, with *Clear counters*.

**Screen guide**
- It is now a conversation: after each task it says "Done. What's next?". A gold label at the bottom always says what it is doing (listening, thinking, tapping, waiting for you) and a small cursor travels to the button it is about to tap. "Stop", "I'm done", the shortcut, a silence, the session limit (5, 10 or 20 minutes) or the task limit (20) end it; locking the phone, a call or private mode always end it.
- Optional sound cues (a short beep when it starts and stops listening).
- "Insert it" / "insert it and send it": puts the draft the guide wrote into the field (never the text it read or translated).
- Opening apps: the app list is read every time (including folders, the dock and work-profile apps when Android allows it), so it finds apps it can't see on the screen, understands "whats app" or a small typo, asks when two apps match equally, and asks for a "yes" if a doubtful name points to a banking, system or password app. If it can't find one, it says how many apps it saw and up to three similar names (never sensitive ones).
- After typing a search or web address that you asked for, it presses *Search* (the keyboard's search key in that field, or the Search/Go button if the key doesn't respond). Never in message fields.
- **Listen between tasks** (new, **off by default**; turning it on shows an "Are you sure?" window): one tap on the shortcut opens a session in which the keyboard listens between tasks, so you don't have to tap again. While the session is open, Android shows its green microphone dot and a "Guide listening" notification with a *Stop* button. The microphone opens only when the guide is waiting for you and the phone is not speaking; it closes while the guide thinks or acts, when another app takes the microphone, or after the silence you choose (15, 30 or 60 s). *Read my screen* and *Translate it* can be asked by voice. In this session, sensitive steps always ask for a "yes" (even in Open mode), and a spoken "yes" only counts within 8 seconds after the question. Audio is not saved and does not leave the phone; the text it understands is handled like any other guide goal (see PRIVACY.md).
- New permissions for this option: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE` (a foreground microphone service that exists only during the session) and `POST_NOTIFICATIONS` (asked when you turn the option on, so the notification with *Stop* can show).

No new third-party components, models or libraries compared with 1.2.0.

## 1.2.0-beta (versionCode 6)

**Screen guide that can act** (still optional and off until you turn it on)
- Updating from 1.1.x turns the guide's in-app switch off once (the Android Accessibility service is left as it was), so you see the new warning before the guide can act. *Open mode* accepted in 1.1.x also turns off: its acceptance now counts per "major.minor" version (1.1 → 1.2 asks again; 1.2.0 → 1.2.1 does not).
- On a new install the guide's switch, Open mode and the bubble are off.
- During a guide you asked for, it can open an app by name ("open WhatsApp"), go back, go home, scroll and tap the element it marked, using Android's accessibility click and scroll actions. No gestures, no screenshots, no new permissions.
- *Safe mode* (default) asks before anything sensitive (send, delete, confirm, allow, post, call…) and only does it after a "yes" within 45 seconds; *Open mode* does those steps without asking.
- In any mode it never taps password, PIN or code screens, anything involving money, Android settings (including Security and Accessibility), permission prompts, the installer, password managers, uninstall, or the keyboard's own app. Opening a banking, system or password-manager app proposed by the AI needs a "yes".
- Limits: 12 steps per goal, 25 AI calls a minute, 30 actions per guide. It does nothing with the phone locked, in private mode or during a call; "stop" or the shortcut stops it at once.

**Accessibility shortcut, guide bubble and gold menu**
- The Accessibility shortcut, or a movable gold "T" bubble (setting *Guide bubble*, off by default; turning it on asks "Are you sure?"), opens a menu: *Guide me*, *Read my screen*, *Translate it*, *Stop the guide*, and *Yes, tap it* when the guide is waiting for your "yes".
- *Guide me* from the menu listens for your goal with the keyboard's offline dictation in a small window, without opening the keyboard.
- The bubble hides while the keyboard is showing and while the phone is locked.

**Password manager suggestions and "Paste code" chip**
- New setting *Autofill passwords and codes* (on by default) and a *Choose password manager* button.
- Your password manager's suggestions appear in the suggestion bar (Android inline suggestions); the manager draws them and the keyboard never receives the username or password.
- A *Paste code* chip offers a 4–8 digit code copied in the last 2 minutes and not marked private. It is not saved, sent or learned, and it never appears in password, PIN, card, CVV, SSN, account, tax-ID, birth-date, postal/promo-code or amount fields, in private mode or with the phone locked.

**Folded settings**
- Settings sections start folded (the main screen shows short status lines under each title); explanations sit behind a small "?".
- Turning on a sensitive option (Screen guide, guide bubble, autofill, screenshots, *Use internet*, AI correction, a provider, enhanced voice, connecting ChatGPT, saving a Gemini key) first shows an "Are you sure?" window with its real risks. Turning things off never asks. *Open mode* keeps its full-screen risk notice.

**Fixes**
- Spanish now shows correctly when the phone's languages are "Spanish, English": Android was skipping the default `values/` folder and falling back to English. Every translated text now also has a `values-es` copy (checked by a unit test).

## 1.1.0-beta

- Screen guide: *Guide me*, *Read my screen* and *Translate it*, with *Safe mode* and *Open mode*.

## 1.0.3-beta

- Offline word correction in the suggestion bar, autocorrect on space with undo, and optional *Improve the spell checker with AI*.

## 1.0.1-beta and 1.0.2-beta

- The keyboard no longer sits under the Android navigation bar or rounded corners; split-keyboard halves are anchored to the screen edges and about 15 % narrower.
