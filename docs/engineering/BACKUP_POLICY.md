# MOZERA Backup Policy (review note 4)

## Decision

`android:allowBackup="true"` is kept, with **explicit exclusions** through
`res/xml/backup_rules.xml` (Auto Backup, API 23–30) and
`res/xml/data_extraction_rules.xml` (cloud backup + device transfer, API 31+).

The blanket `allowBackup="false"` from v29 is replaced by this selective policy.

## What is backed up

| Storage | Content | Backup? |
|---|---|---|
| `sharedpref/liquid_glass_prefs.xml` | Keyboard settings (language, layout, sound/haptics, theme, toggles) | Yes |
| `sharedpref/mozera_smart_clipboard.xml` | Clipboard text history, image index, consumed-chip keys | **No** |
| `sharedpref/mozera_saved_snippets.xml` | Saved snippets, folders, folder assignments | **No** |
| `sharedpref/mozera_personal_lexicon.xml` | Personal words, names, emails, phones (AES-GCM) | **No** |
| `sharedpref/mozera_next_words.xml` | Learned bigram word pairs | **No** |
| `files/clipboard-images/` | Imported clipboard images/screenshots | **No** |
| databases, external storage | none used | **No** |

## Why not the whole app off, and why not everything on

- Clipboard text, snippets, imported images and learned vocabulary are private
  user text. They must not silently go to Google cloud backup.
- The personal lexicon is encrypted with an AndroidKeyStore key that never
  leaves the device. A restored ciphertext could not be decrypted anyway, so
  backing it up has no value and only copies sensitive bytes.
- Settings alone are harmless and useful to restore on a new phone, so a
  blanket `allowBackup="false"` throws away a legitimate benefit.

## Side effects (accepted for now)

1. A new phone gets keyboard settings back, but **clipboard history, snippets,
   images, personal words and learned word pairs start empty**.
2. Device-to-device transfer also excludes the same private data, by design.
3. Users cannot currently export/import their personal dictionary. The approved
   SYN-01 requirement (explicit user-controlled local backup/restore) is still
   open and will provide an explicit, user-initiated export for the excluded
   categories. It is not part of this review fix.
4. Auto Backup runs only when the user enables Android backup for the device;
   when disabled, nothing is backed up regardless of these rules.

## Verification

- Rules compiled as part of `lintDebug` / `assembleDebug`.
- NOT VERIFIED ON DEVICE: inspect with `adb shell bmgr backupnow` requires a
  real device; not executed in this environment.
