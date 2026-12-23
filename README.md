# liquid-glass-keyboard (MOZERA)

Android Liquid Glass keyboard with multi-layout support, live translation, smart clipboard, and voice typing.
كيبورد أندرويد بتصميم Liquid Glass مع تخطيطات متعددة، ترجمة فورية، حافظة ذكية، وكتابة صوتية.

## Features / المزايا

- **Layouts**: English QWERTY + standard Arabic (`ض ص ث ق ف غ ع ه خ ح ج` / `ش س ي ب ل ا ت ن م ك ط` / `ذ ء ؤ ر ى ة و ز ظ د`), ascending number row `1..0` (Arabic-Indic `١..٠`), `؟123`/`?123` per language.
- **Bottom row (Gboard)**: symbols · globe · space · comma (plain) · emoji · period · enter.
- **Suggestions**: frequency-ranked 50k offline dictionaries per language, per-word script detection, personal lexicon (emails learned with digits by default), clipboard fallback chip, 45ms coalesced refresh (no typing lag).
- **Liquid Glass**: AGSL per-key shader (rim, glare, pressed lens, dark edge band), cross-window blur (`glass_blur` 0–80), transparency slider, spring press (honors `reduced_motion`).
- **Quick settings (✨)**: one-handed dock, split mode, haptics, translation, clipboard, voice, settings — with horizontal scroll.
- **One-handed / split**: dock left/right at 74% with restore chevron; split rows with a 28dp center gap.
- **Translation**: manual-only composer (ترجمة button), language pickers, retry.
- **Smart clipboard**: history, images, search, folders, pin, edit — enabled by default.
- **Voice**: password-field-only gating (works in search boxes), permission handoff.
- **Settings**: Gboard-style cards with icon chips, sliders, feel-test row, live full-size preview.
- **Floating keyboard**: drag, size cycle, dock.

## Build / البناء

```bash
export ANDROID_HOME=$HOME/android-sdk ANDROID_SDK_ROOT=$HOME/android-sdk
export GRADLE_OPTS="-Xmx380m -XX:MaxMetaspaceSize=400m -XX:+UseSerialGC -XX:+UseCompressedOops -Dfile.encoding=UTF-8"
gradle assembleDebug          # downloads the50k word lists on first run
gradle testDebugUnitTest      # policy/codec/engine suites
```

Branch: `dev/keyboard-foundation` in `momenmohamed29-eng/mozera-keyboard`.
