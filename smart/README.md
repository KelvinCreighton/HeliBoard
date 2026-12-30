# HeliBoard Smart — a HeliBoard fork with context-aware, self-adapting autocorrect

Fork of HeliBoard (GPL-3.0), still in development. The stock decoder still generates candidates; a new layer
(`app/src/main/java/helium314/keyboard/latin/smartcorrect/`) decides which one wins and whether to auto-apply it.

## How it works
Score per candidate (nats): decoder score (relative + absolute) − keyboard-aware edit cost (adjacent keys, transpositions,
doubled letters, apostrophes) + your personal n-grams + correction memory (what you accepted / reverted / picked)
+ dictionary-whitelist bonus + **SmolLM2-135M** (llama.cpp, Q8, on-device, async off the UI thread) log-prob of the word
given the last ~160 characters. The correction is applied only if it beats the typed word by a margin
(small for non-words, larger for valid words, larger still for capitalised names). The settings
(Autocorrect & suggestions) have an eagerness slider and a neural on/off switch. The smart layer is always on, and the slider is also used for the
stock autocorrect (`SmartCorrect.stockConfidence`), which decides while the model is off, loading or too slow.
Learning is disabled in incognito mode / when personalised dictionaries are off / in password fields.
Everything is offline; the model is bundled in the APK. Installs beside normal HeliBoard (`helium314.keyboard.smart`).

