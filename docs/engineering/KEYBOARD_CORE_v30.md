# MOZERA v30 — Keyboard Core, Clipboard, Translation and UI Fixes

Date: 2026-12-24. Branch: `freebuff/mozera-repairs`.

This document records the root causes found in the current code and the
architecture used to protect the keyboard typing path. Device verification on
Honor 400 Pro is still pending for every item below.

## Keyboard Core isolation model

The IME stays one `InputMethodService` (Android requires the lifecycle and the
`InputConnection` to live there), but every non-key operation is isolated by
execution lane and ownership:

| Lane | Executor / handler | Work |
|---|---|---|
| Key path | main thread only | `commitKeyboardText`, delete, cursor moves, `InputConnection` commits, cache lookups |
| Autocorrect | `MOZERA-Autocorrect` single thread | prefetch and async correction (dictionary + personal words) |
| Suggestions | `MOZERA-Suggestions` single thread | ranking, completions, next-word |
| Clipboard text | `MOZERA-Clipboard` single thread | `coerceToText`, Base64 history encode/decode, SHA-256 chip key |
| Images | 2-thread image pool | image copy/import, thumbnail decode, screenshot MediaStore scan |
| Translation | ML Kit + `LiveTranslationController` debounce/timeout | identification, model download, translate |

Rules applied:

1. The key path never performs disk I/O, Base64 work, image decode, MediaStore
   queries or SHA-256 over clipboard content.
2. Clipboard history is cached in memory (`clipboardEntriesCache`) and chip keys
   in `clipboardTextKeyCache`; a long copied prompt is not decoded/hashed on
   every key press.
3. Every async result carries a request id / generation check, so a late result
   cannot overwrite newer state or a newer clipboard capture.
4. Each side feature is wrapped in `runCatching` on its own lane; a failure
   produces no key-path exception and no compensating edit.
5. All `InputConnection` edits check the returned `Boolean`; a refused edit is
   never hidden by another edit.
6. No background screenshot observer or clipboard listener runs while the
   input view is closed; both are unregistered in `onFinishInputView`.

## Root causes and fixes

### A. Autocorrect reverted after Space
- Root: correction ran asynchronously *after* Space was committed, deleting
  `typed + boundary` and re-inserting `corrected + boundary`. The target app
  could commit/reshape the text in that gap and restore the typed word.
- Fix: the correction for the word being typed is prefetched while typing; on
  Space the cached correction is committed together with the boundary in one
  pass (word+boundary), so no later rewrite happens. Every key press
  invalidates older correction request ids. Cache misses still use the guarded
  async fallback with Boolean checks. Backspace after a correction still
  restores the typed word and learns it as rejected.

### B. Screenshots / clipboard images missing after opening the keyboard
- Root 1: the open snapshot called `captureClipboardTextHistory` in
  `onStartInputView`, but the function returned immediately while
  `isInputViewShown` was still `false`.
- Root 2: the clipboard text history dropped any entry longer than 4000 chars.
- Root 3: screenshots are often visually uniform (white background); the
  display/import path rejected any bitmap whose 8 sample pixels matched
  (`isUniformBitmap`) as a "blank" image, so real screenshots became broken
  placeholders / text-only chips while the stored file was still insertable.
- Fix: open snapshot passes `fromOpenSnapshot=true` and retries once after
  250 ms; already-imported image URIs stay silent instead of showing a false
  save error; uniform-image rejection was removed from display/import decode
  (only decode failure produces the explicit broken placeholder); decoded
  thumbnails are bound only if the tile tag still matches; screenshot observer
  is unregistered when the keyboard closes.

### C. Long clipboard text never appeared in the suggestion strip
- Root: `captureClipboardTextHistory` filtered out every text longer than 4000
  characters, so the full prompt never entered the stored history used by the
  chip (the panel's "current clip" card read the system clipboard directly and
  still showed it).
- Fix: no small length filter. Full text is stored (safety caps only:
  30 entries, 600,000 total chars). The strip shows a short single-line preview
  (22 chars); `clipboardPayload` keeps the full text and pastes it untouched.
  Panel pinning/saving no longer truncates to 4000 chars.

### D. Copy time per clipboard item
- New `ClipboardEntry(text, copiedAtMs)` with v3 codec
  (`text_history_v3`, tokens `base64url~epochMs`). Legacy v2 entries decode
  with `copiedAtMs = 0` and hide the time instead of inventing one.
- A real clipboard change refreshes the time (including re-copying the same
  text). An open-keyboard snapshot keeps an existing item's time and records
  unseen text with detection time.
- `ClipboardTimeFormatter`: time only for today, short date + time for older
  items, empty for unknown. Displayed quietly at the bottom of each card.

### E. Arabic question mark on ?123 page
- Root: `KeyboardSymbolLayouts.primary` had ASCII `"?"` for all languages.
- Fix: `primaryFor(isArabic)` maps it to U+061F `"؟"` for Arabic only; English
  keeps `"?"`; long-press on `"؟"` still offers `"?"`.

### F. Keyboard reopened on a leftover panel
- Root: `onStartInputView` only reset symbols/clipboard/emoji/lang-sheet and
  left translation panel, quick settings, voice, stickers and text-edit open.
- Fix: `resetTransientInputState()` resets every transient panel and shift/caps
  and cancels pending translation/voice UI; last language and all settings stay
  in `KeyboardPrefs`.

### G. Translation hang and language picker
- `LiveTranslationController` now has a 12 s request timeout that clears a
  stuck download/translate state and surfaces retry; timeouts are cancelled on
  success/failure/cancel/close.
- Language sheet has a search field; the first five entries are the persisted
  most-recent five languages (no duplicates, newest first), followed by the
  rest. Used languages are recorded when selected, swapped or resolved during
  live translation.

### H. Bottom row and suggestion strip
- Bottom row keys now have 2–3 dp gaps, 32–50 dp widths and Space keeps the
  largest weight; RTL/LTR handled by the row's existing layout direction.
- Suggestion chips are taller (42 dp) with more padding, larger fonts
  (16 sp main / 14.5 sp others), inside a 44 dp scroll strip so the glass frame
  is not clipped.

## Remaining limits / not verified on device

- No physical Honor 400 Pro was available. All behavior above is covered by
  JVM unit tests, compile, lint and APK build only.
- Android clipboard privacy: reading the clipboard in `onStartInputView` can be
  refused by the OS on some builds/fields; the 250 ms retry helps but cannot
  guarantee access.
- A screenshot copied while the keyboard is closed is detected either from the
  system clipboard URI on open or from the opt-in MediaStore screenshot
  observer (requires photo permission); if neither exposes the file, it cannot
  be discovered.
- InputConnection still cannot roll back a partial edit; see
  `CLIPBOARD_PASTE_LIMITS.md`.
- Liquid Glass rendering on Honor depends on the device's `HnLiquidGlassMaterial`
  support; it cannot be visually verified here.
