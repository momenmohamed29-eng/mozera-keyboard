# MOZERA Repair Tracker

Branch: freebuff/mozera-repairs (current working branch; dev/keyboard-foundation and main are not modified)
Policy: cumulative requirements; an item is closed only after implementation and verification. CI success alone does not prove device behavior.

## Open repair groups

1. [ ] Arabic/English layout correctness — row order, key placement, language mirroring, Backspace spacing and Enter target.
2. [ ] Long-press alternatives — readability, finger tracking, release/cancel behavior and popup positioning on device.
3. [ ] Floating keyboard mode — actual draggable floating IME, not the settings preview.
4. [x] Split and one-handed — one-handed dock (off/right/left) shipped f77dd4e with OneHandModePolicy tests; split half remains device-pending.
5. [x] Live settings preview — full-size preview (real key height) + IME-matching bottom row shipped 6b617d9; device-pending.
6. [ ] Toolbar — icon legibility, touch targets, RTL placement, suggestions and functional actions.
7. [x] Quick tools customization — quick-settings toggle chips (one-hand/haptics/translate/clipboard/voice/settings) shipped f77dd4e; device-pending.
8. [ ] Clipboard Vault — history, pinned items, folders, search, editing, deletion, persistence and image attachment. Search UI/filtering and saved-snippet editing have been added; folders remain open, and both changes still need CI/device verification.
9. [x] Translation composer — manual-only translate button shipped afb44d5; retry preserved; device-pending.
10. [ ] Voice Rambler — permission flow, live partial results, stop/cancel, cursor insertion and Arabic/English accuracy.
11. [~] Typing suggestions — strip UI/clipping/readability/glass fixed in v33 (commit 710f2b3) and Honor glass radius cache fixed in v33 review (pending SHA); prediction quality, candidate ranking, emoji suggestions and sensitive-field behavior still open. Device visual verification pending.
12. [ ] Autocorrect and personal dictionary — correction safety, learning policy, encrypted persistence, management and reset.
13. [ ] Liquid Glass rendering — actual key material, press response, edge/refraction effects, contrast and performance.
14. [~] Settings completeness — Gboard-style rows shipped 6f21c08; glass_blur/reduced_motion wired c1d665c; rebuild polish continues.
15. [ ] Stability and compatibility — lifecycle leaks, crashes, editor types, accessibility, performance and regression coverage.

## Progress notes

Counters do not advance from notes alone; an item closes only when its
implementation and verification rules above are satisfied.

### 2026-12-23 — Group 1 (Arabic/English layout correctness): code + unit tests complete; device verification pending

- Extracted `KeyboardLayoutPolicy` (pure JVM, no Android context): number-row
  orders per requirements §2 (Arabic `0 9 8 7 6 5 4 3 2 1`, Arabic-Indic
  `٠ ٩ … ١`, English `1..0`), symbols-key label, comma label/output pairing,
  space label, Enter action glyphs, Backspace/Enter geometry constants.
- Fixed English-layout label defects: symbols key previously always showed
  `?١٢٣`, and the comma key always displayed `،` while committing `,` on
  English — label and output now agree per language.
- Wired the live IME (`LiquidGlassImeService`) and the settings preview
  (`MainActivity`) to the same policy, removing preview/live drift (the
  preview had its own duplicated digit/label logic).
- Removed the dead duplicate Backspace spacer branch; Backspace gap/weight
  and Enter width/gap are single-source constants used by both languages.
- Added `KeyboardLayoutPolicyTest` (15 tests locking requirements §2 orders,
  label/output agreement, Enter mapping, geometry contracts). Existing
  `KeyboardLanguagesTest` still locks the agreed Arabic physical L→R rows.
- Local verification: `testDebugUnitTest` green (all suites,0 failures);
  `lintDebug`/`assembleDebug` re-run after a metaspace adjustment; CI on
  push is the authoritative build record.
- Device checks still required before closing group1: on-screen row order
  and mirroring, Backspace side/spacing, Enter action in real editors
  (search/send), toolbar RTL microphone placement, symbols/comma labels.

### 2026-12-23 — Group 2 (long-press alternatives): code + unit tests complete; device verification pending

- Audited the full long-press pipeline in `makeGlassKey` /
  `showKeyAlternatives` / `KeyAlternativesPopup`: configurable trigger delay
  (`LongPressDurationPolicy` + system default), touch-slop cancellation
  before trigger, same-finger tracking after trigger (popup is
  non-touchable so the original stream keeps driving it), final-position
  commit on ACTION_UP, clean dismissal on ACTION_CANCEL/second pointer, and
  layout-race handling (`waitForPopupLayout` + pending release).
- Extracted popup placement into `KeyboardLayoutPolicy.popupPosition`
  (window coordinates paired with `PopupWindow.showAtLocation`): horizontal
  centering with in-bounds clamping, above-key placement floored at the
  screen margin, never below parent bounds. Service now calls the policy
  with dp-converted margin/gap — behavior preserved, math now testable.
- Raised alternative cell height to48dp (`POPUP_OPTION_HEIGHT_DP`) for the
  accessibility touch-target minimum; popup viewport (58dp) still fits.
- Added5 popup-placement tests (centering, left/right clamp, top floor,
  parent-bounds ceiling, accessibility targets) — `KeyboardLayoutPolicyTest`
  now20 tests, all green locally.
- CI: runs #1 (copied HEAD) and #2 (group1 commit `ffaac6b`) both green on
  the new repository.
- Device checks still required before closing group2: popup visual
  anchoring on real screens/densities, finger-tracking feel, scroll
  edge-behavior, readability at large font scale, vibration feedback.

###2026-12-23 — Group3 (floating keyboard): real draggable IME window implemented; device verification pending

- Implemented floating mode on the IME's own window (not the settings
  preview): width via `FloatingKeyboardPolicy.windowWidthPx` (78% of screen,
  min dp260, never wider than the screen), gravity `TOP or CENTER_HORIZONTAL`,
  persisted x/y offsets in `KeyboardPrefs` (floating_mode/offset keys).
- Docked system attributes (width/height/gravity/x/y) are captured once
  before any floating mutation, so returning to docked restores the exact
  original window shape.
- Drag grip ("≡") and dock button ("▼") are inserted at the start of the
  toolbar only while floating; dragging updates window attributes live with
  `FloatingKeyboardPolicy.clampOffset` (window always fully on screen,
  dp8 margin) and persists the offset on release; dock resets offset+mode
  and rebuilds the input view.
- Settings: "لوحة عائمة قابلة للتحريك" switch in اللغات والتخطيط notifies the
  IME through the existing `notifyKeyboardSettingsChanged()` broadcast path.
- `FloatingKeyboardPolicyTest` (9 tests): width fraction/min/screen caps,
  drag clamping on all four edges, oversized-window top pin.
- Device checks still required before closing group3: drag feel/latency,
  window relayout on orientation change, typing accuracy while floating,
  behavior across OEM IME window managers, panel interactions (emoji/
  clipboard/translation) inside the narrower window.

## Verification rules

- Unit tests and Android build must pass after code changes.
- Runtime behavior must be tested separately from CI.
- Physical-device-only behavior must remain marked unverified until tested on a device.
- Do not close an item based only on a commit message or successful build.

## User feedback fix (2026-12-23): standard Arabic101 row order
The shipped Arabic rows were stored mirrored (ج ح خ … ص ض) — user feedback
called the arrangement "very bad". Rows restored to the standard
Arabic101/Gboard order, verified against the Arabic101 reference diagram
and a Gboard Arabic screenshot: row1 ض ص ث ق ف غ ع ه خ ح ج, row2
ش س ي ب ل ا ت ن م ك ط, row3 د ظ ز و ة ؤ ر ى ء ذ. KeyboardLanguagesTest
row expectations updated (renamed to MatchesStandardArabic101Order).
The English layout is untouched (not mirrored). Tests: full suite green.

### 2026-12-24 — v29 (branch freebuff/mozera-repairs): user bugs A–H — code + JVM tests; device verification pending

- A (autocorrect lag): root cause was synchronous main-thread dictionary scan
  + lexicon sort at every word boundary and main-thread suggestion ranking.
  Autocorrect now runs after the immediate boundary commit on a background
  executor with state check; dictionary index stores pre-normalized entries,
  exact-match set and correction LRU; suggestions/phrases are computed on a
  background executor.
- B (autocorrect control): CorrectionHistory restores the typed word on
  immediate Backspace, records rejection into the personal lexicon; saved and
  rejected words are never auto-replaced.
- C (trailing space): SuggestionCommitPolicy appends exactly one space, no
  duplicates, no space for clipboard/emoji/terminal punctuation.
- D/H: PhraseStore (120+ Arabic, 120+ English curated phrases, partial-word
  and multi-word matching) and confusion-weighted Arabic correction
  («اطتر» → «أكثر/اكتر»).
- F: multi-word names/phrases learned as one entry, manual multi-word add.
- E: clipboard images — no startup deletion, explicit broken-tile placeholder,
  thumbnail cache, hash dedupe, multi-select Android 13+ photo picker, decode
  probe, new-screenshot batch import with RELATIVE_PATH, allowBackup=false.
- Tests: 159/159 JVM green. NOT VERIFIED ON DEVICE.

### 2026-12-24 — v29 review fixes (branch freebuff/mozera-repairs): clipboard suggestion lifecycle + selective backup — JVM tests; device pending

- Review 1: late async dictionary results now go through `composeStrip()`, so
  the clipboard chip (text or image) still takes the first slot and is never
  hidden by a background suggestion update.
- Review 2: `currentClipboardSuggestion()` is a pure read. Consumption moved
  to verified paste or explicit dismiss (`markClipboardSuggestionConsumed`,
  persisted `consumed_chip_keys`).
- Review 3: clipboard suggestion supports text and image, short preview
  (`ClipboardSuggestionPolicy.previewText`), an explicit X dismiss control,
  disappearance only after verified paste/dismiss, and no re-offer of the same
  consumed content. Still NOT device-verified.
- Review 4: `allowBackup=false` replaced by selective backup rules
  (`res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml`): only
  settings back up; clipboard, snippets, images, lexicon and learned word
  pairs are excluded. Documented in `docs/engineering/BACKUP_POLICY.md`.
- Tests: 169/169 JVM green (new `ClipboardSuggestionPolicyTest`). NOT VERIFIED ON DEVICE.

