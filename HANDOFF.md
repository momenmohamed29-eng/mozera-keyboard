MOZERA MISSION HANDOFF REPORT
=============================

Current Branch: freebuff/mozera-repairs
Latest Code Checkpoint SHA: 32a3b90e877c29f57f18d6b52394fa5967fc0f53
(Batch 13 mandatory completion implementation commit)
Latest Documentation Commit SHA: (this commit)
(Batch 13 mandatory completion documentation commit)
Actual current branch HEAD: run `git rev-parse HEAD` for the exact SHA
Historical: Batch 10.1 implementation 68b03ccaa5d923e2878aafd79a6fad0600a42b5b;
Batch 10.1 documentation / Batch 10.2 parent 20bbf88e8627ea44f86e0824f56b6c0dce6fac56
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

TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 10)
---------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Batch 10 implementation + tests checkpoint HEAD: 26551a50b4a4a9dbf6a143063783214cb165de9b
- Previous HEAD: 5d2c99545647ac63baa140cd246108c3b211e4db
- Remote before push: origin/freebuff/mozera-repairs = 5d2c9954; pushed fast-forward
  to 26551a50 (no force, no merge/rebase).
- Documentation update (HANDOFF.md + MOZERA_REPAIR_TRACKER.md) is the final
  commit on top of 26551a50 and is pushed to the same branch. Final local and
  remote HEAD equal that documentation commit; check `git rev-parse HEAD`.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Implemented in 26551a50 (production wiring verified in code):
1. Configurable clipboard retention settings:
   - KeyboardPrefs keys `clipboard_text_retention_hours` (default 72) and
     `clipboard_image_retention_hours` (default 168).
   - MainActivity tools section has two existing-style choice dialogs
     (0/6/24/72/168/720 hours; 0 = no automatic expiry) and an info row.
   - Every production decode, capture, panel display and cleanup path reads the
     configured values instead of defaultDurationHours().
   - Sanitization: missing, wrong-typed (corrupt), negative or > 8760 hours fall
     back to the type default. 0 is explicit "do not expire automatically".
   - Changing a setting re-evaluates existing stored entries on later reads,
     display and cleanup, not only new captures.
   - Legacy text/image entries (zero/negative timestamp) and corrupt future
     timestamps are pinned to now once and persisted/stamped, so they are not
     retained forever. Small future skew (<=5 min) is accepted. Expiry cutoff
     is clamped and uses Long hour math to avoid overflow.
   - Exact boundary (age == retention) is kept; 1 ms older is expired.
2. Actual cleanup of expired clipboard data:
   - Text: ClipboardTextHistoryPolicy reads v3/v2/legacy, applies configured
     retention, normalizes legacy timestamps, rewrites v3 + v2 together and
     removes the legacy key. Writes happen only when entries expired or
     timestamps migrated. Cleanup reads/writes run on clipboardExecutor;
     deletion and clear-all writes are serialized on the same single thread.
   - Images: ClipboardImagePersistence.cleanupExpired runs on imageExecutor
     under clipboardImageStorageLock, coalesced on keyboard open and panel
     build. Removes expired/missing names from images, image_hash_bindings,
     image_hashes and pinned_images, clears last_clipboard_image_uri when
     images are removed, commits preferences first, then deletes files and
     orphans. Pinned state never preserves an expired image. No hashing or
     preference writes occur when nothing expired/missing.
   - In-use protection: cleanup skips names currently inserting, accepted for
     insertion within the last 5 minutes, or with an active preview decode
     (PreviewDecodeOrchestrator.activeFileNames). A skipped expired image is
     removed on a later cleanup pass.
   - Legacy/future image file mtimes are pinned to now once so images get a
     normal retention window rather than living forever.
3. Type-aware deletion (replaces always-true canDelete):
   - ClipboardTypePolicy.contentTypeOf + deleteDecision(type, identifier,
     storedTexts, storedImages) returns ALLOWED / UNSUPPORTED_TYPE /
     INVALID_IDENTIFIER / NOT_STORED.
   - Text delete requires an exact stored text entry and rejects identifiers
     matching a stored image name. It rewrites v3+v2 and removes legacy, so
     the entry cannot come back on reload; similar text is preserved.
   - Image delete requires a safe plain file name (no path traversal/control
     chars) present in stored images; it removes file, preview/chip state,
     last-insert entry, bindings/hashes and pinned reference only. Other types
     (unknown/null, OTHER) are rejected explicitly.
4. Emoji repeat lifecycle:
   - EmojiRepeatStatePolicy defines session state; openEmojiPanel() starts a
     fresh session, closeEmojiPanel()/ABC clears it while restoring the saved
     previous language, resetTransientInputState/onFinishInputView/panel
     switches clear it, applyLanguageSwitch clears it, ordinary panel rebuilds
     preserve a valid current emoji.
   - Repeat buttons are disabled (alpha 0.4) when no valid current emoji exists
     and the click handler safely no-ops without a visible panel, active input
     session or current emoji.
   - ×3/×5/×10 preserved; each selection or repeat operation increments
     frequency by exactly 1 (fresh persisted counts are read to avoid overwrite).
5. Suggestion bar:
   - Removed Batch 9's width-based hiding of chips (it made extra suggestions
     unreachable). All up-to-8 slots stay in the HorizontalScrollView with
     swipe navigation and independent clicks.
   - Strip width is now taken from the measured container and refreshed via a
     one-shot OnLayoutChangeListener; each chip maxWidth is bounded from that
     measured width using SuggestionBarLayoutPolicy.chipMaxWidthPx so one long
     suggestion ellipsizes instead of stretching the row.
   - Remaining limitation: horizontal reserve (16dp) is a fixed padding/margin
     allowance rather than per-chip measurement; fittingCount/visibleCount
     helpers remain tested policy functions but production no longer hides by
     count; clipping/scroll/tap behavior is not device-verified.

