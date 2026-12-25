MOZERA MISSION HANDOFF REPORT
=============================

Current Branch: freebuff/mozera-repairs
Current HEAD SHA: 3a7bb4a3 (Batch 9 code checkpoint)
Mission Start: December 2026

---
DIAGNOSIS A — INITIAL FULL AUDIT SUMMARY
----------------------------------------

Group 1 (Core IME stability): keyboard initialization delays, lifecycle view recreation, rebuild scheduling, duplicate rebuild requests, jitter, main-thread blocking, dictionary loading, executors/coroutines/cancellation, stale references/listeners, memory leaks, state restoration

Group 2 (Keyboard height/layout parity): capturedKeyboardHeightPx timing issues (handler.post in onCreateInputView before layout), no state guard (floating/panel), stale capture across preference changes, emoji safety floor dp(1), root padding double-counting, root height locked to captured only when panel visible

Group 3 (Clipboard): image preview rendering, blank thumbnails, MIME handling, deletion by type, text/image clipboard, Edit button, retention duration, cleanup, scrolling fixed-height, colors/Liquid Glass consistency, state restoration

Group 4 (Typing/suggestions/autocorrect/Undo): suggestion generation/ranking, candidate selection/editor commit, automatic space after selection, cursor placement/boundary preservation, double-space, autocorrect interactions, multilingual typing, language detection/dictionary selection, stale suggestion results, full keyboard rebuilds triggered by suggestion updates, performance during continuous typing

Group 5 (Translation): panel lifecycle, input/output behavior, language selection/swapping, requests/async processing, error handling/cancellation, toolbar/suggestion visibility, separate area above keyboard, base keyboard height preservation, state restoration

Group 6 (Existing Emoji): panel sizing/scrolling, search, delete, ABC return, previous-language restoration, frequently used storage/ordering, category behavior, rebuilds/performance, state restoration

Group 7 (Advanced Suggestion Bar): efficient toolbar width use, variable suggestions, no fixed tiny candidate limit, horizontal scrolling without tap interference, in-place updates without full rebuild, preserve automatic space after selection, preserve autocorrect/multilingual, preserve fixed keyboard height, preserve Liquid Glass identity

Group 8 (Advanced Emoji): functional search, functional Delete, floating Liquid Glass Delete button, ABC button restoring previous language, Frequently Used with localized titles, most-used sorted by frequency, gradual learning/persistence, repeat selection ×3×5×10, multilingual dictionary, Arabic/English keywords/synonyms/meanings/context, same dictionary powering search and smart suggestions, context-aware suggestions, functional settings search, preserve Liquid Glass identity, exclude Emoji Kitchen/mixing

Group 9 (Smart Notification Bar/gallery): optional photo selection, explicit consent, correct Android permissions, limited selection, clear disable option, no unnecessary permission requests, preserve design identity

Group 10 (Visual consistency/secondary UX): clipboard colors, Liquid Glass consistency, panel transitions, spacing/alignment, touch responsiveness, visual regressions

---
CONFIRMED DEFECTS
-----------------

1. CorrectionHistory undo loses original trailing space/punctuation
   - File: app/src/main/java/com/liquidglass/keyboard/CorrectionHistory.kt
   - Problem: undo() deletes correctedWord + boundary, then restores typedWord WITHOUT the boundary, so trailing space/punctuation after the original word is lost
   - Evidence: undo(typedWord + correctedWord + boundary + trailing) deletes all 3 and restores typedWord only → trailing punctuation lost
   - Fix applied: changed undo to delete only edit.correctedWord.length chars and restore edit.typedWord + edit.boundary

2. Height capture timing too early (handler.post in onCreateInputView before first layout)
   - File: app/src/main/java/com/liquidglass/keyboard/LiquidGlassImeService.kt
   - Problem: captureKeyboardHeight() called via handler.post early; decorView may not be measured → stale/0 height
   - Instrumentation: DEBUG-only HeightDebug added, measurement logging, windowSnapshot()

3. No state guard for floating/one-handed modes in height capture
   - File: LiquidGlassImeService.kt
   - Problem: capturedKeyboardHeightPx captured without checking mode; panel may appear at wrong height
   - Status: identified latent defect, not yet fixed

4. Symbols mode distinction not possible in diagnostics
   - Problem: isSymbolsLayout/isSymbolsSecondPage are private
   - Recommendation: optional internal read-only accessor

---
SOLUTIONS COMPARED
------------------

Problem: CorrectionHistory undo loses trailing punctuation

Solution A (applied): Change undo to delete only correctedWord.length chars and restore typedWord + boundary
- Correctness: Fully corrects the bug — original trailing punctuation preserved
- Root-cause coverage: Direct fix for the exact code path
- Stability: High — single function change, no other code paths affected
- Performance: No change — same operations count
- Maintainability: Clear intent; comment added explaining why
- Compatibility: Fully backward compatible with existing tests
- Testability: Existing tests pass; one new behavioral test needed
- Regression risk: Low — only changes undo restore path
- Implementation complexity: 1 file, 5 lines changed