### 2026-12-24 — v29 second review fixes: backup allowlist, empty-field clipboard chip, image thumbnail chip, cursor-anchored paste verification — JVM tests; device pending

- Backup: `backup_rules.xml` and `data_extraction_rules.xml` now use explicit
  `<include>` allowlist (`liquid_glass_prefs.xml` only, sharedpref). No
  excludes/wildcards; future files excluded by default. Compatibility:
  Auto Backup API 26–30, data-extraction-rules API 31+. Verified by
  `BackupRulesAllowlistTest` (parses XML + manifest). Docs:
  `docs/engineering/BACKUP_POLICY.md`.
- Empty field: `updateSmartSuggestionsNow()` shows the clipboard chip alone
  when `before` is empty; sensitive fields, disabled suggestions and hidden
  panels still hide everything.
- Image chip: real thumbnail decoded on `imageExecutor`, cached in
  `clipboardThumbnailCache`, drawn as a circular 28dp compound drawable with
  label «صورة»; placeholder label until the bitmap arrives.
- Paste verification: `ClipboardPasteVerificationPolicy` compares the exact
  expected text-before-cursor (cursor-anchored); no `contains` check. Editors
  that expose no surrounding text are UNVERIFIABLE (counted as pasted only
  when commit did not throw).
- Tests: 184/184 JVM green. NOT VERIFIED ON DEVICE.

### 2026-12-24 — v29 third review fix: InputConnection Boolean results in chip paste path — JVM tests; device pending

- Chip paste path now records every `deleteSurroundingText()` / `commitText()` Boolean result, stops on `false`, and consumes the clipboard chip only when all executed edits returned true AND cursor verification is not FAILED. `UNVERIFIABLE` (editor hides surrounding text) cannot override a refused edit.
- Pure policy: `ClipboardPasteVerificationPolicy.operationsSucceeded()` + `pasteSucceeded()`; tests added. NOT VERIFIED ON DEVICE.

### 2026-12-24 — v29 final limited review: partial InputConnection failures in clipboard paste path — JVM tests; device pending

- After a failed paste the service only reads the editor and classifies state (`NOTHING_INSERTED` / `PARTIAL_INSERTED` / `FULL_INSERTED` / `UNKNOWN`). Only `NOTHING_INSERTED` allows a retry; other states block the chip key in memory to prevent duplicate re-paste. No compensating delete/re-insert.
- Word suggestion failure skips learning and refreshes the strip from real text. Limits documented in `docs/engineering/CLIPBOARD_PASTE_LIMITS.md`. Tests added. NOT VERIFIED ON DEVICE.

### 2026-12-24 — v29 last review fix: 200-char window suffix comparison + empty-field vs failed-read distinction in insertionState — JVM tests; device pending

- `insertionState()` now takes nullable first read, `beforeWindowFull`, and compares suffixes when the first read hit the 200-char limit (older text may precede the window). Empty field with successful read ("") can be NOTHING_INSERTED; unavailable read (null) is UNKNOWN and blocks retry. Tests added. NOT VERIFIED ON DEVICE.


### 2026-12-24 — v30 master engineering task (branch freebuff/mozera-repairs): Keyboard Core isolation + clipboard/screenshots/long text/timestamps + autocorrect Space + translation timeout/search/recents + Arabic ? + open reset + UI spacing — JVM tests + lint + build; device pending

- Root causes and fixes are documented in `docs/engineering/KEYBOARD_CORE_v30.md`.
- New pure files: `ClipboardTimeFormatter.kt`, `RecentLanguagePolicy.kt`; upgraded `ClipboardHistoryCodec.kt` (v3 entries with timestamps), `KeyboardSymbolLayouts.primaryFor`.
- Android integration: `LiquidGlassImeService.kt`, `ClipboardPanel.kt`, `TranslationPanel.kt`, `LiveTranslationController.kt`, `KeyboardPrefs.kt`, `KeyboardDictionary.kt`.
- New JVM tests: `ClipboardHistoryV3Test`, `RecentLanguagePolicyTest`, `KeyboardSymbolLayoutsTest` (+ long-prompt strip preview test).
- NOT VERIFIED ON DEVICE (Honor 400 Pro not available in the workspace).

### 2026-12-24 — v33 review fix (branch freebuff/mozera-repairs): Honor glass radius cache — JVM tests; device pending

- Root cause: `HonorGlassBridge.applyKeyMaterial()` cached a single material keyed only on the `lifted` state, ignoring `radiusDp`. Materials built for one radius (e.g. 12dp) could be reused for views needing another (e.g. 16dp), so keyboard keys and suggestion chips could receive the wrong corner radius on Honor MagicOS.
- Fix: cache is now keyed by `(radiusDp, lifted)` using `LinkedHashMap`, so each distinct radius gets its own material while identical (radius, lifted) pairs reuse the existing one. The lift-state transition in `onSample()` clears the whole cache (mask colour depends on lift). Material construction still uses the requested `radiusDp` for the shape.
- Pure testable policy added: `KeyMaterialCachePolicy` (`canReuse`, `key`) with 5 JVM tests locking radius + lifted + null-cache behaviour. JVM tests cannot prove Honor MagicOS behaviour.
- Reviewed all `applyKeyMaterial()` call sites (chip 16dp, Enter 14dp, keys 12dp, utility/icon buttons 12dp): cache was the conflict; call-site radii are unchanged this round. Note: these fixed radii do not track the keyboard-style corner radius (`keyCornerRadiusDp`); that is a separate follow-up, not addressed here. `applyBodyMaterial()` has the same single-cache pattern (radiusDp/dark ignored) and is also left for a follow-up to keep this change scoped.
- Build/lint/tests: testDebugUnitTest 232 tests / 0 failures; lintDebug 0 errors; assembleDebug success.
- NOT VERIFIED ON DEVICE (Honor 400 Pro not available in the workspace); clipping/readability/glass/RTL remain open.

### 2026-12-24 — v34 (branch freebuff/mozera-repairs): Honor body-material cache (radiusDp + dark) — JVM tests; device pending

- Root cause: `HonorGlassBridge.applyBodyMaterial()` cached a single material keyed on nothing (any non-null entry reused), ignoring `radiusDp` and `dark`. Materials built for one radius/darkness could be reused for panels/sheets needing another.
- Fix: cache is now `LinkedHashMap<Pair<Int, Boolean>, Any>` keyed by `(radiusDp, dark)`. Each distinct pair gets its own material; identical pairs reuse. Construction still uses the requested `radiusDp` for the shape and `dark` for the tint mask. No design values or call sites changed.
- `applyKeyMaterial()` and its prior fix are untouched.
- Pure testable policy added: `BodyMaterialCachePolicy` (`canReuse`, `key`) with 5 JVM tests locking radius, dark and null-cache behaviour. JVM tests cannot prove Honor MagicOS behaviour.
- Reviewed all `applyBodyMaterial()` call sites (TranslationPanel x2, VoicePanel, QuickSettingsPanel, ClipboardPanel, sheet radius 14, keyboard root radius 28): cache was the conflict; call-site values unchanged this round.
- Build/lint/tests: testDebugUnitTest 237 tests / 0 failures; lintDebug 0 errors; compileDebugSources success; assembleDebug success.
- NOT VERIFIED ON DEVICE (Honor 400 Pro not available in the workspace).

### 2026-12-24 — v35.5 (branch freebuff/mozera-repairs): screenshot import cursor + bounded retention + MIME + dedup — JVM tests; device pending

- Cursor: scan uses snapshot cursor for eligibility so newer success cannot hide older eligible items; retry phase independent.
- Retention: bounded (MAX_FAILED_SET_SIZE=500) without lossy eviction; new pending records skipped when full; persisted via SharedPreferences StringSet.
- Dedup: content-hash dedup always applies even for forceImport; retry cannot duplicate.
- MIME: ClipboardImageMimePolicy exact + wildcard compatibility; applied in unified insert.
- Obsolete policies removed: MAX_FAILED_RETRIES, shouldAbandon, overflowCandidate.
- Tests: 278 JVM tests, 0 failures (+ ClipboardImageMimePolicyTest).

### 2026-12-24 — v35.4 (branch freebuff/mozera-repairs): final clipboard reliability corrections — JVM tests; device pending

- Safe Bitmap validation: null-first, isRecycled before dimensions, exception-safe, dimensions check; white/low-variation preserved. Applied in ClipboardThumbnailDecodePolicy + panel + chip.
- Unified insertion: single shared implementation `insertClipboardImage(File)`; `insertClipboardImage(String)` delegates. Consistent sensitive/api/existence/readability/MIME/editor-support/atomic/cleanup.
- Screenshot retention: no abandon after 3 attempts; no lossy eviction; failed set persisted fully (StringSet); retry independent of cursor; deterministic (ms,id) ordering; budgets preserve pending.
- Tests: 274 JVM tests, 0 failures. Real Bitmap tests require instrumentation/Robolectric (not available) — policy-only tests document this limitation.
- Android integration tests: none performed (no emulator). Physical device: none.

### 2026-12-24 — v35.3 (branch freebuff/mozera-repairs): critical corrections to screenshot retry + thumbnail consistency — JVM tests; device pending

- Screenshot retry: two-phase flow (retry failed items independently, then scan new). Failed entries encoded "ms:id:attempts"; abandoned after 3 attempts; deterministic overflow eviction (most attempts, then smallest ms/id); no random discard; cursor advances only on success; budgets bounded; per-item persist. Tested: 274 JVM tests.
- Thumbnail: chip path revalidates before display; invalid cache entries removed; valid low-variation/white preserved; stale binding guard.
- Insertion audit: sensitive guard in both overloads; atomic ConcurrentSet; commitContent not claimed as consumption.

### 2026-12-24 — v35.2 (branch freebuff/mozera-repairs): complete clipboard reliability production fixes — JVM tests; device pending

- White/blank thumbnails: added ClipboardThumbnailDecodePolicy (valid = non-recycled, positive dimensions); decode results validated before cache/bind in panel and chip; invalid decode shows broken placeholder; valid low-variation (incl. all-white) images preserved; recycled/stale entries evicted; stale tile binding guard strengthened. isUniformBitmap intentionally not used in display path.
- Screenshot cursor: composite (DATE_ADDED, _ID) cursor with DESC sort by both; failed items tracked in screenshot_failed_imports set for retry; cursor advances only on success; budgets enforced; progress persisted per item.
- Insertion audit: added isSensitiveEditor guard to File overload; both overloads use atomic ConcurrentSet.add; MIME via extension; unsupported apps receive failure message; commitContent result not claimed as consumption.
- Tests: 271 JVM tests, 0 failures (new ClipboardThumbnailDecodePolicyTest + updated screenshot policy tests). Android integration/device behavior still unverified.

