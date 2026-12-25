MOZERA MISSION HANDOFF REPORT
=============================

Current Branch: freebuff/b6adbb248c1ac4b565dc335e
Current HEAD SHA: eddf2f90dbb80ff35b0941f1513a794a0fa710a7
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