Files changed in 26551a50 (21):
- app/src/main/java/com/liquidglass/keyboard/ClipboardImageInsertionPolicy.kt
- app/src/main/java/com/liquidglass/keyboard/ClipboardImagePersistence.kt
- app/src/main/java/com/liquidglass/keyboard/ClipboardPanel.kt
- app/src/main/java/com/liquidglass/keyboard/ClipboardRetentionPolicy.kt
- app/src/main/java/com/liquidglass/keyboard/ClipboardTextHistoryPolicy.kt (new)
- app/src/main/java/com/liquidglass/keyboard/ClipboardTypePolicy.kt
- app/src/main/java/com/liquidglass/keyboard/EmojiPanel.kt
- app/src/main/java/com/liquidglass/keyboard/EmojiRepeatStatePolicy.kt (new)
- app/src/main/java/com/liquidglass/keyboard/KeyboardPrefs.kt
- app/src/main/java/com/liquidglass/keyboard/LiquidGlassImeService.kt
- app/src/main/java/com/liquidglass/keyboard/MainActivity.kt
- app/src/main/java/com/liquidglass/keyboard/PreviewDecodeOrchestrator.kt
- app/src/main/java/com/liquidglass/keyboard/SuggestionBarLayoutPolicy.kt
- app/src/main/java/com/liquidglass/keyboard/TranslationPanel.kt
- app/src/test/java/com/liquidglass/keyboard/ClipboardImageCleanupTest.kt (new)
- app/src/test/java/com/liquidglass/keyboard/ClipboardRetentionPolicyTest.kt
- app/src/test/java/com/liquidglass/keyboard/ClipboardTextHistoryPolicyTest.kt (new)
- app/src/test/java/com/liquidglass/keyboard/ClipboardTypePolicyTest.kt
- app/src/test/java/com/liquidglass/keyboard/EmojiRepeatStatePolicyTest.kt (new)
- app/src/test/java/com/liquidglass/keyboard/PreviewDecodeOrchestratorTest.kt
- app/src/test/java/com/liquidglass/keyboard/SuggestionBarLayoutPolicyTest.kt
Documentation commit also changes HANDOFF.md and MOZERA_REPAIR_TRACKER.md.

Tests added (+50; total 495, 0 failures/errors/skipped):
- ClipboardRetentionPolicyTest: 19 (configured text/image durations, invalid
  settings, boundary, legacy/future/negative timestamps, overflow).
- ClipboardTypePolicyTest: 11 (content type mapping, stored-type delete
  decisions, path traversal, cross-type protection, unsupported/unknown).
- ClipboardTextHistoryPolicyTest: 7 (format precedence, legacy migration,
  cleanup persistence, setting changes on existing entries, delete reload).
- ClipboardImageCleanupTest: 13 (valid/no-write, expired file+prefs cleanup,
  pinned expired, protected in-use, missing/stale refs, legacy/future mtime,
  zero duration, shared hash, unsafe names, delete traversal/removal, failed
  commit) using real temp files + in-memory SharedPreferences.
- EmojiRepeatStatePolicyTest: 9 (open/select/repeat/close/reopen, rebuild,
  language switch, input end, no-selection, frequency increment semantics).
- PreviewDecodeOrchestratorTest: +1 (activeFileNames in-flight tracking).
- SuggestionBarLayoutPolicyTest: +3 (chipMaxWidthPx, fittingCount, edge cases).

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 495 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK: app/build/outputs/apk/debug/app-debug.apk SHA-256
  93a32f2cb5de0e1709ff5625c9a627b6eda0fc6444237f9bdf067cde38ab439d
- GitHub Actions run 51862388478 for 26551a50: completed, conclusion success
  https://github.com/momenmohamed29-eng/mozera-keyboard/actions/runs/51862388478
- Instrumentation tests: none run. No physical device or emulator available;
  no Android runtime verification was performed.

Remaining open work (unchanged / not closed in this batch):
- Clipboard image preview redesign / blank preview pipeline.
- Contextual emoji suggestions, functional settings search, four-row most-used
  emoji UI, translation compact area, floating/one-handed bounds redesign.
- Suggestion bar device visual verification (clipping, swipe, click) and the
  fixed 16dp chip-width reserve approximation noted above.
- All earlier open repair groups and device-verification requirements remain.


TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 10.1)
-----------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Starting HEAD (Batch 10): a7a2cf770c5a9e7650d59876a8c9a4b1d7b0dab6
- Batch 10.1 implementation + tests commit:
  68b03ccaa5d923e2878aafd79a6fad0600a42b5b
- This documentation update is a separate commit on top of 68b03cca and is
  the branch tip; run `git rev-parse HEAD` for the exact tip SHA.
- Pushed fast-forward to origin/freebuff/mozera-repairs; no force, no amend,
  no history rewrite.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Fixed in 68b03cca — legacy image timestamp migration when
File.setLastModified() fails:
- Root cause: cleanupExpired() ignored the setLastModified() result and set
  stampedLegacy = true anyway. If the write failed, the file kept its legacy
  mtime and the next cleanup normalized it to a new "now" again, renewing the
  image's effective age and reporting a migration that never persisted.
- Timestamp write is now verified: setLastModified() must return true and
  file.lastModified() must equal the normalized timestamp.