### 2026-12-24 — v35.1 (branch freebuff/mozera-repairs): close critical gaps from v35 review — JVM tests; device pending

- Task 1 (insertion guard): replaced separate `canStart()` + `add()` with atomic `ConcurrentSet.add()` (Boolean result) in both `insertClipboardImage()` overloads; blank names rejected; finally still releases. Guard only prevents overlapping re-entrant/concurrent inserts of the same file name within one process; it does NOT prove the target app consumed the content (`commitContent` true = accepted request only). Sequential inserts remain allowed.
- Task 2 (thumbnail identity): `ClipboardThumbnailCachePolicy` now accepts an optional content hash to disambiguate metadata collisions; invalidation added on image delete; metadata key retained for app-managed immutable files (no UI-thread hashing).
- Task 3 (screenshot discovery): extracted `ScreenshotImportPolicy` for lifecycle decisions (shouldRun/shouldImport/nextCursor/budgets); import cursor now advances only on successful import so transient failures retry; added a single delayed retry on keyboard open for MediaStore indexing lag. Documented remaining OS/OEM limits (permission, indexing timing, OEM paths, partial photo access) — no background polling or continuous monitoring added.
- Tests: updated `ClipboardImageInsertionPolicyTest`, `ClipboardThumbnailCachePolicyTest`, added `ScreenshotImportPolicyTest`. JVM policy tests only; Android integration tests (ContentResolver/MediaStore) require a device/emulator and are not run here.
- Build/lint/tests: testDebugUnitTest 268 tests / 0 failures; lintDebug 0 errors; compileDebugSources success; assembleDebug success.
- APK: dist/mozera-keyboard-12bc61f7-debug.apk SHA-256 a920c5cc0c44dfd12762cfa105d617ac7d52487ab1a6215998462ac3c3ea6fac; apksigner v2 OK, 1 signer.
- NOT VERIFIED ON DEVICE (Honor 400 Pro not available).

### 2026-12-24 — v35 (branch freebuff/mozera-repairs): clipboard reliability + image insertion guard — JVM tests; device pending

- Root-cause focus: thumbnail cache keyed only by file name could reuse a preview for replaced content; image insertion had no in-flight duplicate guard; lifecycle/panel reset already in place from v30.
- Fix: `ClipboardThumbnailCachePolicy` keys thumbnails by (fileName, sizeBytes, lastModifiedMs); panel and suggestion chip now use it. `ClipboardImageInsertionPolicy` prevents a second commitContent while an image is already inserting; both insert paths wrapped in try/finally to release the guard.
- No change to text clipboard behavior, autocorrect, suggestions, or Honor glass caches.
- Build/lint/tests: testDebugUnitTest 247 tests / 0 failures; lintDebug 0 errors; compileDebugSources success; assembleDebug success.
- NOT VERIFIED ON DEVICE (Honor 400 Pro not available in the workspace).

### 2026-12-24 — v35.6 (branch freebuff/mozera-repairs): focused clipboard reliability corrections — JVM tests; device pending

