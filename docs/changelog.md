# Changelog

Only user-visible changes. What leaves the phone is described in [PRIVACY.md](../PRIVACY.md).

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