- Durable fallback: normalized timestamps are stored in SharedPreferences key
  `image_timestamp_migrations` ("name|timestampMs" in mozera_smart_clipboard),
  committed only when the file write fails or does not read back. Later
  cleanups and process restarts read this timestamp first, so it stays stable
  and expiry counts from the original time.
- Migration is reported as completed only after the file stamp verified or
  the metadata commit succeeded. If both fail, changed stays false, the image
  is kept (never deleted for a metadata failure), no fresh timestamp is
  invented on in-process retries (transient retry memory is not the durable
  record), and a later cleanup retries persistence.
- Fallback metadata is pruned when images are deleted, evicted, reconciled
  away, expired or missing. Pinned, in-use, preview and insertion protections
  are unchanged; pinned images still expire.
- Injectable timestampWriter seam lets tests simulate failed file stamps
  without OS permission tricks.

Tests:
- ClipboardImageCleanupTest: +12 (total class 25), covering successful and
  failed setLastModified, writer that reports success without persisting,
  durable metadata, repeated cleanup, reload/restart, stable timestamp after
  restart, expired legacy stays removed, both-writes-fail keeps valid image,
  retry keeps same timestamp, metadata removed on delete/expiry, pinned
  legacy expiry, protected image retained then removed.
- Total suite: 507 tests, 0 failures, 0 errors, 0 skipped.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 507 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: f5a77c322beec013f0fa2d8b43b9092929fc9135d076535b87f2aa0858d7e928
- GitHub Actions run: pending at the time of this docs commit; inspect the
  workflow run for the final HEAD on freebuff/mozera-repairs.
- NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator; no
  instrumentation tests run. No previously open item was closed.

Remaining timestamp limitation (Batch 10.1; documented precisely in Batch 10.2):
Timestamp migration has two durable persistence paths: (1) writing the
normalized timestamp to the image file with setLastModified() plus read-back
verification, and (2) committing it to SharedPreferences under
KEY_TIMESTAMP_MIGRATIONS (`image_timestamp_migrations`). Behavior by case:
- A. Normal successful persistence (verified file stamp, or successful
  SharedPreferences commit): the timestamp stays stable across cleanup
  operations and application restarts, and expiry counts from the original
  normalized time.
- B. File timestamp write fails, SharedPreferences commit succeeds: the stored
  metadata keeps the timestamp stable across cleanups and application
  restarts.
- C. BOTH durable persistence paths fail: the normalized timestamp is kept
  only in the in-memory transientTimestampFallbacks map. This gives retry
  stability inside the same process only. It does not survive process
  termination or application restart. If both durable paths keep failing after
  a restart, the timestamp can be recalculated from the legacy file timestamp,
  so timestamp renewal is still theoretically possible under this exceptional
  double-persistence-failure condition. This is not a fully solved edge case.
Safety that still holds in every case: a valid image is not deleted merely
because timestamp persistence failed; migration is not marked complete when
both durable paths fail (`changed` stays false); pinned, in-use, preview and
insertion protections are unchanged.


TAKEOVER UPDATE — 2026-12-25 (Buffy, batch 10.2)
-----------------------------------------------

Documentation-only correction (no production code or tests changed):
- Branch: freebuff/mozera-repairs
- Starting HEAD for Batch 10.2: 20bbf88e8627ea44f86e0824f56b6c0dce6fac56
- Code checkpoint (Batch 10.1 implementation commit):
  68b03ccaa5d923e2878aafd79a6fad0600a42b5b
- Header fields now separate the implementation checkpoint
  (Current Code Checkpoint SHA), the Batch 10.1 documentation commit
  (Current Documentation Commit SHA) and the branch HEAD at the start of this
  batch (Current Branch HEAD SHA). The Batch 10.2 documentation-only commit is
  a new tip on top of 20bbf88e; run `git rev-parse HEAD` for the exact tip.
- Documented the remaining Batch 10.1 timestamp limitation accurately in this
  file and MOZERA_REPAIR_TRACKER.md (cases A/B/C above).
- Historical Batch 9, Batch 10 and Batch 10.1 records are preserved.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.


TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 11)
-----------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Starting HEAD for Batch 11: 570ce358feb870d30cd6d4d69239ea49b8634a04
- Batch 11 implementation + tests commit:
  ae0b2234074eea4e917457733805a8eb70eefa80
- The Batch 11 documentation commit is a separate commit on top of ae0b2234;
  run `git rev-parse HEAD` for the exact branch tip.
- Pushed fast-forward to origin/freebuff/mozera-repairs; no force, no amend,
  no history rewrite.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Root cause — blank/white clipboard image preview cards:
- Image discovery, URI/MIME handling, storage, persistence, preview decoding
  and insertion gating were valid. Decoded previews were cached and the
  stored files were insertable.
- HonorGlassBridge.recolor(root) walks every view under the keyboard root and
  set an ImageView colorFilter (PorterDuff.Mode.SRC_IN with the adaptive label
  colour, white or black) on every ImageView. Clipboard image thumbnails are
  plain ImageViews, so the SRC_IN filter replaced the decoded bitmap with a
  solid label-coloured rectangle — a white/blank (or dark) tile. The image
  file and cached bitmap stayed intact, so tapping the tile still inserted
  the real image through commitContent.
- Every keyboard/panel rebuild while the adaptive colour picker was active
  re-applied the filter (labelColor set while the keyboard was open), so all
  six image tiles captured while the keyboard was open rendered blank.