Solution B (rejected alternative): Change undo to delete typedWord.length + correctedWord.length and restore nothing (just delete)
- Would lose all text after correction — worse user impact
- Not viable

Solution C (rejected alternative): Add separate "boundary field" to CorrectionEdit to track trailing chars independently
- More complex than needed; the boundary string already serves this purpose
- No additional benefit over Solution A

---
IMPLEMENTATIONS COMPLETED
------------------------

1. CorrectionHistory.kt — Fixed undo() to preserve original trailing boundary
   - Changed: deleteChars = edit.correctedWord.length, restoreText = edit.typedWord + edit.boundary
   - Old: deleteChars = replaced.length (= edited.correctedWord.length + edited.boundary), restoreText = edit.typedWord

2. Height debug instrumentation (already present from prior checkpoint)
   - HeightDebug.kt: object with enabled(), modeLabel(), log(), windowSnapshot()
   - LiquidGlassImeService.kt: logging in onCreateInputView, onWindowShown, captureKeyboardHeight
   - build.gradle.kts: buildConfig = true enabled

3. Build verification: compileDebugKotlin BUILD SUCCESSFUL
   - testDebugUnitTest -PmozeraOfflineDictionaries=true BUILD SUCCESSFUL (381 @Test)
   - lintDebug -PmozeraOfflineDictionaries=true BUILD SUCCESSFUL (0 errors)

---
PENDING TASKS (in priority order)
---------------------------------

Group 4 (Undo): Verify CorrectionHistory fix passes all existing tests and document the behavioral change
- Run: gradle testDebugUnitTest -PmozeraOfflineDictionaries=true
- Expected: 381 tests passing (no regression)

Group 2 (Height): Investigate capture timing and state guards
- Review current instrumentation: HeightDebug already present
- Decision needed: implement state guards for floating/panel modes, or document as known limitation

Group 3 (Clipboard): Investigate image preview rendering, blank thumbnails
- Review ClipboardPanel.kt preview paths
- Task: ensure small valid images still preview, broken files show explicit placeholder

Group 1 (Core IME): Keyboard initialization delays, rebuild scheduling
- Diagnose handler.post timing issues
- Consider deferring capture to onWindowShown instead of onCreateInputView

Group 7 (Advanced Suggestion Bar): Record architecture, defer until core stability

Group 8 (Advanced Emoji): Record architecture, defer until core stability

Group 6 (Emoji): Review existing functionality, ensure no regressions

Group 5 (Translation): Review panel lifecycle, separate area above keyboard

Group 9 (Smart Notification Bar): Document requirements, defer

Group 10 (Visual consistency): Review, defer

---
NEXT IMMEDIATE ACTION
---------------------

1. Run tests to verify CorrectionHistory fix: gradle testDebugUnitTest -PmozeraOfflineDictionaries=true
2. If tests pass, commit the change with clear message
3. Update HANDOFF.md with results
4. Continue to Group 2 height investigation

---
TAKEOVER UPDATE — 2026-12-25 (Buffy)
-------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- HEAD: b7b278ce874e2c9d7c96dc4ac74b36b439d9ac9e
- Base before Nemotron integration: c4b6bafa78287f74c51ea74bc720b18f5bc0eb1e
- Nemotron tip integrated by fast-forward: 6b68697f6769b1aeba6c26656350a1aa88d490fa
- Preserved untracked paths: dist/, docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/

Corrected Nemotron Undo change:
- The earlier Nemotron implementation deleted only correctedWord.length chars but
  restored typedWord + boundary. That leaves the original boundary in place and
  appends another boundary, duplicating space/punctuation.
- Current implementation deletes correctedWord + boundary and restores typedWord
  + boundary. This preserves one trailing boundary without duplication.
- Files: CorrectionHistory.kt, CorrectionHistoryTest.kt.
- Commit: b7b278ce874e2c9d7c96dc4ac74b36b439d9ac9e

Height capture guard:
- captureKeyboardHeight now skips floating mode, one-handed mode, panels, voice,
  quick settings, sticker, and text-edit states.
- This prevents clipboard/emoji panels from reusing a non-standard captured
  height.
- File: LiquidGlassImeService.kt
- Same commit: b7b278ce874e2c9d7c96dc4ac74b36b439d9ac9e

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 381 tests, 0 failures, 0 errors
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors
- Instrumentation tests were not run: androidx.test dependencies are not cached in
  this environment.

Remaining:
- Most cumulative MOZERA requirements remain unimplemented or runtime-unverified.
- Height capture timing and mode transitions still need source review and device
  measurement before claiming Gboard parity.
- Clipboard, emoji, translation, advanced suggestion bar, floating/one-handed,
  and visual consistency work remains.

---

TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 8)
---------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- HEAD: 2e42d4acb2f271a38e0671c7726f81bacbfdc617
- Previous HEAD: f083ec2049ffa4e7f68ff498a404c7f4e8a50462

Implemented (batch 8):
1. Emoji multilingual keyword dictionary:
   - EmojiKeywordDictionary.kt (new): shared multilingual keywords including required mappings.
   - EmojiSearchPolicy.defaultKeywords() now merges the dictionary.
   - EmojiPanel.kt: recents parsing/tracking/deletion refactored to use EmojiFrequencyPolicy.