- Content-hash lifecycle: new `ClipboardImageHashPolicy` stores `image_hash_bindings` ("fileName|size:sha256"), keeps `image_hashes` derived from retained images only, removes a hash only with its last retained reference, recomputes hashes on manual delete and automatic eviction via shared rules, and reconciles stale bindings / orphan files / interrupted temp files. `saveClipboardImage`, manual delete (`deleteClipboardImage`), and `MainActivity.importClipboardImageFromUri` share the same rules under a process lock; state commits before file deletion so interrupted cleanup leaves only orphans. Deleted images can be imported again.
- Screenshot failure queue: `ScreenshotImportPolicy` now pauses discovery when the 500-entry queue is full instead of skipping the failure; cursor never advances past an unrecorded failure (`shouldAdvanceCursor`), pending entries are never evicted, pending order is deterministic (dateAddedMs, id) oldest-first, retry is independent of cursor, sanitized on load (malformed/duplicate entries dropped, highest attempts kept), and per-item state is persisted with `commit()`.
- Actual MIME detection: new `ClipboardImageFormatPolicy` detects PNG/JPEG/GIF/WEBP/BMP/HEIC/HEIF/TIFF from leading content bytes; extensions and resolver metadata are not trusted; `ClipboardImagePolicy.isSupportedImageMime` now accepts only concrete supported formats (image/* and image/tiff rejected). `insertClipboardImage(File)` and both import paths use detected format; `ClipboardImageMimePolicy` accepts exact and image wildcard declarations and rejects malformed declarations.
- Policy cleanup: removed obsolete abandon/overflow docs and unused back-compat helpers from `ScreenshotImportPolicy`.
- Tests: 304 JVM tests, 0 failures (new: `ClipboardImageHashPolicyTest` 7, `ClipboardImageFormatPolicyTest` 9; extended: `ScreenshotImportPolicyTest` 15 (+9), `ClipboardImageMimePolicyTest` 7 (+1), `ClipboardImagePolicyTest` +2 assertions). +26 tests vs v35.5.
- Build: compileDebugSources success; lintDebug 0 errors / 50 warnings; assembleDebug success. APK SHA-256 4f8423ea7a9f6b25d0fbcf4ef90cf113ced141e9374b96726cfe4bb66e27eef3.
- NOT VERIFIED ON DEVICE OR EMULATOR: no Android emulator or physical Honor 400 Pro is available in the workspace. MediaStore query/selection, BitmapFactory decode probe, FileProvider/commitContent, real SharedPreferences commit, and RTL/glass UI behavior remain unverified. `commitContent` true is only synchronous request acceptance, not proof of consumption. CI/GitHub Actions not run from workspace; local builds only.

### 2026-12-24 — v35.6.1 (branch freebuff/mozera-repairs): image integrity validation + hash reconciliation verification — JVM tests; device pending

- Image validation: new `ClipboardImageValidationPolicy` (pure structure validation for PNG chunks with CRC32, JPEG segments plus EOI, GIF trailer, WEBP RIFF size, BMP header size, ISO-BMFF box sizes; decode limit/sample-size rules; release guard). New `validateClipboardImageFile()` in `ClipboardImageStorage.kt` runs size/MIME/supported check, streaming structure check, bounds-only BitmapFactory pass with dimension limits (max 12000 px edge, 50 MP), then a real bounded BitmapFactory decode (inSampleSize targeting 256 px) with the temporary Bitmap recycled in a `withTemporaryDecodedResource` finally block. Wired into `MainActivity.importClipboardImageFromUri()` and `ClipboardPanel.saveClipboardImage()` (background threads only). Unsupported, malformed, truncated, corrupted and oversized images are rejected.
- Hash reconciliation: `reconcileClipboardImages()` now recomputes size + SHA-256 for every retained existing file and never trusts stored bindings; `ClipboardImageHashPolicy.reconcile()` builds bindings only from validated actual hashes, rejects malformed keys, drops missing/unreadable entries, reports orphans, preserves shared hashes while any retained file uses them, and is idempotent. Runs on background storage operations (import/delete), not on keyboard open; `image_hashes` remains derived from retained files only.
- Existing v35.6 behavior preserved: screenshot queue capacity pause, cursor safety, retry ordering, durable commit persistence, content MIME detection/compatibility, dedup, manual delete/eviction consistency, text clipboard and main-thread safety unchanged.
- Tests: 320 JVM tests, 0 failures (new: `ClipboardImageValidationPolicyTest` 9 with real PNG/JPEG byte fixtures; `ClipboardImageHashPolicyTest` 14 (+7): stale binding, wrong size, modified file, missing file, shared hash, idempotency, interrupted cleanup, import after delete). +16 tests vs v35.6.
- Build: compileDebugSources success; lintDebug 0 errors / 50 warnings; assembleDebug success. APK SHA-256 93f0d224862efe7739fd1526f6cb1bfce5d6b6ace68088787af6ce5a471045a7.
- NOT VERIFIED ON DEVICE OR EMULATOR: Android `BitmapFactory` real decode, `Bitmap.recycle()` behavior, MediaStore, FileProvider/commitContent and UI behavior are untested in this workspace; JVM tests cover the pure structure/decode-limit/release-control-flow policy only. CI/GitHub Actions not run from workspace; local builds only.

### 2026-12-24 — v35.6.2 (branch freebuff/mozera-repairs): real filesystem reconciliation tests — JVM tests; device pending

- Added shared production helper `cleanupClipboardOrphans(directory, orphanFiles)` in `ClipboardImageStorage.kt` and wired it into `ClipboardPanel.saveClipboardImage`, `ClipboardPanel.deleteClipboardImage`, and `MainActivity.importClipboardImageFromUri` so orphan cleanup boundary is shared code (no algorithm in tests).
- Added JVM filesystem integration tests `ClipboardImageStorageFilesystemTest` (10 tests) that write real temporary files (real PNG byte fixture and equal-length modified fixtures), compute expected size/SHA-256 independently from file bytes, and call the actual production `reconcileClipboardImages()` and `cleanupClipboardOrphans()`. Covers: correct binding, stale binding repair, modified content with unchanged filename, incorrect stored size, missing file, failed/unreadable file access (directory fixture, privilege-independent; unrelated valid image preserved), shared hashes kept/removed with last reference, repeated idempotency without file changes, interrupted persistence/cleanup boundaries (orphan after commit, vanished file before prefs update, stale binding), and re-import after deletion using production add/dedupe rules. Temporary directories cleaned in `@After`.
- Persistence boundary modeled in test with the same `images` / `image_hash_bindings` / `image_hashes` StringSet keys and production `encodeBindings`/`parseBindings`; Android `SharedPreferences.commit()` callers remain instrumentation-only.
- Existing v35.6/v35.6.1 behavior unchanged: image content/structure validation, bounded decode, limits/recycle, background processing, hash/size consistency, shared hashes, screenshot queue capacity/cursor/retry/persistence, MIME detection, dedup, delete/eviction, URI permissions, text clipboard.
- Tests: 330 JVM tests, 0 failures, 0 errors, 0 skipped. New: `ClipboardImageStorageFilesystemTest` 10. Policy unit tests remain separate (e.g., `ClipboardImageHashPolicyTest` 14, `ClipboardImageValidationPolicyTest` 9). Android instrumentation tests: none (no emulator/device). +10 tests vs v35.6.1.
- Build: compileDebugSources success; lintDebug 0 errors / 50 warnings; assembleDebug success. APK SHA-256 b84b747d24509b6bf1ef7d842d54535eaf3923bd757995815ac44e81a0a295c7.
- NOT VERIFIED ON DEVICE OR EMULATOR: Android `BitmapFactory` decode, `Bitmap.recycle()`, real `SharedPreferences.commit()`, MediaStore, FileProvider/commitContent and UI not run. CI/GitHub Actions not run from workspace; local builds only.

### 2026-12-24 — v35.6.3 (branch freebuff/mozera-repairs): Android SharedPreferences instrumentation tests — compiled; not executed (no emulator/device)

- Gap closed (production seam): extracted production persistence orchestration from `ClipboardPanel.saveClipboardImage`, `ClipboardPanel.deleteClipboardImage`, and `MainActivity.importClipboardImageFromUri` into shared `ClipboardImagePersistence` (`persistReconciled`, `reconcileAndPersist`, `deleteImage`, `storeImageFile`) taking a real `SharedPreferences` instance. Both production callers now use the same code as instrumentation tests. Ordering preserved: reconcile from real files -> commit prefs -> delete evicted/orphans; delete commits prefs before deleting the image file; failed commit removes only the new file and keeps retained files; all functions synchronize on `clipboardImageStorageLock`; callers keep file/copy/decode work on background executors.
- Added `androidTest` dependencies (`androidx.test:runner:1.5.2`, `androidx.test:core:1.5.0`, `androidx.test.ext:junit:1.1.5`, junit) and `testInstrumentationRunner = androidx.test.runner.AndroidJUnitRunner` in `app/build.gradle.kts`.
- Added `app/src/androidTest/.../ClipboardImagePersistenceInstrumentedTest.kt` (12 tests) using real Android `SharedPreferences` (isolated per-test file, real `commit()` in setup) and real temporary directories/files with a real PNG fixture: A correct binding, B stale binding repair, C modified file same name/length, D missing file, E shared hash, F idempotency, G orphan cleanup after crash boundary, H interrupted deletion recovery, I re-import after deletion through production `validateClipboardImageFile` + `clipboardFileDedupeKey` + `storeImageFile` (including DUPLICATE behavior), plus 3 injected commit-failure tests using `FailingCommitPreferences` (delegating wrapper returning false from Editor.commit; NOT a real Android commit failure): store rollback, delete keeps file/prefs, eviction commit failure keeps retained files.
- Instrumentation compile: `compileDebugAndroidTestKotlin` and `assembleDebugAndroidTest` success (`app-debug-androidTest.apk` generated). Instrumentation execution: NOT RUN — no emulator binary, no system images, and `adb devices` lists no device. Android runtime persistence/decode behavior remains unverified.
- JVM tests: 330 tests, 0 failures/errors/skipped (unchanged; policy + JVM filesystem integration tests still pass). Production callers refactored to shared persistence path; no validation/hash/queue/MIME/UI behavior changed.
- Build: compileDebugSources success; lintDebug 0 errors / 50 warnings; assembleDebug success. APK SHA-256 9025b071c71aaa7bf5588c68ea8bcc7700536a73bfbf2d2e9037736b482b36a3.
- Prior open issues preserved: no device/emulator verification for BitmapFactory decode/recycle, MediaStore, FileProvider/commitContent, RTL/glass UI; CI/GitHub Actions not run from workspace; local builds only.

### 2026-12-24 — v36 (branch freebuff/mozera-repairs): screenshot discovery, preview integrity, responsiveness, insertion consistency — JVM tests; Android instrumentation compiled only; device pending

- Screenshot discovery root causes: (1) ascending scan from cursor 0 processed old gallery backlog oldest-first with a 10-import budget, starving new captures; (2) `maybeObserveScreenshots()` returned early whenever the observer was already registered, skipping the open/reopen scan and missing observer events; (3) the only delayed retry checked `isInputViewShown`; (4) screenshot import ran on the shared 2-thread `imageExecutor` without single-flight, so observer + open + retry could run duplicates and contend with previews; (5) an import finishing before `onCreateInputView` rendered could be lost because `updateSmartSuggestionsNow` returns when `suggestionStrip` is null, and no refresh ran on `onWindowShown`.
- Screenshot fixes: added bounded newest-window bootstrap (`ScreenshotImportPolicy.DISCOVERY_SCHEMA_VERSION`, `BOOTSTRAP_MAX_ITEMS = 10`, `selectBootstrapWindow`, `emptyBaselineCursor`, `advanceCursor`). On first v36 run/upgrade, the newest up to 10 existing screenshots are imported oldest-first inside that window and the cursor baselines at the newest item; older gallery history is not flooded into the clipboard store. Failed items still go to the durable 500-entry retry queue; queue-full pauses the bootstrap without advancing past the unrecorded failure and leaves schema unversioned; already-queued items are skipped safely; cursor advances only over imported or durably queued items. After baseline, normal ascending `(DATE_ADDED, _ID)` discovery has no stale backlog, so captures made while the keyboard was closed are found on the next open. `maybeObserveScreenshots()` now always requests discovery on `onStartInputView` and `onWindowShown`, registers the observer separately, and schedules exactly two lifecycle-tied retries (600 ms / 1800 ms) cancelled in `onFinishInputView`; `onWindowHidden`/`onFinishInputView` set `isImeSessionActive = false`; observer/unfinished work runs only while active. `requestScreenshotImport()` uses the new dedicated single-thread `screenshotExecutor` and `CoalescingWorkGate` (single-flight with at most one coalesced rerun). `onWindowShown()` also refreshes the suggestion strip so a pending image chip renders after views exist.
- White/empty preview root causes: panel filtered `File.length() > 1024` (hiding valid small images); display decode trusted any non-null BitmapFactory bitmap without container structure/bounds validation; chip decoded with unsafe duplicate path; failed chip decode cleared its request marker and retried on every refresh; `renderSuggestions` showed text `صورة من الحافظة` whenever the thumbnail was absent; cards remained clickable on failure.
- Preview fixes: added `decodeValidatedClipboardPreview()` in `ClipboardImageStorage.kt` (size/MIME/supported check, streaming structure validation, decode limits, bounded sample decode, invalid bitmap recycled); `decodeSampledBitmapForDisplay()` now delegates to it. Added `ClipboardImagePreviewPolicy` (fingerprint size:mtime, state MISSING/FAILED/LOADING/READY, insertion/request gates) and `ClipboardImagePreview.kt` (`requestClipboardPreview` single-flight coalescing per metadata key with callback fan-out, bounded 32-entry LruCache for valid bitmaps and 32-entry failure cache, validated-fingerprint map, recycle on invalid decode). Panel no longer applies the 1 KB filter; tiles bind only a validated preview or the explicit broken placeholder. Image chip appears only after a real validated thumbnail exists (no text placeholder; `renderSuggestions` hides an image chip without thumbnail); failed previews are cached and never loop. Delete clears cache/failure/validation/insertion state and chip state. Insertion now requires preview state READY for the exact current file fingerprint; FAILED shows corrupt message, LOADING requests decode and shows "جاري تجهيز الصورة…".
- Responsiveness: screenshot scan/copy/validation moved off the shared preview executor onto `screenshotExecutor`; discovery requests coalesced (no duplicate concurrent scans); preview decode coalesced per file metadata (no duplicate concurrent decode from panel + chip); retries bounded to two per open and cancelled on close; decode failures bounded in cache; bitmaps released on invalid decode and bounded LRU cache.
- Insertion consistency root causes: `insertClipboardImage(File)` rejected editors with null/empty `contentMimeTypes` even when they accept `commitContent`; `currentInputConnection == null` shared the editor-rejection message; preview validation was not tied to the inserted file; rapid sequential taps could insert twice because `commitContent` returns synchronously and the in-flight guard releases immediately.
- Insertion fixes: `ClipboardImageMimePolicy.editorDecision()` returns DECLARED_COMPATIBLE / DECLARED_INCOMPATIBLE / UNDECLARED; null, empty or malformed-only declarations still attempt `commitContent`, while explicit valid non-image or mismatched image declarations reject with the unsupported-app message. Separate messages for no active InputConnection, editor refusal (`commitContent` false), corrupt/missing file, and preparing preview. Added preview-state gate (shown preview must match current file fingerprint) and `ClipboardImageInsertionPolicy.isDuplicateTap()` with an 800 ms per-image accepted-insert cooldown plus bounded map (cleared above 64 entries; removed on delete); existing atomic in-flight guard and finally release preserved. `commitContent` true still only means synchronous acceptance, not consumption.
- Preserved v35.6–v35.6.3: SHA-256 dedup/hash bindings, validation/structure/bounded decode, reconcile/orphan cleanup, shared hashes, persistence ordering/rollback, screenshot queue capacity/cursor/retry/sanitization, content MIME detection, delete/evict/reimport, text clipboard, executors/thread-safety, all MOZERA UX/glass/settings. Priority items 1–5, 7–15 in "Open repair groups" remain open/unchanged; no previously open item was silently closed.
- Tests added (JVM policy unit tests): `ClipboardImagePreviewPolicyTest` 6, `ClipboardWorkGateTest` 3, `ScreenshotDiscoveryBootstrapTest` 9, `ClipboardImageMimePolicyTest` +2 (9 total), `ClipboardImageInsertionPolicyTest` +2 (11 total) = +22. JVM execution: 352 tests, 0 failures, 0 errors, 0 skipped.
- Android instrumentation tests added (compiled and assembled, NOT executed): `ClipboardImagePreviewInstrumentedTest` 5 (valid small PNG decode, missing file, truncated PNG, non-image content, fingerprint change) + existing `ClipboardImagePersistenceInstrumentedTest` 12 = 17 instrumentation tests compiled; no emulator binary, no system images, and no device attached in workspace.
- Build/lint/APK: `compileDebugSources` success; `lintDebug` 0 errors / 50 warnings; `assembleDebug` success; `compileDebugAndroidTestKotlin`/`assembleDebugAndroidTest` success. APK `dist/mozera-keyboard-<commit-short>-debug.apk` SHA-256 `7f157bc395a0e0f9cd72076773404dc9e65aafaf28e6b8596ee06bb2c9ef1b06`; `apksigner verify` v2 OK, 1 signer (v1/v3 off as before).
- NOT VERIFIED ON DEVICE OR EMULATOR: MediaStore queries/ContentObserver timing/OEM screenshot paths/Android 13–14 media permission behavior, real BitmapFactory decode/recycle, FileProvider/commitContent against real editors, SharedPreferences commit, RTL/glass UI remain unverified. No continuous background monitoring added. CI/GitHub Actions not run from workspace; local builds only.

### 2026-12-24 — v36.1 (branch freebuff/mozera-repairs): screenshot query failure distinction + preview fingerprint race fix — JVM orchestration tests; device pending

- Critical issue 1 root cause: `ClipboardPanel.importLatestScreenshot()` wrapped the MediaStore bootstrap query in `runCatching { ... }.getOrDefault(emptyList())`, so a null cursor, provider exception, missing column or cursor exception after partial rows was treated as a successful empty gallery, which could establish a baseline and mark schema complete. The incremental query also ignored a null cursor silently. Fixed with explicit `ScreenshotQueryStatus` (`SUCCESS_WITH_ROWS`, `SUCCESS_EMPTY`, `FAILURE`) and `ScreenshotQueryResult` in new `ScreenshotDiscoveryRunner.kt`. Production `readScreenshotQuery()` distinguishes null cursor, open/provider exception, missing columns, and cursor iteration exception after partial rows (partial rows discarded) from normal exhaustion or `maxRows`; it always closes the cursor. Android `queryRows` adapters pass the real `Cursor` through this loop; null cursor and exceptions become `FAILURE`.
- Persistence ordering fix: production orchestration moved into `ScreenshotDiscoveryRunner` with `ScreenshotMediaQuery`, `ScreenshotDiscoveryStore` and importer seams. Runner commits cursor/schema/failed set only after a complete valid query snapshot. Bootstrap `FAILURE` returns immediately with no `save()` call: cursor, schema and failure queue stay exactly as loaded; a later IME opening retries. Bootstrap only establishes the empty baseline on `SUCCESS_EMPTY`; bounded newest window is processed only on `SUCCESS_WITH_ROWS`. Incremental `FAILURE` returns without processing/advancing any discovered rows; retry phase still operates independently, and existing pending failure entries are preserved. Queue-full pauses remain cursor-safe; completed bootstrap still allows bounded retries. Existing bounded bootstrap, cursor ordering, queue limits, retries, lifecycle-tied scheduling, single-flight discovery and no-background-monitoring behavior preserved.
- Critical issue 2 root cause: preview decode captured the file fingerprint after decoding, so a bitmap decoded from old bytes could be bound to a changed/vanished file fingerprint. Fixed with new production `PreviewDecodeOrchestrator.kt` (JVM-testable, used by `LiquidGlassImeService` via `clipboardPreviewOrchestrator`): before decode it captures `PreviewFileIdentity` (exists, size, mtime) and an invalidation epoch; after decode it probes again and accepts only when both are usable, size/mtime match exactly, epoch unchanged, and bitmap valid. Rejected bitmaps are always released and never cached/published; callbacks receive only accepted bitmaps or null. Stable decode failure enters bounded negative cache; race/invalidation does not poison cache or match state, so the next request can decode the replacement. `invalidate(fileName, cacheKey)` increments the epoch and clears cache/failure/validated entries, so invalidation during an in-flight decode cannot publish an outdated bitmap (delete uses it). Caches remain bounded LRU/failure maps (32); single-flight callback fan-out preserved. `ClipboardImagePreview.kt` now delegates to the orchestrator; service old duplicate cache/in-flight fields removed; chip/panel/insertion call sites updated (`cachedClipboardPreview`, `clipboardPreviewState`, `invalidateClipboardPreviewState`).
- Fingerprint reliability note: `size:mtime` is a metadata fingerprint, not cryptographic content identity. App-managed clipboard image files are written once under unique timestamped names; deletion/invalidation bumps the epoch. A same-size rewrite within the same mtime tick during decode cannot be detected by metadata alone; full-file hashing on every preview was rejected for responsiveness/IO cost.
- Regression tests added (JVM production orchestration, deterministic seams, no sleeps): `ScreenshotDiscoveryRunnerTest` 14 tests covering successful empty baseline, bounded non-empty bootstrap window oldest-first, null cursor, provider exception, partial cursor failure, missing column, success/empty cursor classification, failed bootstrap retry/completion, failed incremental not consuming new screenshots, null incremental cursor, failure queue preservation on incremental/bootstrap failure, successful incremental cursor commits, persist failure stop. `PreviewDecodeOrchestratorTest` 9 tests covering stable acceptance/cache reuse, size change rejection, timestamp change rejection, file disappearance rejection, rejected bitmap recycle, stable failure negative cache + replacement recovery, concurrent callbacks sharing one decode and never receiving stale bitmap, invalidation during in-flight rejection + subsequent fresh decode, invalidation of published cache, missing/empty file no decode. Existing 352 JVM tests unchanged and passing; total JVM 375 tests, 0 failures/errors/skipped (includes existing JVM filesystem integration tests `ClipboardImageStorageFilesystemTest` 10).
- Android instrumentation tests: existing 12 persistence + 5 preview tests remain compiled via `compileDebugAndroidTestKotlin` and packaged via `assembleDebugAndroidTest`; NOT executed (no emulator/device). No new instrumentation test added for these races because deterministic file-change orchestration is executed by JVM production-class tests.
- Build/lint/APK: `compileDebugSources` success; `lintDebug` 0 errors / 50 warnings; `assembleDebug` success; `compileDebugAndroidTestKotlin`/`assembleDebugAndroidTest` success. APK `dist/mozera-keyboard-<commit-short>-v36.1-debug.apk` SHA-256 `ec0696296998c94069de0b695ee05ce8850408b53789bdff2fb6ef5c60745cd1`; `apksigner verify` v2 OK, 1 signer.
- NOT VERIFIED ON DEVICE OR EMULATOR: MediaStore query/ContentObserver/OEM paths/Android 13–14 media permission behavior, real BitmapFactory decode/recycle, FileProvider/commitContent against real editors, SharedPreferences commit, RTL/glass UI remain unverified. CI workflow runs on push to `dev/keyboard-foundation` only, so this branch push did not run CI. All earlier open repair groups remain open/unchanged; no previously open item was silently closed.

### 2026-12-24 — v36.1.1 (branch freebuff/mozera-repairs): per-file preview invalidation and stale in-flight isolation — JVM orchestration tests; device pending

- Root cause 1: `PreviewDecodeOrchestrator` used one global `invalidationEpoch`. `invalidate(fileName)` incremented that global epoch, and every in-flight decode captured it, so invalidating image A rejected valid in-flight decodes for unrelated images.
- Root cause 2: in-flight operations were keyed only by metadata key with a plain callback list in `inFlight[key]`. After `invalidate(A)` removed the map entry but before the old decode completed, a new request for A could join the obsolete callback list and receive null even though it arrived after invalidation. Completion also removed `inFlight[key]` by key alone, so an old operation could delete a newer operation's entry.
- Fix: per-file invalidation generations (`fileGenerations` + monotonic `nextGeneration`) and generation-aware `DecodeOperation` objects identified by object identity/operationId. A generation entry is created only while at least one operation for that file is outstanding and is pruned only when the outstanding count reaches zero, so the map cannot grow without bound and no stale operation can become valid through generation reuse. Targeted `invalidate(fileName, cacheKey)` clears only that file's cache/failure/validated state, bumps that file's generation when work is outstanding, and detaches/cancels only that file's active in-flight operations; unrelated files are untouched. Full/global invalidation (`invalidate()` / null fileName and null cacheKey) explicitly bumps `globalEpoch` and clears all cache, failure, validation and in-flight state. Cache-key-only invalidation cancels only the matching key's operation.
- Stale in-flight isolation: each request after invalidation starts a fresh operation using the current file generation and identity; old and new operations keep separate callback groups. Completion validates `!cancelled`, per-file generation, global epoch and before/after file identity under the lock, publishes cache/validated state owned by that exact operationId, and removes `inFlight[key]` only when it still refers to that exact operation instance. Rejected decodes release their bitmap exactly once, never call `releaser` on accepted/cached bitmaps, and only clear validated state owned by the same operationId so a stale completion cannot remove or overwrite a newer operation's cache/validation/failure state. Callback delivery runs each callback inside `runCatching`, so one callback exception cannot block others; each registered callback receives one result. Accepted cached bitmaps are dropped from cache on eviction/invalidation without recycling, avoiding use-after-release while views may still reference them.
- Production integration audit: only `deleteClipboardImage(name)` calls `invalidateClipboardPreviewState(name, thumbKey)` (targeted to that file); save/import does not invalidate unrelated previews; `requestClipboardPreview`, `cachedClipboardPreview`, `clipboardPreviewState`, `invalidateClipboardPreviewState` wrappers and chip/grid/insertion call sites stay compatible. The v36.1 before/after preview fingerprint validation remains intact. `ScreenshotDiscoveryRunner.kt` and its query-failure/persistence behavior were not modified.
- Regression tests: `PreviewDecodeOrchestratorTest` now has 15 JVM tests (9 prior, one updated from join-old semantics to required fresh-decode-after-invalidation behavior, plus 6 new deterministic tests using `CountDownLatch` decoder barriers and controlled executor queues, no `Thread.sleep`): per-file invalidation isolation (A rejected/recycled once, B delivered/cached), fresh request after invalidation with old completion unable to overwrite new cache/in-flight state, old/new callback group isolation and callback-exception delivery, targeted cache/failure invalidation leaving other files cached, repeated invalidation with generation pruning, and accepted cached bitmaps not released by eviction/invalidation. Focused test: 15 tests, 0 failures/errors/skipped. Full JVM suite: 381 tests, 0 failures, 0 errors, 0 skipped (375 prior + 6 new; `ScreenshotDiscoveryRunnerTest` 14 unchanged and passing).
- Build/lint/APK: `compileDebugSources` success; `lintDebug` 0 errors / 50 warnings; `assembleDebug` success; `compileDebugAndroidTestKotlin`/`assembleDebugAndroidTest` success (17 existing instrumentation tests compiled/packaged, NOT executed). APK `dist/mozera-keyboard-<commit-short>-v36.1.1-debug.apk` SHA-256 `d3ee2f2949eae3aa63eb57b13464a5860af35206a70be76e735c95be79b5cdc2`; `apksigner verify` v2 OK, 1 signer.
- NOT VERIFIED ON DEVICE OR EMULATOR: real BitmapFactory decode/recycle under concurrent invalidation, MediaStore query/ContentObserver/OEM paths/Android 13–14 media permission behavior, FileProvider/commitContent against real editors, SharedPreferences commit, RTL/glass UI remain unverified. CI not run (workflow triggers on `dev/keyboard-foundation` push only). All earlier open repair groups remain open/unchanged; no previously open item was silently closed.

### 2026-12-25 — Batch 8 (Buffy): emoji multilingual dictionary + retention/type-aware deletion + suggestion bar layout + repeat/frequency policies — JVM tests; device pending

- Added `EmojiKeywordDictionary` (shared multilingual keywords) and merged into `EmojiSearchPolicy.defaultKeywords()`, so search finds 🐱 via cat/قطة/قط/حيوان أليف, 📷 via picture/camera/photo/صورة/..., ❤️ via love/حب/..., 😂 via laugh/ضحك/..., 🔥 via fire/نار/... .
- Refactored `EmojiPanel` recents parsing/tracking/deletion to use `EmojiFrequencyPolicy`.
- Added pure policies: `ClipboardRetentionPolicy` (per-type durations text/image/other + expiry), `ClipboardTypePolicy` (type-aware deletion keys), `SuggestionBarLayoutPolicy` (visible count by width + scroll/in-place), `EmojiRepeatPolicy` (×3/×5/×10), `EmojiFrequencyPolicy` (frequency ordering/encode/decode), `EmojiHeadingPolicy` (localized headings).
- Added 42 JVM tests (total now 445, 0 failures).
- Build/lint green. NOT VERIFIED ON DEVICE.

### 2026-12-25 — Batch 9: remote CI + partial production integrations

- GitHub Actions workflow now includes freebuff/mozera-repairs and runs compileDebugKotlin, testDebugUnitTest, lintDebug, assembleDebug with APK artifact upload.
- Clipboard retention expiration is enforced for text history and image tiles.
- Type-aware deletion guards are connected to text/image deletion.
- Emoji ABC now restores the language saved when opening emoji.
- Emoji panel now has a frequently-used category and repeat buttons.
- Verification: 445 unit tests, 0 failures; compile, lint, and assemble successful.
- Device verification remains pending.

### 2026-12-25 — Batch 10 (Buffy): clipboard retention settings/cleanup, real type-aware deletion, emoji repeat lifecycle, suggestion bar reachability — JVM tests; device pending

- Branch `freebuff/mozera-repairs`; Batch 10 code+test checkpoint `26551a50b4a4a9dbf6a143063783214cb165de9b`; documentation update is the final commit on top and pushed fast-forward to `origin/freebuff/mozera-repairs` (remote before push `5d2c9954` matched Batch 9). Protected untracked paths untouched: `dist/`, `docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md`, `tools/`.
- Configurable retention: `KeyboardPrefs` now persists `clipboard_text_retention_hours` (default 72) and `clipboard_image_retention_hours` (default 168); MainActivity tools section exposes both via existing single-choice dialog style (0/6/24/72/168/720; 0 = no automatic expiry). All text/image decode, capture, display and cleanup paths read these settings; corrupt/missing/negative/out-of-range values fall back to defaults. Existing entries are re-evaluated on later reads/cleanup, not only new captures.
- Timestamp safety: `ClipboardRetentionPolicy` normalizes legacy (0/negative) and corrupt future timestamps to now, accepts <=5 min future skew, keeps exact-boundary entries, expires 1 ms older entries, and clamps cutoff math to avoid overflow. Legacy timestamps are persisted/stamped once so legacy entries cannot live forever.
- Real storage cleanup: text history cleanup (`ClipboardTextHistoryPolicy`) applies configured retention across v3/v2/legacy, rewrites v3+v2 and removes legacy only when changed; text cleanup/delete/clear are serialized on `clipboardExecutor`. Image cleanup (`ClipboardImagePersistence.cleanupExpired`) runs on `imageExecutor` under the storage lock, coalesced on keyboard open/panel build, removes expired/missing names from images/hash bindings/hashes/pinned/`last_clipboard_image_uri`, commits prefs before deleting files/orphans, lets expiry override pins, and does no hashing/writes when nothing changed. It protects names currently inserting, accepted within the last 5 minutes, and active preview decodes (`PreviewDecodeOrchestrator.activeFileNames`); skipped expired files are retried by later cleanup.
- Type-aware deletion: removed always-true `canDelete`. `ClipboardTypePolicy.contentTypeOf` + `deleteDecision` validate the stored entry type and identifier (TEXT/IMAGE allowed only when stored, image name must be path-safe; text identifier matching a stored image name is rejected; OTHER/UNKNOWN return `UNSUPPORTED_TYPE`). Text delete uses exact match only (similar text kept) and cannot restore from older formats after reload; image delete removes only its file and image prefs/references.
- Emoji repeat lifecycle: `EmojiRepeatStatePolicy` clears repeat emoji on panel open/close, ABC, panel switch, language switch and input end; ordinary panel rebuilds keep the current emoji. ABC previous-language restoration preserved. Repeat buttons are disabled/safe no-op without a valid current emoji; ×3/×5/×10 preserved; one selection or repeat operation increments frequency by 1 using fresh persisted counts.
- Suggestion bar: removed Batch 9 width-based hiding that made chips unreachable; all up-to-8 suggestions stay in the horizontally scrollable strip with swipe and independent clicks. Measured container width (one-shot layout listener) bounds each chip `maxWidth` via `SuggestionBarLayoutPolicy.chipMaxWidthPx`; remaining approximation is the fixed 16dp chip reserve and no on-device visual check. `visibleCount`/`fittingCount` remain tested policy helpers, not used to hide chips in production.
- Tests added (+50, suite 445 -> 495, 0 failures/errors/skipped): `ClipboardRetentionPolicyTest` 19, `ClipboardTypePolicyTest` 11, `ClipboardTextHistoryPolicyTest` 7 (new), `ClipboardImageCleanupTest` 13 (new, real temp files + in-memory SharedPreferences), `EmojiRepeatStatePolicyTest` 9 (new), `PreviewDecodeOrchestratorTest` 16 (+1), `SuggestionBarLayoutPolicyTest` 9 (+3).
- Verification: `compileDebugKotlin` success; `testDebugUnitTest -PmozeraOfflineDictionaries=true` 495 tests 0 failures; `lintDebug` 0 errors / 53 warnings; `assembleDebug` success; local APK SHA-256 `93a32f2cb5de0e1709ff5625c9a627b6eda0fc6444237f9bdf067cde38ab439d`. GitHub Actions run `51862388478` for `26551a50` completed successfully: https://github.com/momenmohamed29-eng/mozera-keyboard/actions/runs/51862388478 .
- NOT VERIFIED ON DEVICE OR EMULATOR: no physical device or emulator available; no instrumentation tests run. Clipboard image preview redesign/blank preview, contextual emoji suggestions, settings search, four-row most-used emoji UI, translation compact area, floating/one-handed bounds, Gboard height parity, and all earlier open repair groups remain open/unchanged. No previously open item was silently closed.

### 2026-12-25 — Batch 10.1 (Buffy): legacy image timestamp migration fix and HANDOFF header reconciliation — JVM tests; device pending

- Branch `freebuff/mozera-repairs`; starting HEAD `a7a2cf770c5a9e7650d59876a8c9a4b1d7b0dab6` matched `origin/freebuff/mozera-repairs`. Batch 10.1 implementation + tests commit `68b03ccaa5d923e2878aafd79a6fad0600a42b5b`; documentation update is a separate commit on top. Protected untracked paths untouched: `dist/`, `docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md`, `tools/`.
- Timestamp migration fix (`ClipboardImagePersistence.cleanupExpired`): the `File.setLastModified()` result was ignored and `stampedLegacy = true` was set even when the write failed or did not persist, so legacy files were normalized to a new `now` on each cleanup and migrations were reported that never persisted. Now the write is verified (`setLastModified` true and `lastModified() == normalized`), and failures fall back to a durable `SharedPreferences` key `image_timestamp_migrations` (`name|timestampMs`). Later cleanups and restarts reuse the stored timestamp, so age is not renewed and expiry counts from the original normalized time. Migration is reported only after a verified file stamp or successful metadata commit; when both fail, `changed` stays false, the valid image is kept, and in-process retries reuse the same timestamp (transient memory is not the durable record); after a restart with storage still failing, migration retries from the legacy time and the image is not deleted for that failure. Fallback metadata is pruned on delete, eviction, reconcile, expiry and missing files. Pinned, in-use, preview and insertion protections unchanged. Injectable `timestampWriter` seam for tests.
- Tests added (+12 in `ClipboardImageCleanupTest`, suite 495 -> 507, 0 failures/errors/skipped). Verification: `compileDebugKotlin` success; `testDebugUnitTest -PmozeraOfflineDictionaries=true` 507 tests 0 failures; `lintDebug` 0 errors / 53 warnings; `assembleDebug` success; APK SHA-256 `f5a77c322beec013f0fa2d8b43b9092929fc9135d076535b87f2aa0858d7e928`. `HANDOFF.md` header updated from the stale Batch 9 SHA to the Batch 10.1 implementation commit; historical Batch 9/10 records preserved.
- NOT VERIFIED ON DEVICE OR EMULATOR: no instrumentation tests run. All Batch 10 and earlier open items remain open/unchanged, including clipboard image preview redesign/blank preview, contextual emoji suggestions, settings search, four-row most-used emoji UI, translation compact area, floating/one-handed bounds, Gboard height parity and device verification. No previously open item was silently closed.

### 2026-12-25 — Batch 10.2 (Buffy): documentation-only correction of HANDOFF SHA fields and remaining timestamp limitation — no code change

- Branch `freebuff/mozera-repairs`; starting HEAD `20bbf88e8627ea44f86e0824f56b6c0dce6fac56` matched `origin/freebuff/mozera-repairs`. Batch 10.1 implementation commit (code checkpoint) `68b03ccaa5d923e2878aafd79a6fad0600a42b5b`; Batch 10.1 documentation commit `20bbf88e8627ea44f86e0824f56b6c0dce6fac56`. No production code or tests changed. Protected untracked paths untouched: `dist/`, `docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md`, `tools/`.
- `HANDOFF.md` header now labels `Current Code Checkpoint SHA: 68b03ccaa5d923e2878aafd79a6fad0600a42b5b`, `Current Documentation Commit SHA: 20bbf88e8627ea44f86e0824f56b6c0dce6fac56` and `Current Branch HEAD SHA: 20bbf88e8627ea44f86e0824f56b6c0dce6fac56` (branch `freebuff/mozera-repairs`). The Batch 10.2 documentation-only commit is a newer tip on top of `20bbf88e`. Historical Batch 9, Batch 10 and Batch 10.1 records preserved.
- Remaining Batch 10.1 timestamp limitation documented accurately: (A) normal successful persistence (verified file stamp or successful SharedPreferences `image_timestamp_migrations` commit) keeps the normalized timestamp stable across cleanups and application restarts; (B) failed `setLastModified` with successful SharedPreferences commit also stays stable across cleanups and restarts; (C) when BOTH durable persistence paths fail, only the in-memory `transientTimestampFallbacks` map gives retry stability inside the same process. That map does not survive process termination or application restart. If both durable paths keep failing after restart, the timestamp can be recalculated from the legacy file timestamp, so timestamp renewal is still theoretically possible under this exceptional double-persistence-failure condition — not a fully solved edge case. Safety preserved in all cases: a valid image is not deleted merely because timestamp persistence failed; migration is not marked complete when both durable paths fail (`changed` stays false); pinned, in-use, preview and insertion protections are unchanged. No code fix was attempted in this batch.
- All earlier open items remain open/unchanged; no device or emulator verification was performed and none is claimed.

### 2026-12-26 — Batch 11 (Buffy): clipboard image blank/white preview root-cause fix (Honor adaptive recolor) — JVM tests; device pending

- Branch `freebuff/mozera-repairs`; starting HEAD `570ce358feb870d30cd6d4d69239ea49b8634a04` matched `origin/freebuff/mozera-repairs`. Batch 11 implementation + tests commit `ae0b2234074eea4e917457733805a8eb70eefa80`; documentation commit is a separate commit on top (run `git rev-parse HEAD` for the tip). Protected untracked paths untouched: `dist/`, `docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md`, `tools/`.
- Root cause: image discovery, URI/MIME handling, storage, persistence, preview decode/cache and insertion gating were valid. `HonorGlassBridge.recolor(root)` walks every view under the keyboard root and applied `ImageView.setColorFilter(labelColor, SRC_IN)` to every `ImageView`, including clipboard image thumbnails. The SRC_IN filter replaced the decoded preview bitmap with a solid label-coloured rectangle (white over dark backdrops, black over bright ones) — a blank/white preview card — while the image file and cached bitmap stayed valid, so tapping the tile still inserted the real image via `commitContent`. Every panel rebuild while the adaptive colour picker was active re-applied the filter (label colour already decided while the keyboard was open), matching all six blank cards captured with the keyboard open.
- Production changes: `HonorGlassBridge` adds `TAG_KEEP_OWN_COLORS` + `keepOwnColors(view)`; `walk()` skips the label filter for marked content ImageViews and clears any leftover filter/tag; decision extracted to pure policy `AdaptiveLabelRecolorPolicy.shouldApplyLabelFilter(isImageView, keepOwnColors)`. `ClipboardPanel` marks each image thumbnail with `keepOwnColors` at creation; `applyBitmap` clears `colorFilter` before binding; `showBrokenPlaceholder` resets `colorFilter`, `scaleType` (FIT_CENTER) and padding so a failed preview shows the explicit dark/red broken placeholder even after a previously bound bitmap. Discovery, MIME/URI validation, storage/persistence, retention, type-aware deletion, preview orchestrator, insertion and all protections unchanged.
- Tests added (+6, suite 507 -> 513, 0 failures/errors/skipped): `AdaptiveLabelRecolorPolicyTest` (new, 3), `PreviewDecodeOrchestratorTest` (+2: failed preview of one image does not block another valid insertable image; multiple images cached independently with duplicate requests reused), `ClipboardImageCleanupTest` (+1: production `cleanupExpired` protects an expired image while its preview decode is active and removes it after decode ends). Verification: `compileDebugKotlin` success; `testDebugUnitTest -PmozeraOfflineDictionaries=true` 513 tests 0 failures; `lintDebug` 0 errors / 53 warnings; `assembleDebug` success; APK SHA-256 `416c88ea3641ac3d3f148a1583c25788a8e958bcb2b0525d442fed1b90a1455c`.
- NOT VERIFIED ON DEVICE OR EMULATOR: no instrumentation tests run; the Honor reflection recolor walk and real rendered tile appearance could not run in this workspace. Remaining limitation: recolor protection relies on the explicit `keepOwnColors` marker for content ImageViews. Clipboard image preview redesign and all earlier open items remain open/unchanged; no previously open item was silently closed.

### 2026-12-26 — Batch 12 (Buffy): exact clipboard panel height parity and live keyboard height tracking — JVM tests; device pending

- Branch `freebuff/mozera-repairs`; starting HEAD `8fd0620559051c115b27d46486fa73f8db80856a` matched `origin/freebuff/mozera-repairs`. Batch 12 implementation + tests commit `cf31546c8ae9d0980dce5c0a63bbab82925df0db`; documentation commit is a separate commit on top (run `git rev-parse HEAD` for the tip). Protected untracked paths untouched: `dist/`, `docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md`, `tools/`.
- Root cause: `capturedKeyboardHeightPx` was a one-shot capture (early return once > 0), so the clipboard panel kept a stale height after any height-affecting change; it measured `decorView.height` (window decor, possible insets) instead of the displayed keyboard content view; and with no measurement the panel fell back to `WRAP_CONTENT` (height followed content, not the keyboard).
- Production changes: new pure `KeyboardHeightPolicy` (`isRecordableMeasurement`, `recordKeyboardHeight`, `clipboardPanelHeightPx`, `clampedPanelHeightPx`, `hasExactPanelHeight`) — exact stored keyboard height clamped only to real available IME content bounds, never estimated from dp. `LiquidGlassImeService` now records the actual displayed docked keyboard content height on every layout pass plus a session-scoped decor global-layout listener, refreshes on `onConfigurationChanged`, follows real layout clamps and available-bounds changes while the panel is open without rebuilding, locks the clipboard root to the exact pixel height (zero padding, ScrollView fills it with weight 1 so vertical swipes only scroll content), never records panel/floating/one-handed measurements, and never writes the saved key-height preference. Returning to the keyboard re-records the exact same height. Clipboard content/interactions, insertion, deletion, retention, preview pipeline, emoji sizing and keyboard layout unchanged.
- Tests added (+10 in new `KeyboardHeightPolicyTest`, suite 513 -> 523, 0 failures/errors/skipped): exact parity for small/medium/large keyboard heights; available-bounds clamp; bounds growth restores keyboard height; layout clamp while panel open; height change while open; exact restore on return; repeated open/close cycles; panel/floating/one-handed/zero measurements rejected; panel height independent of content/scrolling; missing measurement never estimated. Verification: `compileDebugKotlin` success; `testDebugUnitTest -PmozeraOfflineDictionaries=true` 523 tests 0 failures; `lintDebug` 0 errors / 53 warnings; `assembleDebug` success; APK SHA-256 `add5da209c5635ecee7a7e0124248096ec6390c5124de8c3a7a0f778f9b6f0c9`.
- NOT VERIFIED ON DEVICE OR EMULATOR: real IME window bounds, `getWindowVisibleDisplayFrame`/insets values, layout-clamp behavior and visible open/close transitions were not observed; no instrumentation tests run. Remaining limitations: floating/one-handed geometry behavior unchanged/open; a config/density change while the panel is open follows available bounds and the new keyboard content height is picked up when the normal keyboard is laid out again; emoji panel sizing, suggestion bar, translation and all earlier open items remain open/unchanged. No previously open item was silently closed.

### 2026-12-26 — Batch 12 correction (Buffy): remove clipboard WRAP_CONTENT fallback, defer open safely, reconcile HANDOFF — JVM tests; device still pending

- Branch `freebuff/mozera-repairs`; starting HEAD `220de19a46a7f9a93a8292479e4c5fcd5156f38e`. Correction implementation commit `5de91ea9a756ffc37ef3322ccc69b776a082d561`; correction documentation commit is a separate commit directly on top (run `git rev-parse HEAD`). Protected untracked paths untouched.
- Review findings: Batch 12 code still added `createClipboardPanel()` with `WRAP_CONTENT` when no exact height existed (content-sized fallback); `HANDOFF.md` header still listed Batch 10.1 as latest checkpoint.
- Correction: new pure `ClipboardPanelPresentationPolicy` (`decide` -> `EXACT_PANEL` only with an exact height else `KEEP_KEYBOARD`; `shouldScheduleDeferredOpen` for one coalesced deferred rebuild). `LiquidGlassImeService` no longer has any clipboard `WRAP_CONTENT` path: with no measured height the open is deferred (`clipboardPanelDeferred`) and the normal keyboard is rendered unchanged; the first valid recordable keyboard layout schedules at most one coalesced rebuild which opens the panel at exactly that measured height (clamped to available bounds). Deferred flag clears when the panel is built and on transient-state reset; height listeners/suggestion hiding use `isClipboardPanelDisplayed()`. Clipboard contents, all clipboard actions, saved height preference and emoji panel behavior unchanged. `HANDOFF.md` header fields reconciled (latest code checkpoint `5de91ea9...`, Batch 12 docs `220de19a...`, historical SHAs preserved); historical entries kept.
- Tests added (+6 in new `ClipboardPanelPresentationPolicyTest`, suite 523 -> 529, 0 failures/errors/skipped): missing measurement returns KEEP_KEYBOARD (not WRAP_CONTENT); valid measurement opens at exact height; deferred open ignores zero/invalid measurements; repeated layout passes coalesce into one rebuild and no loop; temporary panel measurements never overwrite keyboard height and return restores it; opening clamps to available bounds. Verification: `compileDebugKotlin` success; `testDebugUnitTest` 529 tests 0 failures; `lintDebug` 0 errors / 53 warnings; `assembleDebug` success; APK SHA-256 `e0ba3581bb5e934d99a42ee353ae9a04d18a0873cf01c7f6e4b7f3dfb19c8c6c`.
- NOT VERIFIED ON DEVICE OR EMULATOR: deferred-open transition, real keyboard layout timing and window bounds not observed. Remaining limitation: in floating or one-handed mode no recordable measurement is produced, so the clipboard open stays deferred instead of using an estimated height. No requirement closed based only on JVM tests or CI; all earlier open items remain open/unchanged.

### 2026-12-26 — Batch 13 (Buffy): suggestion strip drag-vs-tap guard and touch policy — JVM tests; device pending

- Branch `freebuff/mozera-repairs`; starting HEAD `2f28ac2a39c824a4b258ba62d933931ac4b7349a`. Implementation commit `43518d70e51688512074dd2ff92f0002a39533a7`; documentation commit is a separate commit directly on top (run `git rev-parse HEAD`). Protected untracked paths untouched.
- Production change: `LiquidGlassImeService` now tracks horizontal movement on the suggestion `HorizontalScrollView` and suppresses chip clicks after a drag past the tap slop, so scrolling cannot be mistaken for a tap. Normal taps, suggestion selection, `SuggestionCommitPolicy` auto-spacing (trailing space, duplicate prevention, punctuation/empty/whitespace handling) and clipboard lifecycle remain unchanged. Added pure `SuggestionTouchPolicy` with compatibility aliases `SuggestionScrollPolicy`, `SuggestionGesturePolicy`, `SuggestionDragPolicy`.
- Existing `SuggestionBarLayoutPolicy` (dynamic visible count, fitting count, chip max width, scroll need, in-place update) and `SuggestionCommitPolicy` remain the production policies used by the IME; no regression introduced. Clipboard panel height/deferred opening, retention/type-aware deletion, image preview color preservation, emoji behavior and keyboard height settings unchanged.
- Tests added (+4 in new `SuggestionTouchPolicyTest`, suite 529 -> 533, 0 failures/errors/skipped): tap vs scroll threshold, slop boundary, density scaling, alias parity. Verification: `compileDebugKotlin` success; `testDebugUnitTest` 533 tests 0 failures; `lintDebug` 0 errors / 55 warnings; `assembleDebug` success; APK SHA-256 `fe9ab47fd6e1fdfee767a82e3204561223e6bb8e607d771259661c29139ffad2`.
- NOT VERIFIED ON DEVICE OR EMULATOR: horizontal swipe feel, tap reliability after scroll and real toolbar width/config changes were not observed. Remaining limitation: dynamic chip count is still capped by the 8 created slots; wider strips scroll horizontally but do not create additional slots at runtime. Emoji, translation, floating/one-handed and unrelated repairs remain untouched/open. No requirement closed based only on JVM tests or CI.

### 2026-12-26 — Batch 13 mandatory completion: touch lifecycle repair

- Suggestion strip gesture state now resets on every new gesture, pointer
  change, cancel, rebuild and transient state reset.
- Movement is measured as displacement from the initial down position, not
  cumulative travel; horizontal vs vertical is distinguished.
- Production uses ViewConfiguration.scaledTouchSlop passed into policy.
- SuggestionTouchPolicy aliases updated; 541 JVM tests pass (0 failures).
- NOT verified on device/emulator; dynamic slot cap (8) remains.

### 2026-12-26 — Batch 13 corrective completion (revision 2)

- Branch: freebuff/mozera-repairs
- Starting HEAD: c68ba92167173d314a61555183a0553164af519c
- Code commit: b6e6a40c980214d1b54d5955e7eb02c702ea2c61
- Documentation commit: separate commit on top of the code commit.
- Scope: suggestion strip gesture safety (touch dispatch, pointer handling,
  latched drag, async rebind safety, hide termination, strict horizontal
  dominance, policy tie rule).
- Production changes:
  - New SuggestionStripScrollView observes the full touch stream via
    dispatchTouchEvent (reliable original DOWN even when a chip consumes it).
  - Active pointer ID tracking with rebase on pointer-up; multi-touch marks
    the gesture non-tappable.
  - Latched drag decision (suggestionDragOccurred) survives small return
    movement; cleared only on terminal.
  - renderSuggestions defers rebinding while a gesture is active.
  - Empty list (hide) resets gesture state.
  - SuggestionTouchPolicy: strict horizontal dominance (> instead of >=).
- SuggestionBarLayoutPolicy production call sites (re-checked): chipMaxWidthPx
  only. visibleCount/fittingCount/needsHorizontalScroll/inPlaceUpdateAllowed
  are not wired. Eight pre-created chip slots remain the fixed cap; dynamic
  slot creation is NOT implemented.
- Tests: 542 total, 0 failures, 0 errors, 0 skipped (was 541; +1 tie rule).
- Build: compileDebugKotlin success; lint 0 errors / 53 warnings; assembleDebug
  success.
- APK SHA-256: 315c5d687a76ec5d4816ea3d0b889e2a87334761b993bb599827dcc58a133ec2
- Robolectric/instrumentation dispatch tests: NOT RUN (no emulator/Robolectric).
- Device/emulator verification: NOT RUN / PENDING.
- Batch 13 status: OPEN (dispatch/device evidence unavailable).

### 2026-12-26 — Learning privacy repair (Buffy): ISSUE-029/030/031/034

Code commit: e8375ec23e3a3623b52835895629c5efce03dafe (docs commit follows)
- ISSUE-029: NextWordStore migrated from plaintext SharedPreferences to
  Android Keystore AES-GCM with versioned encrypted storage, idempotent
  legacy migration, verified read-back, and failure preservation.
- ISSUE-034: PersonalLexiconStore now distinguishes absent data from
  decryption failure, preserves ciphertext, blocks writes after failure, and
  requires explicit clear for destructive reset.
- ISSUE-030: Added LearningEligibilityPolicy (aliases: LearningGate,
  LearningGatePolicy, LearningPolicy) and routed automatic writers through it.
- ISSUE-031: First valid occurrence now begins learning; personal words no
  longer require two uses before suggestion.
- User controls: disabling learning no longer erases existing data; explicit
  erase remains available. Labels updated.
- Verification: 546 unit tests, 0 failures; lint 0 errors / 57 warnings;
  assembleDebug success; APK SHA-256
  f2a27f4f45aa21fe53b727d013c76a67d39519f2af7ea60f368ddb9ff88fcbb6.
- Device/emulator verification: NOT RUN / PENDING.

### 2026-12-26 — Learning privacy re-audit & repair (ISSUE-029/030/031/034)
- Branch: freebuff/mozera-repairs
- Typed LearningEligibilityPolicy (no Any?/string heuristics); strict store parsing;
  off-main-thread learning; extended paste/voice origin tracking; orchestrated erase-all.
- Verification: 546 tests, 0 failures; lint 0 errors, 55 warnings; assemble OK.
- APK SHA-256: 538ad78de076f01b3f67c2af65a406409df26baf68fff20c3469c44a227f9584
- NOT VERIFIED ON DEVICE/EMULATOR.

### 2026-12-26 — Maintenance audit and ISSUE-035–039 repair (Buffy)

Branch: freebuff/mozera-repairs. Starting HEAD 4cdfc9f13174dd46fb8415080bd6b231b7d72087.

ISSUE-035 (erase-all false success):
- NextWordStore.clear() and PersonalLexiconStore.clear() now return Boolean.
- Both delete ciphertext before key, verify read-back, and return false on failure.
- LearningDataEraser aggregates truthful success/failure.

ISSUE-036 (queued learning repopulation):
- NextWordStore.learn() captures dataGeneration at enqueue boundary.
- learnBlocking re-checks generation and consent before mutation.
- storeEntry/addWord/remove/clearPersonalData in PersonalLexiconStore capture generation and guard synchronized mutations.
- Erase invalidates queued writes before disk work.

ISSUE-037 (Keystore provider exceptions):
- keyProvider.getKey/deleteKey calls wrapped at store boundaries; fail closed, ciphertext preserved.

ISSUE-038 (PhraseStore adaptive usage gate):
- PhraseStore.recordUsage gated behind KeyboardPrefs.isPersonalLearningEnabled at both call sites.
- Session-only usage map remains; clearUsage already in erase-all.

ISSUE-039 (paste origin completeness):
- System paste (toolbar) and voice insertion tracked; clipboard chip tracked. Host context-menu paste routed through systemPasteInProgress. Physical-keyboard paste is app-level and not visible to IME (documented limitation).

Additional learning-policy review:
- LearningEligibilityPolicy.MANUAL now fails closed on sensitive editors and IME_FLAG_NO_PERSONALIZED_LEARNING.
- VOICE origin allowed only when master learning enabled and editor safe; partial composing text does not trigger learning (boundary-gated).

Verification:
- compileDebugKotlin: BUILD SUCCESSFUL
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 550 tests, 0 failures, 0 errors, 0 skipped
- lintDebug -PmozeraOfflineDictionaries=true: 0 errors, 55 warnings
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL
- APK SHA-256: a5e190933b438342682abcb68637dc47bf32d883f03dece839fcfd7252f13905
- Device/emulator verification: NOT RUN.

### 2026-12-26 — Full maintenance/security/feature audit Revision 2 (Buffy)
Branch: freebuff/mozera-repairs. Starting/final HEAD: 943b04eaa2ebc6598f2ecaa3d83ab743ca43e42b.
- Verified build/test/lint/assemble and APK SHA on current HEAD.
- compileDebugKotlin: BUILD SUCCESSFUL.
- testDebugUnitTest -PmozeraOfflineDictionaries=true: 63 classes, 550 tests, 0 failures, 0 errors, 0 skipped.
- lintDebug -PmozeraOfflineDictionaries=true: 0 errors, 55 warnings.
- assembleDebug -PmozeraOfflineDictionaries=true: BUILD SUCCESSFUL.
- APK: app/build/outputs/apk/debug/app-debug.apk; SHA-256 a5e190933b438342682abcb68637dc47bf32d883f03dece839fcfd7252f13905; signed with Android Debug certificate (SHA-256 410908bc...).
- CI run 51936462462 (Build Debug APK) on exact HEAD: conclusion success; job build success; artifacts unit-test-reports (17908345031), lint-report (17908210871), liquid-glass-keyboard-debug (17908145616).
- Security scan: no gitleaks/trufflehog/semgrep available (NOT RUN); manual grep for secret patterns found no hardcoded credentials; backup rules allowlist only liquid_glass_prefs.xml; FileProvider not exported; no analytics/crash SDK in dependencies.
- Device/emulator verification: NOT RUN. Android Keystore runtime, migration, latency, instrumentation tests remain NOT VERIFIED.
- Batch 13: OPEN (dispatch/device evidence unavailable); dynamic suggestion slot creation beyond 8 NOT implemented.
- Protected untracked paths preserved: dist/, docs/engineering/ON_DEVICE_VERIFICATION_CHECKLIST_v36.1.1.md, tools/.