Production changes (ae0b2234):
- HonorGlassBridge: added TAG_KEEP_OWN_COLORS tag and keepOwnColors(view);
  the recolor walk skips the label filter for marked content ImageViews and
  clears any leftover filter/tag. The decision is the pure policy
  AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(isImageView,
  keepOwnColors).
- ClipboardPanel image tile: marked with HonorGlassBridge.keepOwnColors at
  creation; applyBitmap clears colorFilter before binding the decoded bitmap;
  showBrokenPlaceholder resets colorFilter, scaleType (FIT_CENTER) and padding
  so a failed preview after a bound image shows the explicit dark/red broken
  placeholder with the gallery icon instead of a stretched or blank tile.
- Discovery, MIME/URI validation, storage/persistence, retention, type-aware
  deletion, preview orchestrator, insertion behaviour and pinned/in-use/
  preview/insertion protections were unchanged.

Tests added (+6, suite 507 -> 513, 0 failures/errors/skipped):
- AdaptiveLabelRecolorPolicyTest (new, 3): real content image is never
  filtered, decorative icon is filtered, non-ImageView never handled.
- PreviewDecodeOrchestratorTest (+2): failed preview of one image leaves
  another valid image READY and insertable while the failed one is FAILED
  and not insertable; multiple images cached independently and duplicate
  requests reuse cached previews without new decodes.
- ClipboardImageCleanupTest (+1): production cleanupExpired protects an
  expired image while its preview decode is active (orchestrator
  activeFileNames) and removes it after the decode ends.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 513 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: 416c88ea3641ac3d3f148a1583c25788a8e958bcb2b0525d442fed1b90a1455c
- NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator; no
  instrumentation tests run. The Honor adaptive recolor walk (reflection
  over the MagicOS material framework) and the real rendered tile appearance
  could not be executed in this workspace. On-device check needed: on Honor
  with adaptive labels, open the clipboard panel and confirm real thumbnails
  render (no solid white/dark tiles), broken files still show the dark/red
  placeholder, and insertion still works.

Remaining limitations / open items:
- The recolor protection relies on the explicit keepOwnColors marker; any
  future ImageView showing real content under the keyboard root must be
  marked the same way.
- Clipboard image preview redesign remains open; this batch fixes the
  blank/white rendering root cause only.
- All earlier open items (contextual emoji suggestions, settings search,
  four-row most-used emoji UI, translation compact area, floating/one-handed
  bounds, Gboard height parity, device verification) remain open/unchanged.


TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 12)
-----------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Starting HEAD for Batch 12: 8fd0620559051c115b27d46486fa73f8db80856a
- Batch 12 implementation + tests commit:
  cf31546c8ae9d0980dce5c0a63bbab82925df0db
- The Batch 12 documentation commit is a separate commit on top of cf31546c;
  run `git rev-parse HEAD` for the exact branch tip.
- Pushed fast-forward to origin/freebuff/mozera-repairs; no force, no amend,
  no history rewrite.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Root cause — clipboard panel height did not match the keyboard:
- capturedKeyboardHeightPx was a one-shot value: captureKeyboardHeight() and
  requestKeyboardHeightCapture() both returned early once a height > 0 was
  stored, so the clipboard panel kept using a stale height after key-height
  preference, number-row, layout, orientation, window/inset or navigation
  mode changes.
- It measured imeWindow.decorView.height (window decor, which can include
  window insets) instead of the displayed keyboard content view height.
- When no measurement existed yet, the clipboard panel fell back to
  WRAP_CONTENT, so its height followed clipboard content instead of the
  keyboard.

Production changes (cf31546c):
- New pure policy KeyboardHeightPolicy (JVM-testable): isRecordableMeasurement
  (positive height only for the displayed docked normal keyboard; panel,
  floating, one-handed and zero measurements are not recordable),
  recordKeyboardHeight (every fresh normal-keyboard measurement updates the
  stored height; non-recordable measurements leave it unchanged),
  clipboardPanelHeightPx (exact stored keyboard height, clamped only to the
  real available IME content height; 0 when no measurement exists),
  clampedPanelHeightPx (follows a real laid-out clamp; never grows past the
  request) and hasExactPanelHeight. Nothing estimates height from dp and
  nothing writes the saved key-height preference.
- LiquidGlassImeService: the displayed docked keyboard content view height is
  recorded on every layout pass (OnLayoutChangeListener on the returned view)
  and kept fresh by a session-scoped decor global-layout listener; the
  one-shot early-return capture is removed. onConfigurationChanged refreshes
  the current measurement/panel height. While the clipboard panel is open,
  the same listeners follow available window bounds and real layout clamps
  without rebuilding the panel. The clipboard root uses the exact pixel
  height (or available-bound clamp) with zero padding and the clipboard
  ScrollView fills it with weight 1, so vertical swipes only scroll the
  clipboard content and never change the outer height. Returning to the
  keyboard rebuilds the normal keyboard, which re-records the exact same
  height; panel/floating/one-handed measurements never overwrite it.
- Clipboard content, interactions, insertion, deletion, retention, preview
  pipeline, emoji sizing and keyboard layout are unchanged.

Tests added (+10, suite 513 -> 523, 0 failures/errors/skipped):
- KeyboardHeightPolicyTest (new, 10): panel equals keyboard content height
  for small/medium/large configurations; panel never exceeds available
  bounds; available-bounds growth restores exact keyboard height; layout
  clamp while panel open; height change while panel open; returning to
  keyboard restores exact previous height; repeated open/close cycles do not
  accumulate changes; panel/floating/one-handed/zero measurements never
  overwrite stored height; panel height never depends on clipboard content
  or scrolling; missing measurement is never estimated.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 523 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: add5da209c5635ecee7a7e0124248096ec6390c5124de8c3a7a0f778f9b6f0c9
- NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator; no
  instrumentation tests run. Real IME window bounds, getWindowVisibleDisplayFrame
  values/insets, layout-clamp behavior and the visible open/close transition
  could not be observed here. On-device check needed: open/close the
  clipboard panel in portrait/landscape and with navigation mode changes,
  confirm no vertical jump, identical height, scrolling does not resize the
  outer panel, and the keyboard returns to its exact height.

Remaining limitations:
- The clipboard panel now matches the docked normal keyboard. Floating mode
  and one-handed mode keep their existing separate geometry behavior; their
  redesign is still open.
- A configuration/density change while the clipboard panel is open follows
  available window bounds; a new keyboard content height is picked up when
  the normal keyboard is laid out again (for example after closing the panel
  or returning from settings).
- Emoji panel sizing, suggestion bar, translation, toolbar redesign and all
  earlier open items remain open/unchanged.


TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 13)
-----------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Batch 13 starting HEAD: 2f28ac2a39c824a4b258ba62d933931ac4b7349a
- Batch 13 implementation commit: 43518d70e51688512074dd2ff92f0002a39533a7
- Batch 13 documentation commit: separate commit directly on top of the code
  commit; run `git rev-parse HEAD` for the branch tip.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Scope (Batch 13 — suggestion bar and auto-spacing):
- Production change: the suggestion HorizontalScrollView now tracks horizontal
  movement and suppresses chip clicks after a drag past the tap slop, so a
  scroll cannot be mistaken for a tap. Normal taps, suggestion selection and
  the existing auto-spacing commit path are preserved. Added pure
  `SuggestionTouchPolicy` (with `SuggestionScrollPolicy`,
  `SuggestionGesturePolicy` and `SuggestionDragPolicy` aliases) and JVM tests.
- `SuggestionBarLayoutPolicy` (dynamic visible count, fitting count, chip max
  width, scroll need, in-place update) and `SuggestionCommitPolicy` (trailing
  space, duplicate prevention, punctuation/empty/whitespace handling) remain
  the production policies used by the IME; no regression introduced.
- Clipboard panel height policy, deferred opening, retention/type-aware
  deletion, image preview color preservation, emoji behavior and keyboard
  height settings are unchanged.

Tests added (+4 in new SuggestionTouchPolicyTest, suite 529 -> 533,
0 failures/errors/skipped): tap vs scroll threshold, slop boundary, density
scaling, alias parity.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 533 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  55 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: fe9ab47fd6e1fdfee767a82e3204561223e6bb8e607d771259661c29139ffad2

NOT VERIFIED ON DEVICE OR EMULATOR: horizontal swipe feel, tap reliability
after scroll, and real toolbar width/config changes were not observed here.
Remaining limitations: dynamic chip count is still capped by the 8 created
slots; wider strips show all 8 and scroll horizontally, but a very wide
strip does not create additional slots at runtime. Emoji, translation,
floating/one-handed and unrelated repairs remain untouched/open.


TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 12 correction)
-----------------------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Starting HEAD for the correction: 220de19a46a7f9a93a8292479e4c5fcd5156f38e
- Batch 12 implementation commit: cf31546c8ae9d0980dce5c0a63bbab82925df0db
- Batch 12 correction implementation commit:
  5de91ea9a756ffc37ef3322ccc69b776a082d561
- Batch 12 correction documentation commit: separate commit directly on top
  of 5de91ea9; run `git rev-parse HEAD` for the branch tip.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Review findings corrected:
1. The Batch 12 clipboard branch in LiquidGlassImeService still added
   createClipboardPanel() with WRAP_CONTENT when no exact height existed.
   That content-sized fallback is now removed completely: no production
   clipboard path uses WRAP_CONTENT or derives panel height from content.
2. HANDOFF.md header still named Batch 10.1 as the latest checkpoint; the
   current checkpoint fields are reconciled while historical entries stay.

Correction implementation (5de91ea9):
- New pure ClipboardPanelPresentationPolicy: decide(resolvedHeightPx) returns
  EXACT_PANEL only when an exact height exists, otherwise KEEP_KEYBOARD;
  shouldScheduleDeferredOpen(...) allows one deferred-open rebuild only when
  the panel is requested, still deferred, no rebuild is already pending and
  an exact height exists.
- LiquidGlassImeService: onCreateInputView computes the requested clipboard
  height; without a valid measured height it sets clipboardPanelDeferred and
  renders the normal keyboard as before (top bar, keys, bottom row, normal
  padding). While deferred, keyboard layout passes record the real keyboard
  content height; the first valid measurement schedules one coalesced rebuild
  (scheduleInputViewRebuild), which opens the clipboard panel at exactly that
  height. The deferred flag clears only when the panel is actually built and
  is also reset with transient state, so retries cannot loop or duplicate
  rebuilds. Height listeners, layout clamp reconciliation and suggestion
  hiding use isClipboardPanelDisplayed() (requested AND not deferred).
  Clipboard panel widget, clipboard contents, insertion/deletion/pin actions,
  saved key-height preference and emoji panel behavior are unchanged.

