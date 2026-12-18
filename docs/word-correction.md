# Word correction (1.0.3)

Titans Keyboard corrects misspelled words **on the phone, without internet and without AI**. An optional AI
helper may improve the suggestions when *Use internet* and a key are on (see [PRIVACY.md](../PRIVACY.md));
everything below works without it, and autocorrect on space only uses the local engine.

## What the user sees

- While typing a word that is not in the dictionaries, the closest word shows **first** in the suggestion bar
  (second if a prefix completion is still typing it, e.g. `trabaj` → `trabajo`). A correction saved by the user
  still comes first.
- On **space**, if the engine is very sure, the word is replaced (`kasa ` → `casa `, `teh ` → `the `,
  `tambien ` → `también `, `porfavor ` → `por favor `).
- **Backspace right after** puts back exactly what was typed (without the space) and that word is not corrected
  again in this field. Any other key, tap or cursor move ends the undo.
- Switch: keyboard settings → *Correct misspelled words* (on by default).

## Where it never acts

Only where the bar shows suggestions: never in passwords, PINs, email, URL, number or other sensitive fields,
private mode, incognito, with a selection, or in user-name / security-question fields (no autocorrect there).
It never touches proper names (capital letter mid-sentence), acronyms (`IRS`, `CFPB`), mixed case (`iPhone`),
chat abbreviations (`xq`, `tqm`, `lol`), laughs (`jajaja`), stretched words (`holaaa`), words with digits or symbols,
words of 1–2 letters, or words the user has learned. A capitalized word at the start of a sentence (which may be a
name) is only auto-corrected for accents, swapped letters or two joined words; other fixes stay as suggestions.

## How it works (`CorrectorPalabras.kt`, pure Kotlin)

- **Index** (`LexicoCorrector`): built once per language on the dictionary thread from the same wordfreq lists
  (`assets/diccionario`, 40,000 words each). Each word, without accents, and each of its one-letter deletions is
  stored as a 32-bit hash in one sorted `LongArray` (SymSpell-style), about 2.7 MB per language. Lookups are a few
  binary searches.
- **Candidates**: one edit away (extra, missing, wrong or swapped letter; accents are free), two edits for words of
  7+ letters (only if nothing is one edit away; scans the 20,000 most common words with a letter-mask filter
  instead of storing double deletions, which would cost ~16 MB per language), user words, and two joined words when
  the pair is known (`por favor`).
- **Score**: word frequency (log of rank), weighted error cost (same sound `b/v`, `c/k/s/z`, `g/j`, `y/i` 0.5;
  neighbour key on QWERTY 0.6; swapped letters 0.7; doubled letter or `h` 0.5–0.6; other 1.0), +1.5 for user words,
  +2.5 when the previous word and the candidate are a known pair (the user's own pairs and the built-in ones), −1.0
  for the language that is not on the keys.
- **Words that exist are not "corrected"** in either language (Spanish and English are both checked, so mixed
  typing like `collection` or `charge` stays). The wordfreq lists contain some common misspellings, so three safe
  exceptions apply: a missing accent when the accented form is at least 8× more common and the pair is not a real
  pair (`esta/está`, `solo/sólo`, `publico/público` and similar are never auto-changed); swapped letters in a very
  rare word that become a top-1,000 word (`teh`); and two joined words with a known pair (`porfavor`).
- **Sure** (autocorrect on space) only when the best candidate beats the second by a clear margin (score ≥ 1.5),
  the error is small, and the target word is common (rank ≤ 15,000) or one of the user's words.
- Speed: about 0.3–0.5 ms per word on a desktop JVM after warm-up (tested limit: < 10 ms per word).

## Privacy

The local engine uses no network and stores nothing: the list of words not to correct and the pending undo live in
memory only and are cleared when the field changes. Learned words keep the same rules as before (encrypted,
on the phone).

## Optional AI helper ("Improve the spell checker with AI")

- **On by default** (`AjustesNube.PALABRAS_DE_FABRICA = true`), but nothing is sent without internet **and** an AI
  key or ChatGPT connected. Installs that already had keys or had seen the internet notice start off and get a
  one-time "Turn on" notice. Changing the factory value is that one constant (then update PRIVACY.md 2b and the
  `tkn_corregir_palabras_*` texts).
- Only with *Use internet* on, a key (or ChatGPT) and this switch on. Only for a word the local engine marks as
  misspelled, with local candidates, no saved correction and no prefix completion, after a 350 ms pause.
- What is sent: the current sentence (up to 200 characters before the cursor), the word and up to 5 local
  candidates. Never in passwords, sensitive fields, username fields or security questions (mother's maiden
  name), private mode, or if the sentence looks like private data. At most 20 requests a minute; 2 s timeout.
- The AI can only reorder the candidates or propose one word within edit distance 2. It only changes the
  suggestion bar; if it puts a different word first, autocorrect on space does not replace the word.
- The short in-memory cache is cleared when the field changes or private mode is turned on.
