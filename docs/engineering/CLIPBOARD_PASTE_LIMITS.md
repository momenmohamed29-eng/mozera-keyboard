# Clipboard Paste — Partial Failure Limits (Android InputConnection)

## The platform limit

`InputConnection.deleteSurroundingText()`, `commitText()` and
`commitContent()` each return a Boolean, and none of them offers a rollback.
Once an edit returns `true` the text is in the editor; a later edit can fail
after it (`delete` true + `commit` false, or inserted word + failed trailing
space). The IME cannot undo or safely repair that state because it cannot
know how the target app handles edits, undo stacks, spans or composing text.

## What MOZERA does

1. **Every edit is checked.** A `false` result stops the remaining edits and
   fails the paste (`ClipboardPasteVerificationPolicy.operationsSucceeded`).
2. **The clipboard chip is never consumed** when any required edit returns
   `false`, even if the surrounding text is `UNVERIFIABLE`.
3. **After a failure, the service only READS the editor** (no delete, no
   re-insert) and classifies the cursor state. Reading rules:
   - `getTextBeforeCursor(200, 0)` returns only the last 200 characters. When
     it reaches 200, older text may exist before the window, so the second,
     larger read is compared by suffix (`endsWith`), never by `startsWith`.
   - A successful read of an empty field (`""`) is kept separate from an
     unavailable read (`null`). Retry is allowed only when both reads
     succeeded and prove nothing was inserted; a payload that ends with the
     window text is still classified FULL, not NOTHING.
   - `NOTHING_INSERTED` — the post-failure text still ends with the pre-paste
     read and shows no trace of the payload → a retry is safe.
   - `PARTIAL_INSERTED` — only a prefix of the payload is after the cursor →
     a full retry would duplicate text; the chip key is blocked for this
     process and the user is asked to check the field and copy again.
   - `FULL_INSERTED` — the text landed but a follow-up edit (space) failed →
     blocked for the same reason.
   - `UNKNOWN` — editor hides surrounding text or changed unexpectedly →
     blocked, because duplicate prevention cannot be guaranteed.
4. **No compensating edits.** MOZERA never deletes or re-inserts text to
   "repair" a partial paste, so it never deletes or duplicates user text.
5. **Word suggestions:** a failed insert/space skips learning and refreshes
   the strip from the real editor text, so the next tap cannot reuse a stale
   `replaceLength`.

## Known limits (documented, accepted)

- The retry block list (`clipboardChipRetryBlocked`) lives in memory for the
  current keyboard process. If Android kills the process after a partial
  insert, the chip is still not consumed and can be tapped again; the user
  must check the field first. Persisting the block list is not done because
  the editor content itself may change while the process is dead.
- Auto-correct replacement failures (`delete` true + `commit` false) can lose
  the deleted prefix. Android offers no safe restore without risking worse
  corruption; the correction is not recorded as applied and the strip is
  refreshed from the real text.
- Image chip paste uses `commitContent()`; its Boolean is already checked
  before consuming the chip.

## Verification

- JVM unit tests in `ClipboardPasteVerificationPolicyTest` cover every state
  above, including "true delete then false commit".
- NOT VERIFIED ON DEVICE: real apps that return `false` after partial edits.