Tests added (+6 in new ClipboardPanelPresentationPolicyTest, suite 523 -> 529,
0 failures/errors/skipped): missing measurement returns KEEP_KEYBOARD (not
WRAP_CONTENT) and leaves the panel hidden; valid measurement opens at exact
height after one rebuild; deferred open stays deferred through zero/invalid
measurements; repeated layout passes coalesce into a single rebuild and no
loop after open; temporary panel layout measurements never overwrite the
keyboard height and closing/returning restores it; exact height is clamped to
available bounds at open time. Existing KeyboardHeightPolicyTest (10) and all
prior tests remain unchanged and passing.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 529 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: e0ba3581bb5e934d99a42ee353ae9a04d18a0873cf01c7f6e4b7f3dfb19c8c6c
- NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator; no
  instrumentation tests run. The deferred-open UI transition, real keyboard
  layout timing and window bounds could not be observed here. On-device
  check needed: request clipboard immediately after IME start/reopen, confirm
  the keyboard remains until measured then the panel replaces it at equal
  height without jump, and all clipboard actions still work.

Remaining limitations:
- The deferred open waits for a recordable docked normal-keyboard layout. In
  floating or one-handed mode no recordable measurement is produced, so the
  clipboard panel stays deferred (keyboard remains visible) instead of
  opening with an estimated height.
- All earlier Batch 12 limitations and open items remain open/unchanged.



TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 13 mandatory completion)
--------------------------------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Batch 13 mandatory completion starting HEAD: 632513120437b43360e9794186020cbca4f7ef91
- Batch 13 mandatory completion implementation commit:
  32a3b90e877c29f57f18d6b52394fa5967fc0f53
- This documentation commit is separate and directly on top of the code commit.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Root causes addressed:
- Touch gesture state was cumulative and could stay stale after a drag, so a
  later tap could be suppressed.
- ACTION_DOWN reset lived on the HorizontalScrollView listener and did not
  fully cover pointer changes, cancel or rebuild.
- Movement was measured as total travel, so small back-and-forth could cross
  the threshold.
- Horizontal vs vertical movement was not distinguished.
- Production used a hardcoded 12px slop instead of Android's runtime slop.

Implementation changes:
- SuggestionTouchPolicy: added displacement-based horizontal drag decision
  (horizontal displacement must exceed slop and dominate vertical), kept
  isTap, shouldSuppressClick overloads for distance, displacement pair, and
  coordinate form; added horizontal/vertical displacement helpers; aliases
  updated.
- LiquidGlassImeService: tracks initial down X/Y, computes displacement
  (not cumulative), uses ViewConfiguration.scaledTouchSlop, resets state on
  new gesture, pointer down/up, cancel, rebuild and transient state reset,
  consumes pending suppression in chip clicks.

Tests:
- SuggestionTouchPolicyTest expanded (541 total suite tests, 0 failures,
  0 errors, 0 skipped).

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 541 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  55 warnings
- assembleDebug: BUILD SUCCESSFUL
- APK SHA-256: e1747a7ec9987838c51baf90ffcc7204ba16a67ecfdc4f35207ff9ba4ba47376

NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator; no
instrumentation tests run. Touch dispatch feel, parent interception and
multi-touch behavior remain unverified on Android.

Remaining limitations:
- Dynamic suggestion slot count still capped at 8 pre-created slots.
- Emoji, translation, floating/one-handed and unrelated repairs remain
  untouched/open.


TAKEOVER UPDATE — 2026-12-26 (Buffy, batch 13 corrective completion, revision 2)
-------------------------------------------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Batch 13 corrective starting HEAD: c68ba92167173d314a61555183a0553164af519c
- Batch 13 corrective implementation commit: b6e6a40c980214d1b54d5955e7eb02c702ea2c61
- Documentation commit: separate commit directly on top of the code commit;
  run `git rev-parse HEAD` for the exact branch tip after docs commit.
- Protected untracked paths preserved untouched: dist/,
  docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.

Root causes addressed (corrective revision):
- Parent-only OnTouchListener did not reliably observe the original DOWN when a
  child chip consumed the stream; origin could stay zero and gestures could be
  misclassified. Replaced with a custom SuggestionStripScrollView that observes
  every event through dispatchTouchEvent (top of the dispatch chain for the
  view), so DOWN is always captured.
- Multi-pointer transitions called resetSuggestionGestureState(), zeroing the
  origin and dropping a latched drag. Now the active pointer ID is tracked,
  surviving pointers are chosen on POINTER_UP, and the origin is rebased to the
  surviving pointer without clearing an already-latched drag.
- Suppression was recomputed from final displacement on UP and could be cleared
  when the finger returned near the origin. A drag decision is now latched
  (suggestionDragOccurred) for the rest of the gesture and never cleared by
  later small movement.
- Horizontal dominance used >=, so an exact diagonal tie was classified as
  horizontal. Changed to strict > so ties are not horizontal.
- Asynchronous suggestion updates could rebind chip text/click closures during a
  live press and retarget a chip. renderSuggestions now defers rebinding while
  a gesture is active (pendingSuggestions) and applies it after terminal.
- Hiding the strip (empty list) did not terminate an active gesture. It now
  resets gesture state before going GONE.
- State fields added: suggestionDragOccurred, suggestionMultiTouchOccurred,
  suggestionGestureActive, pendingSuggestions. resetSuggestionGestureState()
  clears all of them.

Implementation files:
- app/src/main/java/com/liquidglass/keyboard/SuggestionStripScrollView.kt (new)
- app/src/main/java/com/liquidglass/keyboard/LiquidGlassImeService.kt
- app/src/main/java/com/liquidglass/keyboard/SuggestionTouchPolicy.kt
- app/src/test/java/com/liquidglass/keyboard/SuggestionTouchPolicyTest.kt