## Fixing earlier words (1.0)
After every space the last 3 words are scored again, now with the words that came after
them: same candidates as the autocorrect saw (plus confusables: its/it's, their/there/they're, your/you're, …), same
scoring, plus the language model on the whole rest of the sentence. A word still as typed needs the same evidence an
autocorrection would, minus a little for dictionary words (the right-hand context makes the model far more reliable);
an unknown word that was kept on purpose gets no discount. Words picked by hand, slang (lol, tho, babe, …),
mid-sentence names and ALL-CAPS are never touched. A change is highlighted like an autocorrection and learned like one.
Backspace right after a fix undoes it if "Backspace reverts autocorrect" is on (one switch for both). Missing spaces
("upthere" → "up there") are now corrected too.

Held-out results (same synthetic method, `smart/tools/revise_eval.py`, 3 words rechecked; before → after recheck):
| | book text | SMS text |
|---|---|---|
| typos fixed | 81% → 89% | 75% → 83% |
| real-word errors (their/there, form/from…) fixed | 55% → 92% | 34% → 80% |
| missing apostrophe fixed | 68% → 91% | – |
| correct words changed by the recheck | 0.0–0.5% | 0.8% clean, 2.3% confusables, 2.5% slang |

## Learned words (after 1.0)
* The word being typed and the earlier words use one rule (`SmartCorrector.requiredMargin`, `isKnown`, `isUserWord`).
  A word the dictionary doesn't know but you wrote at least twice is one of your words: it is not scored as a likely
  typo and needs the full "unknown word" margin to be replaced. The earlier-word check gives its right-hand-context
  discount only to dictionary words that aren't your own, and to commonly confused pairs.
* A word that only the keyboard's typing history knows no longer counts as a dictionary word.
* Undoing an earlier-word fix (backspace, or going back and writing the word differently) is remembered as a rejected
  correction, and the word counts the fix moved are moved back.
* Settings → Your words & privacy → What the keyboard learned: tabs for remembered corrections and learned words,
  with search and delete; in the menu: technical details (model state, and its speed on this device, kept over restarts), save / load learned words as a zip
  (`ngram.tsv` + `corrections.tsv`; loading replaces what is on the device) and "Forget everything".
* The bin on a long-pressed suggestion only unlearns the word (language model + typing history), it never blocks it.
* Symbols inside a word ("co.e", "h3llo", "tha5s") are fixed like typos (`ContextReviser.symbolFix`, also for earlier
  words): each symbol may become any letter, an apostrophe, or nothing, plus a missing apostrophe on top; only real
  words (dictionary or the user's) are candidates. Keys next to the symbol on the keyboard on screen (`KeyNeighbors`,
  read from the layout, incl. long-press characters) start out cheaper; what is kept or undone for a symbol in any word
  (stored as corrections like ". → m") moves every letter from there. Needs "Understand the sentence".
* Punctuation no longer autocorrects at once: "mo." waits. A space or Enter (or the send action) right after makes
  the correction ("mo. " → "most. "); letters after it ("mo.ent") drop it, and the part after the symbol is not
  autocorrected on its own, so the whole word is judged. The model name shown in the settings comes from
  `assets/smartlm/model.name`, written by `smart/tools/fetch_model.sh`.
* The arm64 language model library comes in three builds (baseline, dotprod, i8mm); `LlamaLm.libraryNames` picks the
  fastest the CPU supports. Until 1.0 (v8) only the i8mm build existed and crashed the keyboard (SIGILL) on phones
  without it, such as the Galaxy S21.

## Swipe typing
HeliBoard's own swipe typing needs Google's closed library. Without it, the fork uses its own decoder (`latin/swipe/`):
* `SwipeLexicon`: the main dictionary as a letter tree, read from the installed .dict in the background when the
  keyboard is first shown. Personal dictionary, contacts, app names and learned words are a second, small tree.
* `SwipeDecoder`: finds the words whose letters fit the path of the finger (key distance, distance from the line
  between two keys, direction, slower at letters), plus how common the word is.
* `SwipeRanker`: when the finger is lifted, the language model scores the 8 best shapes after the text so far
  (`SmartCorrect.scoreSwipe`, off the main thread, at most 500 ms; without an answer the shape alone decides). It reads
  the text before the word while the finger still moves, and runs on 2 threads: with 4 it stalled for seconds while the
  swipe was drawn (emulator), and never answered in time.
* A new swipe or key first puts in the word of the last swipe (`LatinIME.finishPendingSwipe`), or it would be lost.
* Settings → Swiping has only what people change (2026-12-29). Fixed: the line fades in 800 ms, swipes within 500 ms after
  a tap are ignored, 5 steps on the space bar for the next language, the touchpad keeps moving at the edge, the word
  follows the finger unless animations are off. The user can't load Google's library anymore (a file loaded earlier stays
  on the phone but is not used). One switch for the spaces around swiped words.
* One word per swipe; double letters and apostrophes are not swiped ("dont" -> don't).

Measured offline with real swipes of volunteers (https://huggingface.co/datasets/futo-org/swipe.futo.org, MIT, not part
of the app), about 1250 swipes not used for tuning, recordings that clearly are not a swipe of the word left out:
right word first 86% by shape alone, 90% with the language model; in the first three 93% / 94%. Many
of the misses are words the dictionary does not have.
On the emulator: `smart/tools/swipe_e2e.py test.jsonl 10` replays recorded sentences on the real keyboard.

## Design your keyboard
Settings → Design your keyboard. A picture of the keyboard on which every key can be changed, moved
(hold and drag), resized, added or deleted. Rows are added above and below, and removed with a button of their keys. The main
section is per language.
* Changes are saved by themselves (`KeyboardDesignerScreen`: half a second after the last one, on leaving, and before the real keyboard opens).
  Undo and redo work until the designer is closed, and only for what is shown (keys or toolbar).
* Earlier versions (`DesignHistory`, `design_history.json`, in backups): up to 10 for each page and language, and each toolbar. What a page was like is
  kept when it's changed for the first time in 30 minutes, reset, or replaced by an earlier version.
* `latin/designer/DesignExtras`: `QuickAdd` (one tap adds a row or a key next to the space bar), `ReadyMade` (keyboards to start from, made from the
  standard keyboard of the language) and `LanguageCopy` (brings rows without letters and added special keys to another language, which keeps its letters).
  All of them can be undone or are kept as an earlier version.
* Whole rows are moved by dragging (`RowMover`, "Drag rows") or with the buttons in the panel of a key, where they can also be copied and removed.
* The toolbars have their own part of the designer and work the same way (`ToolbarDesign`, `DemoToolbar`, `ToolbarPanel`): the toolbar and the
  one of the clipboard view, each as one list of buttons. They are stored in the settings for toolbar keys, pinned keys, clipboard
  toolbar keys and custom codes. The codes are shared by both (`Toolbars.with`).
* Sections (`latin/designer/Sections`, setting `keyboard_sections`): main is always there, symbols and more symbols can be
  removed and brought back, any number of others can be added. Adding and removing them can't be undone, and removing one deletes its earlier versions.
  * Own sections are `KeyboardElement.SECTION` with `KeyboardId.section`, stored in `layouts/section`, shared by all languages.
  * They are opened by a key with the label `section_<id>` (code -12000 - id). Ids are not used again.
  * Keys that would open nothing are not shown (`Sections.isDead`, in `TextKeyData.compute`). Without symbols, ?123 opens the next section.
* A design is a normal custom layout file whose first line is `// whole keyboard`. `KeyboardParser` then takes its rows as
  the complete keyboard: no number row, functional keys or positional number/symbol popups are added. So it shows up in
  the layout pickers, belongs to the profile and is in backups. The second line is the layout used before, for the reset.
* "Other pages" (`DesignPage.others`): number pads, number and phone fields, arrow keys, and the row below emojis and copied texts. They
  are designed the same way and shared by all languages. What a key is in date and time fields (`DesignKey.variants`) and how held
  keys are shown (`popupOptions`) can't be seen in the designer, but is kept until the key is changed. The bottom rows have only one row.
  `OtherPagesTest` compares them key by key too. "Back to the standard keyboard" always gives the layout of the app.
  The settings of a language have no list of layouts besides the main one any more. Choices made there before are still used.
* `latin/designer/DesignStore`: reads the current keyboard as a starting point (incl. long-press keys and what shift
  types), saves, resets. `DesignerCaptureTest` compares standard and captured keyboards key by key for 14 setups.
* `latin/designer/LayoutDesign`: the file format and all changes (move, swap, widths). `places` must follow
  `KeyboardParser.setReasonableWidths`.
* `latin/designer/KeyCatalog`: the keys to choose from. One line adds a function. The search also finds other Unicode
  characters by name or `U+20AC`, and any text can be put on a key.
  Each group belongs to a tab (`KeyTab`), alphabets of languages the user doesn't have are behind a button (`isMore`). The first tab has what is
  often added and what was picked last (`RecentKeys`). While searching, keys with a name are shown before all characters are checked.
* `KeyCatalog.languages`: a group for every enabled language (layout, held keys, digits), read each time, so a language
  added later is there by itself. Whole scripts are `script("Deva", 0x900..0x97F)`. Characters with a `meaning` (logic)
  are shown and found with it.
* Superscript and subscript keys (`ScriptShift`, codes -10901, -10902): tap for one character, twice to stay on, or hold.
  Only what Unicode has: no subscript b, c, d, f, g, q, w, y, z; upper case falls back to lower case. The characters are
  committed directly (`InputLogic.onScriptInput`), so autocorrect leaves m² alone.
* More rows make the keyboard taller (`ResourceUtils.sWholeKeyboardRows`), as the number row does.
* The number row is there by default (off in HeliBoard) and is a row like any other: removing or changing it is only for that keyboard,
  "Quick add" and "Add row on top" bring it back. The setting `show_number_row` has no switch any more. It's only read for keyboards without a design and for
  old designs, which are marked with `// number row: standard` or `custom` (`LayoutDesign.NumberRowMode`).
* There are no settings for extra keys any more (number row, also on the symbols page, emoji key, arrow keys):
  they are changed in the designer. Choices made before are still used.
* There are no settings for the order of the long press characters and for which one is shown in the corner, also not for a language:
  in the designer the first "When held" character is shown. Choices made before are still used.
* Settings → Keyboard setup → "Shift changes numbers to symbols" (off by default) is not a part of the design, but used for all digits
  of the number row (`KeyboardParser.applyNumberRowSettings`), unless the key has something else for shift.
* Forward delete (`FORWARD_DELETE`, -9) was added, it is not in HeliBoard.

## Remove space before punctuation
Settings → Autocorrect & suggestions, off by default: punctuation typed after a space moves next to the word (`InputLogic.tryMovePunctuationBeforeSpace`).
* Only after a word, number, quote or bracket and one space; not in password fields and terminals, and not for
  punctuation that has a space before it in the language (French ?).
* Backspace right after undoes it. ` :)`, ` ;D`, ` .5` and ` ./` stay as typed (`undoMovedPunctuationIfWrong`).

## Key styles
Settings → Look & size → Key style (`KeyStylePreference`): Material, Rounded, Pill, Square, Outline, Raised, Holo.
* Pill, Square, Outline and Raised are in `values/themes-shapes.xml`. They only set a few attributes (`keyCornerRadius`,
  `keyEdgeHeight`, `borderedKeyBackground`...) that are used in the key drawables of Material and Rounded.
* Holding a number types the symbol of a computer keyboard first (1 !, 2 @, ...), then the raised digit and fractions (`number_row.json`).
* "Show long-press symbols on keys" is also for the number row. Keys that open a popup have no "…" mark.
* There is no setting for the key codes of toolbar buttons. The designer changes what holding a button does; codes set before are still used.
* There is no setting for the icon style. Every style uses one complete set in `KeyboardIconsSet` (square or round corners).
  The old icons, including the incomplete Holo set, can still be selected in "Change icons".
* A drawable without `<solid>` gets filled when it has a color filter, that's why the outline has a transparent one.

## Toolbar settings
The buttons are changed in the designer, the rest is on the page "Keyboard setup", like the clipboard settings.
The language button always goes to the next language, never to another keyboard app (HeliBoard has a setting for that). Hold it to choose a keyboard.

## The toolbar opens and closes by itself
On by default here, off in HeliBoard ("Open / Close automatically" in Settings → Keyboard setup). It opens when there is
nothing to suggest (`LatinIME.mShowIdleToolbar`, a moment later so that it doesn't flash after every space), and closes when a
word is started. Opened with the arrow or in use (`isToolbarHeld`), it stays until something is typed.

## Character search
A button in the toolbar (on by default, Settings → Design your keyboard) opens `CharacterSearchActivity` between app and
keyboard. It searches the keys of `KeyCatalog` that write text, and returns the result like the emoji search. Empty search:
the characters used last (not stored in incognito mode), then all groups. Enter takes the first result.
* A new toolbar key is added to customized toolbars by `upgradeToolbarPref`, which only runs when the version code changes.

## Your words & privacy
* "My words" (`MyWordsScreen`) is the personal dictionary as one list of all languages. New words are for all languages, with Android's
  usual weight. Words added earlier keep their language, weight and shortcut, also when edited; the list says so where it matters.
* "Forget everything learned" (`SmartCorrect.forgetEverything`) deletes the learned words and corrections, HeliBoard's typing history of
  all languages, and the words of the last seconds that are not in it yet. Switching off "Learn from your typing" does the same.
  My words, text shortcuts and other profiles stay.
* Learned words are never added to the personal dictionary any more (was a setting, off by default).
* "Dictionaries" is the first row of the list of languages.

## Fewer autocorrect settings
Not settings any more, always as HeliBoard's default: shortcuts of the personal dictionary are expanded, capitals chosen with shift are kept,
the middle suggestion is not forced, shift doesn't cancel the automatic space, no punctuation suggestions, and "Show suggestions in
every app" leaves out web pages.

## Text shortcuts
Settings → Your words & privacy → Text shortcuts. Added by hand only: a short word that is written out as a longer text
when a space or punctuation follows (`latin/shortcuts/TextShortcuts.kt`, used in `InputLogic`).
* Independent of autocorrect, suggestions and dictionaries; never in password fields. Nothing is learned from it.
* Upper/lower case of the typed shortcut doesn't matter, the text is written exactly as entered.
* Backspace right after undoes it (with "Backspace reverts autocorrect" on); it is then left alone.
* Stored in the settings (`text_shortcuts`), so included in the backup.

## Profiles
Settings → Current profile. Each profile is its own keyboard: settings, languages, look, learned words and corrections,
personal dictionary, shortcuts, clipboard. New (empty), duplicate, rename, delete; switch in the settings or with the
toolbar button (`PROFILE`, can be turned off there). Code: `latin/profiles/`.
* The same in all profiles: the language model file, physical keyboard settings, app icon, emoji version,
  debug settings (`Profiles.globalSettings`).
* The first profile keeps its data where it was before; the others have `profiles/<id>/` and their own preferences file.
  It uses Android's personal dictionary, the others have their own (`PersonalWords`).
* New data: settings through `context.prefs()`, files through `Profiles.filesDir` belong to the profile by themselves.
  What is kept in memory must be let go in a `Profiles.Listener` or in `ProfileSwitcher`. `ProfilesTest` checks separation.
* A switch in the middle of a text: words written before it are not learned by the new profile, not even as context.
* "Learned words" files are of the current profile, and can be loaded in another one.

## Backup
`latin/profiles/Backup.kt`: one zip file with all profiles, their personal words, and the settings shared by all profiles.
* Loading replaces everything. The profiles of the backup are stored next to the present ones first, under new ids, and those are
  deleted only after the switch: an error before that changes nothing. So after loading, the first profile is not in the place
  of the first one any more, and has its own personal words (a copy of Android's) like the others.
* Backups of HeliBoard and of earlier versions of this app (one profile, no `backup.json`) are loaded by `OldBackup` into the
  current profile, as before.
* Not in a backup: the language model, the date of the last backup, files that don't match `Backup.filePatterns`.
* New kinds of files of a profile need a line in `Backup.filePatterns`. `BackupTest` checks saving, loading and broken files.

## Settings
`settings/SettingsMap.kt` says where every setting lives: page, group, common or under "More options", what it needs, and
more words to find it by. The main screen, the pages and the search are made from it.
* New setting: create it in a `create...Settings` function (name, explanation, switch/slider), then add one `item(...)` line
  to a group in `SettingsMap`.
* New page: one `page(...)` there. The code of the settings themselves is still where HeliBoard has it, for easier merges.
* `SettingsMapTest` fails if a setting has no place or no definition, a name is used twice, or a page gets too long.

## Edge-case checks (after 1.0)
Checked end to end with the real model: `smart/tests/edge_cases.tsv` (86 cases at first typed character by character
through the whole pipeline), real book and SMS text (clean, one confused word swapped, one typo), and the real
keyboard on an emulator (`smart/tools/e2e.py`, `smart/tests/e2e_cases.tsv`). Fixed:
* **A send in a chat app poisoned learning.** A word typed where an earlier fix had been (same position in the field)
  counted as "the user rewrote the fix", so the first words of the next message marked good fixes as rejected and
  blocked them. Now the text before the word must be the same, and the first word of an empty field starts afresh.
* **One undo blocked a confused pair everywhere.** Undoing "its" -> "it's" in "its tail" stopped every later "its going"
  fix. Kept / undone is now remembered per phrase (with the next word); elsewhere it only counts a little.
* Confused pairs (its/it's, your/you're, then/than…) are decided by the language model on the words around them
  (`ContextReviser.confusableMargin`, 1.5 nats, measured: 95% of swapped words fixed in book text, no clean word
  harmed). Before, they needed about 5 nats, so short sentences ("I think its going to rain") were rarely fixed.
* Apostrophes are added but not taken away for pairs like thats/that's, ill/I'll, cant/can't.
* A word of the same pair elsewhere in the sentence no longer pulls the word towards it ("Who's coming and whose car").
* While typing, a dictionary word is not swapped for its confused partner ("I want to go too" stayed "to"); the
  earlier-word check decides with the next words. A dictionary fix like "lets" -> "let's" can now be undone by it.
* A dictionary word is replaced by a different one only with the evidence autocorrect needs ("Bring" -> "Being",
  "if" -> "of" happened); one-letter words are left alone; 2–3 letter words left as typed need more (sch, rdy, yo).
* Learned words (not in the dictionary) are never changed by the earlier-word check, also at a sentence start
  ("lowk" -> "look" happened there).
* Earlier words are also checked when a message ends with punctuation or Enter ("I think its fine.").
* Words after an opening quote or bracket are checked; records of deleted words no longer hide the others; the
  previous words used for learning stop at the sentence start.
* A symbol fix waits for more words when two fixes are close ("I.ll get" -> "Ill"; now "I'll").
* An autocorrection that waited for the space ("mo." -> "most.") can still be judged again later.
Known: "he lets us in" stays "let's" when "Let's" begins the sentence (the same-pair guard); the model is small and
some calls stay close.

Run them: `smart/tools/build_native_lm.sh host` (builds `libsmartlm.so` for this computer too), get
`main_en_US.combined` (aosp-dictionaries, wordlists/), then
`SMART_LM_LIB=smart/build-host SMART_LM_MODEL=<model.gguf> SMART_WORDLIST=<main_en_US.combined> ./gradlew
:app:testDebugUnitTest --tests "*SmartScenarioTest"` (report in `app/build/smart-report/`). Add `SMART_BOOK` /
`SMART_SMS` for `CorpusEval`, `SMART_GAPS=1` for `ConfusableGaps`. Without these variables the tests are skipped.

## Edge-case checks, round 2
174 edge cases now (168 pass), 18 on the emulator, corpus at 300 sentences each (book: 97% of confused words and
91% of typos fixed, 2 clean words of 4096 changed, both rare names; SMS: 86% / 74%). Fixed:
* **"But its best is not its best" -> "But it's best…"**: a word with one word after it, checked again later, now
  needs more evidence (`EARLY`) — "its best" is a tie, "its best is not" is clear. Another "its" later in the sentence
  no longer cuts the words the model sees.
* **A symbol at the start of a word ("The .oment", ",ebra")** is fixed like one inside a word. Only a key shown on the
  layout, and only before letters; before a dictionary word the fix must beat reading it as punctuation (",and"
  stays, ".ore" -> "more"); "#tbt", "@mike", "$5", "2nd", ".NET", "...maybe" stay. At a sentence start it gets the capital.
* Symbol fixes have no switch of their own: with "Understand the sentence" off, punctuation doesn't wait for the space and glued
  words are autocorrected as usual.
* **Typed in capitals**: earlier words are fixed when the whole sentence is in capitals (caps lock: "I THINK ITS
  GOING" -> "IT'S"); a word in capitals among normal words (USB, ASAP) stays. The language model reads capitals badly,
  so it gets them in lower case (`CapsFold`), with a capital where a sentence starts.
* **A real word the dictionary lists as a typo of another** ("hum" -> "him", "nut" -> "but", 35 such hints in en_US)
  counts only as a hint (`WHITELIST_FOR_WORD`): "the low hum of the fridge" stays, "I saw hum yesterday" is fixed.
* **The word right before punctuation** is judged with the punctuation: a dictionary word by the earlier-word check
  ("stay oh." stays, "like it to." -> "too."), a misspelling as before.
* **A word the model had no time for while typing** (slow phone, long word, model still loading) is judged at the space.
* **Switches mean off**: with "Understand the sentence" off the model is unloaded at once (214 -> 62 MB on the
  emulator) and nothing calls it. With "Fix earlier words" off
  only the word just finished is looked at, and only for symbols. A pending check is dropped when a switch changes.
Known misses (the model does not want them): "the dog lost its ball and its sad"; "give me a mo." -> "most."; and with
the test word list "I am going hom." (the real decoder ranks "home" higher).

"its" -> "it's" (2026-12-29): needs 0.5 nats instead of 1.5 (`ContextReviser.itsMargin`; the other direction and the other
pairs still 1.5), and the first word of a sentence typed in lower case is shown to the model with a capital (the text
stays as typed). Measured on 1332 real uses (book, /usr/share/doc, SMS), sentences starting with a capital: missing
apostrophes fixed 258 -> 304 of 321, correct "its" changed 4 -> 10 of 903 (1 of 572 in the book, two of the 10 are
mistakes in the text itself). Lower-case starts: 0% fixed before in book and doc text, now like with a capital. New known
harm: "I said its name twice" -> "it's name" (as close for the model as "I think its up there").
`SmartScenarioTest` must run alone (`--tests '*SmartScenarioTest'` only): the native library loads once per process.

Faster runs on another computer (e.g. one with AVX2): `smart/tools/remote_test.sh <host> SmartScenarioTest
SMART_CASES=...` builds nothing there but `libsmartlm.so` (see the script) and copies the test classes over. On the
emulator, `E2E_KEY_DELAY=0.6` types slower when the host has no AVX2 (otherwise the model falls behind and the
decoder decides alone). Force-stopping the keyboard makes Android switch to another keyboard: run `ime set` again.

## Other 1.0 changes
* Unknown typed words are always shown in the strip so they can be kept or turned into a replacement.
* If the language model is too slow for a word, the normal HeliBoard autocorrect is used for it (instead of none).
* Learned words and corrections are included in Settings → Backup & about.
* The model is unpacked once to `noBackupFilesDir` and loaded in the background.

## Benchmarks of the word being typed (synthetic typos injected into held-out book text and SMS text; real decoder + same LM)
| | original HeliBoard | smart (held-out book) | smart (held-out SMS) |
|---|---|---|---|
| typos fixed | 64% | 79% | 70% |
| typos wrongly "fixed" | 13% | 4% | 6% |
| correct words harmed | 0.5% | 0.1% | 4.6% (slang: u, ur, lol…) |
| their/there-style real-word errors fixed | 0% | 49% | 30% |
| missing-apostrophe (dont→don't) | 100% | 99% | – |
Weights were tuned on separate train splits (`smart/tools/tune2.py`). Real typing is different from synthetic typos —
use the eagerness slider; personal learning adapts to you over time.

## Caveats
* Pixel 8a (arm64) LM latency is **not measured** (only an x86 emulator was available, ~200 ms/query there).
  Settings → Your words & privacy → What the keyboard learned shows the live average/worst. If it feels slow, switch the neural option off.
* Slang/abbreviations in casual text are the weakest area (a kept-typed word is learned after use).
* Upstream fix: `InputTest.kt` had a nullable compile error; fixed.

## Get it on your phone
```
git clone -b smart-autocorrect https://github.com/KelvinCreighton/HeliBoard.git
cd HeliBoard
./install.sh
```
You need: Linux or macOS (macOS is untested; on Windows try WSL), git, curl, a JDK 17 or newer, the Android SDK
(Android Studio, or the command line tools with `ANDROID_HOME` set), about 15 GB of free disk space, and a phone with
USB debugging on. The script installs missing SDK parts, downloads llama.cpp and the model, builds, and installs.
Then enable and select the keyboard on the phone. `./install.sh --build-only` only builds
`app/build/outputs/apk/smart/*.apk`, which you can also copy to the phone and open.

To update: `git pull && ./install.sh`.

**Signing:** by default the APK is signed with your computer's debug key. Updates must be signed with the same key as the
installed copy, so keep building on the same computer, or use your own key: `SMART_KEYSTORE=/path/key.jks`
`SMART_KS_PASS=...` (key alias `smart`). A `../keystore/smart.jks` next to the checkout is picked up automatically.

The sentence model needs a 64-bit device (arm64, or an x86_64 emulator); other devices get the keyboard without it.

## Development
* Tests: `./gradlew :app:testDebugUnitTest --tests "*SmartCorrectTest" --tests "*ContextReviserTest"` (some upstream tests fail).
* Benchmarks: `smart/tools/build_native_lm.sh host` builds `lm_eval`; `run_bench.sh`, `lm_dump.py`, `tune2.py` and
  `revise_eval.py` are in `smart/tools/`. Their data (corpora, dumps, scores) is not in the repository; put it in
  `smart/out/` or point `SMART_OUT` at it.
* Tuned weights are in `Weights` (SmartCorrector.kt).

## Third party
HeliBoard (GPL-3.0), llama.cpp (MIT), SmolLM2-135M by Hugging Face (Apache-2.0), GGUF conversion by QuantFactory.
