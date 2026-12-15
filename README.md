# Gryboard

Personal Android keyboard, built because Microsoft SwiftKey sucks: autocorrect that fights you, lag, AI bloat, a dead GIF library, no custom emoji or stickers, and a clipboard that forgets.

Gryboard is a fork of [HeliBoard](https://github.com/Helium314/HeliBoard) by Helium314, itself based on AOSP / OpenBoard. Full credit to upstream for the typing shell, prediction engine, and privacy-first design (no internet permission, 100% offline). This fork is personal-use tuning on top of that foundation.

## What this fork changes (v0.1.0)

- App name Gryboard, package `com.grimm.keyboard`, arm64-v8a only
- English-only dictionaries (en-US + en-GB); 16 other language dictionaries removed
- White monochrome day theme, true-black night theme
- Gentle autocorrect: confidence threshold halved vs upstream, aggressive autocorrection off, so it stops fighting your typing
- Everything else is upstream HeliBoard: QWERTY + symbols + emoji, suggestion strip, clipboard history, one-hand/split mode, full settings

## Roadmap

- v0.2 Prediction tuning: slang/abbreviation seed, revert-on-backspace learning, aggressiveness slider
- v0.3 GIF + stickers: multi-source GIF search (Klipy, anime reaction databases like nekos.best, local library), near-unlimited GIF/clipboard history, Discord-style custom emoji/sticker packs with `:shortcodes:`, animated GIF stickers
- v0.4 Myu harness: consent-gated backend so Myu (personal AI) can type into the focused field directly instead of manual tapping, with visible indicator, auto-off timer, password-field refusal, and audit log

## Install

1. Download `Gryboard-0.1.0.apk` from Releases and install it (allow unknown apps).
2. Settings → System → Languages & input → On-screen keyboard → enable Gryboard.
3. Set Gryboard as the default input method. Keep your old keyboard installed as fallback.

Note: v0.1.0 is untested on device beyond build verification. Daily-drive at your own pace.

## Build

Gradle does not run on the build VM, so releases are built with a manual pipeline (`build-kb.sh`: aapt2, kotlinc, d8, NDK native lib, zipalign, apksigner). Upstream Gradle build files are kept intact.

## License

GPL-3.0, same as upstream HeliBoard. See `LICENSE`. Portions from AOSP/OpenBoard under Apache-2.0 (`LICENSE-Apache-2.0`). Source is shared here per GPL.