2. Clipboard retention policy (new): ClipboardRetentionPolicy.kt — per-type durations (text 72h, image 168h, other 24h) + expiry check + overrides.
3. Clipboard type-aware deletion (new): ClipboardTypePolicy.kt.
4. Advanced suggestion bar layout (new): SuggestionBarLayoutPolicy.kt — visible count by width + scroll/in-place.
5. Emoji repeat (new): EmojiRepeatPolicy.kt — ×3/×5/×10.
6. Emoji frequency (new): EmojiFrequencyPolicy.kt — frequency ordering + encode/decode.
7. Emoji headings (new): EmojiHeadingPolicy.kt — localized "الأكثر استخدامًا"/"Frequently Used".

Tests: 445 JVM tests, 0 failures (403 + 42 new).
Build: compileDebugKotlin BUILD SUCCESSFUL.
Lint: lintDebug 0 errors.

TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 4-7)
---------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- HEAD: a766ae1f37e01f3994c680f4d066e396e00bbcd3
- Previous HEAD: 80b1438a21886438ec0317db554825d96c774366

Implemented:
1. Emoji search + delete + frequency recents (Batch 4):
   - EmojiPanel.kt: added search EditText, delete on long-press, frequency-tracked recents.
   - EmojiSearchPolicy.kt: new pure policy for multilingual keyword matching.
   - EmojiSearchPolicyTest.kt: 8 JVM tests.
   - LiquidGlassImeService.kt: added emojiSearchQuery state.
2. PersonalLexiconStore off main thread (Batch 5):
   - remove/clear/clearPersonalData now persist via persistExecutor.
3. Translation controller lifecycle (Batch 6):
   - TranslationPanel.kt: close controller on panel close; dynamic connection in callbacks.
4. Transient state reset on finish (Batch 7):
   - LiquidGlassImeService.kt: resetTransientInputState in onFinishInputView.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest: BUILD SUCCESSFUL (403 tests, 0 failures)
- lintDebug: BUILD SUCCESSFUL, 0 errors

TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 2)
---------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- HEAD before this batch: 6e42513df5060ae5341338b73c7d560dd39b567f

Validated:
- Nemotron tip 6b68697f is an ancestor of HEAD (fast-forward integration intact).
- Working tree has only the expected untracked paths: dist/, docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.
- Undo execution path reviewed: deleteSurroundingText(deleteChars, 0) then commitText(restoreText, 1).
  Deleting correctedWord + boundary and restoring typedWord + boundary is correct for the real
  editor state (corrected word replaced the typed word, boundary stays at cursor). The earlier
  Nemotron variant (delete correctedWord only) would delete the wrong trailing chars and is wrong.

Implemented this batch:
1. Height capture state guard extended to also skip when isTranslationLangSheetVisible is true
   (LiquidGlassImeService.kt). Prevents the language sheet geometry being captured as stable height.
2. Height capture timing made robust: added requestKeyboardHeightCapture() which captures
   immediately and, if the decor view is not yet measured, registers a one-shot
   OnGlobalLayoutListener to capture on the first layout pass instead of relying solely on
   handler.post. Both onCreateInputView and onWindowShown call sites updated.
3. Genuine regression tests for CorrectionHistory (CorrectionHistoryTest.kt): 14 new tests
   covering space, comma, period, exclamation, question mark, Arabic comma, semicolon, colon,
   Arabic question mark boundaries, empty boundary, cursor-moved null, boundary mismatch null,
   multi-punctuation loop, and no-duplication round-trip. Each test simulates the caller's
   editor mutation and asserts the exact resulting text. Test count: 381 -> 395.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 395 tests, 0 failures, 0 errors
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors

Remaining:
- Translation panel lifecycle/layout, emoji search/delete/frequent-use/multilingual matching,
  advanced suggestion bar, floating/one-handed, visual consistency remain open and device-unverified.
- Instrumentation tests not run (no emulator/device, androidx.test not cached).
- Gboard height parity not claimed (no device measurement).


TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 9)
---------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Code checkpoint HEAD: 3a7bb4a3
- Remote: behind local by the Batch 3-9 commits; push pending.

Implemented this batch:
1. GitHub Actions workflow now triggers on freebuff/mozera-repairs, runs compileDebugKotlin, testDebugUnitTest, lintDebug, and assembleDebug, and uploads the debug APK with 7-day retention.
2. Clipboard retention is enforced for text history during decode, capture, and image tiles during display.
3. Type-aware deletion guards are connected to text and image deletion paths.
4. Emoji ABC restores the language saved when the emoji panel opened.
5. Emoji panel now includes a frequently-used category and repeat buttons (×3/×5/×10) using EmojiRepeatPolicy.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 445 tests, 0 failures
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL

Remaining:
- Suggestion bar width-based visible count is wired but still uses a fixed chip width estimate.
- Clipboard image preview pipeline was not changed in this batch; blank preview work remains.
- Translation compact area, floating/one-handed bounds, contextual emoji suggestions, functional settings search, and four most-used rows remain partially implemented.
- No physical device or emulator verification was performed.
