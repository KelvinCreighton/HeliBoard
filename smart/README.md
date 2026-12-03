# HeliBoard Smart — a HeliBoard fork with context-aware, self-adapting autocorrect

Fork of HeliBoard (GPL-3.0) in `src/`. The stock decoder still generates candidates; a new layer
(`app/src/main/java/helium314/keyboard/latin/smartcorrect/`) decides which one wins and whether to auto-apply it.

## How it works
Score per candidate (nats): decoder score (relative + absolute) − keyboard-aware edit cost (adjacent keys, transpositions,
doubled letters, apostrophes) + your personal n-grams + correction memory (what you accepted / reverted / picked)
+ dictionary-whitelist bonus + **SmolLM2-135M** (llama.cpp, Q8, on-device, async off the UI thread) log-prob of the word
given the last ~160 characters. The correction is applied only if it beats the typed word by a margin
(small for non-words, larger for valid words, larger still for capitalised names). The settings
(Text correction) have an eagerness slider, a neural on/off switch, a status line (LM latency) and a reset button.
Learning is disabled in incognito mode / when personalised dictionaries are off / in password fields.
Everything is offline; the model is bundled in the APK. Installs beside normal HeliBoard (`helium314.keyboard.smart`).

## Benchmarks (synthetic typos injected into held-out book text and SMS text; real decoder + same LM)
| | original HeliBoard | smart (held-out book) | smart (held-out SMS) |
|---|---|---|---|
| typos fixed | 64% | 79% | 70% |
| typos wrongly "fixed" | 13% | 4% | 6% |
| correct words harmed | 0.5% | 0.1% | 4.6% (slang: u, ur, lol…) |
| their/there-style real-word errors fixed | 0% | 49% | 30% |
| missing-apostrophe (dont→don't) | 100% | 99% | – |
Weights were tuned on separate train splits (`tools/tune2.py`). Real typing is different from synthetic typos —
use the eagerness slider; personal learning adapts to you over time.

## Caveats
* Pixel 8a (arm64) LM latency is **not measured** (only an x86 emulator was available, ~200 ms/query there).
  Settings → Text correction shows the live average/worst. If it feels slow, switch the neural option off.
* Slang/abbreviations in casual text are the weakest area (a kept-typed word is learned after use).
* Upstream fix: `InputTest.kt` had a nullable compile error; fixed.
* The APK is signed with a throwaway key (`keystore/`, not committed). Update only with the same key.

## Build
`tools/build_native_lm.sh` (libsmartlm for arm64/x86_64), put a GGUF at `app/src/main/assets/smartlm/model.gguf`,
`./gradlew :app:assembleSmart`. Benchmarks: `tools/run_bench.sh`, `tools/tune2.py`. Tests: `SmartCorrectTest`.

## Rebuilding from a fresh clone
* llama.cpp pinned at commit ee4671584cbb7da8a281e7ee846c61083fb63f58 (clone it to ../third_party_llama; see tools/build_native_lm.sh).
* Model: SmolLM2-135M base, Q8_0 GGUF (HuggingFaceTB/SmolLM2-135M, converted) -> app/src/main/assets/smartlm/model.gguf (gitignored).
* Signing key: create keystore/smart.jks (see signingConfigs in app/build.gradle.kts); never commit it.
* Tuned weights live in Weights (SmartCorrector.kt); retune with tools/tune2.py after benchmarking.