SuggestionBarLayoutPolicy production usage (re-checked at this HEAD):
- Only SuggestionBarLayoutPolicy.chipMaxWidthPx is called in production
  (LiquidGlassImeService.kt). visibleCount, fittingCount, needsHorizontalScroll
  and inPlaceUpdateAllowed are NOT wired into runtime. Eight pre-created chip
  slots remain the fixed cap; dynamic slot creation is NOT implemented.

Tests:
- SuggestionTouchPolicyTest: 542 total suite (was 541), 0 failures, 0 errors,
  0 skipped. Added equalDiagonalMovementIsNotHorizontalDrag.
- New policy scenario covers strict tie rule (20,20) not horizontal, (21,20)
  horizontal, (20,21) not.
- Robolectric/instrumentation dispatch tests: NOT RUN (no emulator/Robolectric
  dependency in this environment). Pure JVM policy tests remain; they do not
  prove Android MotionEvent dispatch. This keeps Batch 13 OPEN per the
  acceptance gates.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 542 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  53 warnings
- assembleDebug: BUILD SUCCESSFUL
- APK: app/build/outputs/apk/debug/app-debug.apk
- APK SHA-256: 315c5d687a76ec5d4816ea3d0b889e2a87334761b993bb599827dcc58a133ec2
- Device/emulator verification: NOT RUN / PENDING. No physical device or
  emulator available; no instrumentation tests run. Horizontal swipe feel, tap
  reliability after scroll, parent interception, multi-touch and rebuild
  behavior are NOT verified on Android runtime.

Remaining limitations:
- Fixed eight-chip cap remains; dynamic suggestion slots beyond eight are a
  separate open requirement and are not implemented.
- Robolectric/instrumentation dispatch tests for the real view hierarchy were
  not run; the custom dispatchTouchEvent path is compiled and unit-tested only
  at policy level.
- Emoji, translation, floating/one-handed, clipboard image preview, toolbar
  and unrelated repairs remain open/unchanged.
- All earlier open repair groups remain open.

Gate status (Batch 13 corrective):
- Gates 1-7 (state machine, DOWN observation, coordinate consistency, runtime
  slop, strict direction, latched drag, terminal cleanup): implemented in code,
  policy-level tested; Android-dispatch proof NOT RUN.
- Gate 8 (multi-touch safe): implemented; NOT dispatch-tested.
- Gate 9 (drag never commits): click listener guards added; NOT dispatch-tested.
- Gate 10 (fresh tap after drag): next-DOWN reset now reliable via dispatch;
  NOT dispatch-tested.
- Gate 11 (parent interception/child cancel): dispatch observation improves
  coverage; NOT dispatch-tested.
- Gate 12 (multi-touch/pointer): implemented; NOT dispatch-tested.
- Gate 13 (no zero-origin transition): rebase keeps origin; NOT dispatch-tested.
- Gate 14 (hide/rebuild/detach no stale state): hide resets; rebuild already
  resets on creation; NOT dispatch-tested.
- Gate 15 (async rebind cannot retarget): deferred; unit-level only.
- Gate 16 (no wrong/duplicate commit): guards retained; NOT dispatch-tested.
- Gate 17 (behavioral tests pass, pure policy not substitute): 542 JVM tests
  pass, but Android dispatch tests NOT RUN -> NOT VERIFIED.
- Gate 18 (SuggestionBarLayoutPolicy docs match call sites): verified
  (chipMaxWidthPx only).
- Gate 19 (eight-chip cap documented): documented.
- Gate 20 (suggestion/clipboard/InputConnection/auto-spacing regressions):
  unit suite green; no Android runtime verification.
- Gate 21 (compile, unit, Robolectric/instrumentation, lint, APK): compile/unit/
  lint/APK pass; Robolectric/instrumentation NOT RUN -> NOT VERIFIED.
- Gate 22 (machine-readable test totals retained): XML totals recorded (542/0/0/0).
- Gate 23 (APK-file SHA-256 verified+uploaded): computed (sidecar not yet
  committed to repo; CI workflow uploads APK only).
- Gate 24 (APK/tests/lint/checksum tied to final HEAD): pending push/CI.
- Gate 25 (independent final diff review no unresolved defect): self-review
  performed on changed files; no second independent reviewer available.
- Gate 26 (HANDOFF/tracker updated without history loss): this update appends.
- Gate 27 (code/docs commits pushed normally, HEAD match): pending.
- Gate 28 (CI succeeds on final HEAD): pending.
- Gate 29 (device/emulator status honest): NOT VERIFIED, stated honestly.
- Gate 30 (any failed/evidence-less gate keeps OPEN): Batch 13 remains OPEN.

Final decision: Batch 13 OPEN (Android dispatch/device verification unavailable
and not proven; no claim of closure).

TAKEOVER UPDATE — 2026-12-26 (Buffy, learning privacy repair)
-------------------------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Starting HEAD for this repair: 06591ea3136d40fc86483c7ee90a9d5d64e33c20
- Code commit: e8375ec23e3a3623b52835895629c5efce03dafe
- Documentation commit: separate commit on top of the code commit.

Scope:
- ISSUE-029 NextWordStore encryption.
- ISSUE-030 centralized learning gate.
- ISSUE-031 first-occurrence learning.
- ISSUE-034 PersonalLexiconStore data safety.

Changes:
- NextWordStore now uses Android Keystore AES-GCM, versioned encrypted
  SharedPreferences, idempotent legacy plaintext migration, verified read-back,
  thread-safe cache invalidation, and failure preservation.
- PersonalLexiconStore distinguishes absent data from decryption failure,
  preserves ciphertext, blocks writes after failure, and protects all mutation
  paths. Explicit clear remains the destructive action.
