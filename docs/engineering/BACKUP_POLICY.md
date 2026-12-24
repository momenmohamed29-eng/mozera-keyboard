# MOZERA Backup Policy (review note 4 + allowlist fix)

## Decision

`android:allowBackup="true"` is kept, and the backup rules are an **explicit
allowlist**:

- `res/xml/backup_rules.xml` — Auto Backup for API 23–30 (`fullBackupContent`).
- `res/xml/data_extraction_rules.xml` — cloud backup and device transfer for
  API 31+ (`dataExtractionRules`).

Both files contain only `<include domain="sharedpref" path="liquid_glass_prefs.xml" />`.
No `<exclude>` entries are needed: in Android's backup schema, once at least
one `<include>` is declared, only included resources are eligible for backup.
Everything else is excluded by default, including future files added later.

## Android version compatibility

| Android version | Rule file used | Result |
|---|---|---|
| API 26–30 (minSdk 26) | `backup_rules.xml` (`fullBackupContent`) | only `liquid_glass_prefs.xml` backed up |
| API 31+ (targetSdk 34) | `data_extraction_rules.xml` (`dataExtractionRules`) | cloud backup + device transfer: only `liquid_glass_prefs.xml` |
| API 31+ when `dataExtractionRules` present | `fullBackupContent` ignored by the system | no duplicate/conflicting rule |

`allowBackup="true"` is required for Android Key Value Backup / device
transfer to run at all. Auto Backup only runs when the user enables Android
backup on the device.

## What is allowed

| Storage | Content | Backup? |
|---|---|---|
| `sharedpref/liquid_glass_prefs.xml` | Keyboard settings (language, layout, sound/haptics, theme, toggles) | **Yes (only this)** |
| `sharedpref/mozera_smart_clipboard.xml` | Clipboard text history, image index, consumed-chip keys | No |
| `sharedpref/mozera_saved_snippets.xml` | Saved snippets, folders, folder assignments | No |
| `sharedpref/mozera_personal_lexicon.xml` | Personal words, names, emails, phones (AES-GCM) | No |
| `sharedpref/mozera_next_words.xml` | Learned bigram word pairs | No |
| `files/clipboard-images/` | Imported clipboard images/screenshots | No |
| databases, external storage, any future file | — | No (not in allowlist) |

## Side effects (accepted for now)

1. A new phone gets keyboard settings back, but clipboard history, snippets,
   images, personal words and learned word pairs start empty.
2. Device-to-device transfer uses the same allowlist.
3. Local export/import for the excluded categories is still the open SYN-01
   requirement; it will be a separate explicit user action.
4. The personal lexicon is encrypted with a non-exportable AndroidKeyStore
   key, so backing it up would be useless as well as sensitive.

## Verification

- JVM test `BackupRulesAllowlistTest` parses both XML rule files and
  `AndroidManifest.xml` to assert the allowlist contains exactly
  `liquid_glass_prefs.xml` for sharedpref, no excludes/wildcards, and that the
  manifest wires both rule files.
- NOT VERIFIED ON DEVICE: real `adb shell bmgr backupnow` requires a device.
