# MOZERA v29 — Phase 1 Engineering Audit + Fix Record

Branch: `freebuff/mozera-repairs` (baseline `ac4830a26ab62fd0fc9ae1d9b16d04a23cccc10f`)
Original Arena branch `dev/keyboard-foundation` is untouched.

## Root causes found in the v28 source

### A. Autocorrect typing/space lag
- `LiquidGlassImeService.commitKeyboardText()` ran `correctedWord()` on the IME
  main thread at every word boundary (space/enter/punctuation).
- `correctedWord()` called `PersonalLexiconStore.wordCandidatesNear()` (loaded and
  sorted the lexicon) and `KeyboardDictionary.correctCached()`, which scanned
  every word in the five same-length buckets of the 50k dictionary with
  `normalize()` + edit-distance DP — thousands of DP tables per space press.
  With autocorrect off this path returned early, which is why typing was fast
  only when autocorrect was disabled.
- `updateSmartSuggestionsNow()` ran `SmartSuggestionEngine.suggest()` on the
  main thread every 45 ms. The strip correction pass ran `correctionCandidates`
  over up to 600 candidates with `Regex(...)` created per call.
- `PersonalLexiconStore.learnCompletedToken()` sorted the whole lexicon on the
  main thread on every boundary.

### B. Autocorrect control / undo
- Automatic replacement had no history and no way to revert. A rejected word
  was not remembered, so the keyboard could force the same correction again.

### C. Suggestion tap trailing space
- The chip handler always committed `" "` after any non-clipboard chip. It
  added spaces after emoji and punctuation-ending phrases and could duplicate
  a space that already followed the cursor.

### D / H. Weak phrases and Arabic spelling
- Phrase support was a 3–4 entry map per language. Arabic correction used a
  plain unit-cost edit distance with max 1 for short words, so «اطتر» could
  never reach «أكثر/اكتر» (distance 2 or keyboard-confusion distance).

### E. Clipboard images
- Startup "self-heal" deleted stored image files that `decodeSampledBitmap`
  classified as uniform, which removed real mostly-flat screenshots.
- Picker allowed only one image, no content-based duplicate check, no decode
  probe, and no explicit broken-thumbnail state.
- Screenshot import used the deprecated `MediaStore.DATA` column and stopped
  after the single newest screenshot.

## Changes in v29

| Area | Files |
|---|---|
| Async autocorrect + undo | `LiquidGlassImeService.kt`, `CorrectionHistory.kt` (new), `KeyboardDictionary.kt` |
| Suggestion commit policy | `SuggestionCommitPolicy.kt` (new), `LiquidGlassImeService.kt` |
| Fast dictionary index + cache | `KeyboardDictionary.kt` |
| Weighted Arabic correction | `AutocorrectEngine.kt` |
| Bilingual phrases | `PhraseStore.kt` (new), `SmartSuggestionEngine.kt` |
| Personal names/phrases | `PersonalLexiconPolicy.kt`, `PersonalLexiconStore.kt`, `LiquidGlassImeService.kt` |
| Clipboard images | `ClipboardImagePolicy.kt` (new), `ClipboardPanel.kt`, `MainActivity.kt`, `LiquidGlassImeService.kt`, `AndroidManifest.xml` |
| Language switch animation | `LiquidGlassImeService.kt` |

## Verification performed (this environment)

- `gradle testDebugUnitTest -PmozeraOfflineDictionaries=true`: 159 tests, 0 failures.
- `gradle lintDebug assembleDebug -PmozeraOfflineDictionaries=true`: BUILD SUCCESSFUL.
  Lint report: 0 errors, 51 warnings (pre-existing dependency/accessibility advice).
  APK: `app/build/outputs/apk/debug/app-debug.apk` (73.8 MB), `apksigner verify` OK
  (Android Debug certificate).
- JVM micro-benchmarks (`TypingPipelinePerformanceTest`):
  - weighted correction over 8000 Arabic candidates: ~2.4–5.5 ms per call
    (runs on background executor now, never on the space key).
  - suggestion generation (6 inputs, both languages): ~0.4 ms per call
    (runs on background executor).
  - phrase matching: ~0.3 ms per call.
- NOT VERIFIED ON DEVICE: real key latency, visual animation feel, clipboard
  picker/thumbnail rendering on the user's phone, WhatsApp Enter regression.

## Remaining known issues

- Autocorrect quality on device needs tuning with the user's real dictionary
  asset (the offline build here uses the bundled starter vocabulary).
- Undo restores the typed word but does not re-open a correction popup.
- Translation pipeline (Phase 4) not yet changed beyond prior v28 warm-up.
- Animation is limited to language switch + suggestion press feedback; panel
  and toolbar transitions still use instant view swaps.