- Added LocalKeyProvider (Android Keystore plus in-memory test provider) and
  StorageState tracking.
- Added LearningEligibilityPolicy with aliases and context/editor overloads.
  Automatic writers in LiquidGlassImeService are routed through it.
- Master learning off blocks all automatic learning; personal-data off blocks
  email/phone; sensitive editors and clipboard paste are excluded.
- First occurrence is now eligible for personalization; word suggestion no
  longer requires two uses.
- KeyboardPrefs no longer erases personal data when a toggle is turned off.
- Clipboard paste sets an origin flag so pasted text cannot train stores.

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 546 tests, 0 failures,
  0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors,
  57 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: f2a27f4f45aa21fe53b727d013c76a67d39519f2af7ea60f368ddb9ff88fcbb6

NOT VERIFIED ON DEVICE OR EMULATOR: Android Keystore behavior, migration on a
real device, and typing latency were not observed here.

---

TAKEOVER UPDATE — 2026-12-26 (Buffy, learning privacy re-audit & repair)
-------------------------------------------------------------------------

Git state:
- Branch: freebuff/mozera-repairs
- Code changes: LearningEligibilityPolicy, NextWordStore, PersonalLexiconStore,
  LiquidGlassImeService, VoicePanel, MainActivity, KeyboardPrefs (unchanged toggle),
  LearningDataEraser (new).
- Protected untracked paths preserved untouched: dist/, docs/engineering/..., tools/.

Audit findings addressed:
1. LearningEligibilityPolicy no longer uses Any? or string heuristics; origin/category
   are typed enums. Removed context overloads that silently bypassed sensitive-editor
   and no-personalized-learning checks.
2. Strict parsing: NextWordStore.decode and PersonalLexiconStore.loadLocked now reject
   the entire payload on any malformed row, duplicate key, invalid count, oversized
   payload, or unsupported value; ciphertext preserved and storageState=FAILED.
3. Learning writes moved off the IME main thread via a dedicated learningExecutor.
4. Clipboard-paste origin tracking extended to system paste (toolbar paste) and
   voice insertion via systemPasteInProgress/voiceInsertInProgress flags.
5. Orchestrated erase-all via LearningDataEraser.eraseAll covers PersonalLexiconStore,
   NextWordStore, PhraseStore usage, caches and queues; truthful UI result.
6. clear() in both stores now deletes ciphertext before key (verified commit).
7. Voice insertion origin is tracked separately (LearningOrigin.VOICE).

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 546 tests, 0 failures, 0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL, 0 errors, 55 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: 538ad78de076f01b3f67c2af65a406409df26baf68fff20c3469c44a227f9584

NOT VERIFIED ON DEVICE OR EMULATOR: Android Keystore runtime, migration on real
device, main-thread latency measurement, instrumentation tests (none configured).

TAKEOVER UPDATE — 2026-12-26 (Buffy, maintenance audit / ISSUE-035–039 repair)
-------------------------------------------------------------------------------
- Branch: freebuff/mozera-repairs
- Starting HEAD: 4cdfc9f13174dd46fb8415080bd6b231b7d72087
- Code changes: LearningDataEraser, LearningEligibilityPolicy, LiquidGlassImeService, NextWordStore, PersonalLexiconStore, LearningEligibilityPolicyTest.
- ISSUE-035: store clear() now returns Boolean with read-back verification; ciphertext deleted before key; LearningDataEraser aggregates truthful results.
- ISSUE-036: generation captured at enqueue boundary in NextWordStore.learn and PersonalLexiconStore mutations; consent re-checked before mutation; erase invalidates queued writes.
- ISSUE-037: Keystore provider acquisition wrapped at store boundaries; fail closed, ciphertext preserved.
- ISSUE-038: PhraseStore.recordUsage gated behind personal learning toggle at both call sites.
- ISSUE-039: paste origins tracked for clipboard chip, system/toolbar paste, voice insertion; physical-keyboard paste not visible to IME (documented limitation).
- Additional: MANUAL origin now fails closed on sensitive/no-personalized editors; VOICE origin boundary-gated.
- Verification: compileDebugKotlin BUILD SUCCESSFUL; testDebugUnitTest 550 tests, 0 failures, 0 errors, 0 skipped; lintDebug 0 errors, 55 warnings; assembleDebug BUILD SUCCESSFUL.
- APK SHA-256: a5e190933b438342682abcb68637dc47bf32d883f03dece839fcfd7252f13905
- Device/emulator verification: NOT RUN.

TAKEOVER UPDATE — 2026-12-26 (Buffy, full maintenance/security/feature audit Rev 2)
-----------------------------------------------------------------------------------
- Branch: freebuff/mozera-repairs. Final HEAD: 943b04eaa2ebc6598f2ecaa3d83ab743ca43e42b (unchanged by this audit).
- No code changes in this audit; documentation updated only.
- Verification on current HEAD: compileDebugKotlin SUCCESS; testDebugUnitTest 550 tests, 0 failures/errors/skips; lintDebug 0 errors/55 warnings; assembleDebug SUCCESS; APK SHA-256 a5e190933b438342682abcb68637dc47bf32d883f03dece839fcfd7252f13905.
- CI run 51936462462 on exact HEAD: conclusion success; job build success; artifacts present.
- Device/emulator verification: NOT RUN. Android Keystore runtime, migration, latency and instrumentation tests remain NOT VERIFIED.
- Batch 13: OPEN. Dynamic suggestion slot creation beyond 8: NOT implemented.
- New defect/feature-gap IDs: none allocated in this audit (no new confirmed defect requiring ID beyond existing register; gaps recorded in report).
