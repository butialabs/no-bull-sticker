<p align="center">
  <img src="fastlane/metadata/android/en-US/images/icon.png" width="112" alt="No Bull Sticker icon">
</p>

<h1 align="center">No Bull Sticker</h1>

<p align="center">
  A sticker maker for WhatsApp with no account, no ads and no internet access.
</p>

<p align="center">
  <img src="tools/store/screenshots/en-US/1_packs.png" width="200" alt="Packs">
  <img src="tools/store/screenshots/en-US/3_editor.png" width="200" alt="Editor">
  <img src="tools/store/screenshots/en-US/4_cutout.png" width="200" alt="Cut-out">
  <img src="tools/store/screenshots/en-US/5_sticker.png" width="200" alt="One sticker">
</p>

## Features

- Cut-outs from photos, automatic or by hand
- Animated stickers from videos and GIFs
- Text, emoji, decorations, borders and sounds
- Import from WhatsApp, `.wastickers` and `.nbs` files
- Tools to merge, move and reorder, and to find repeated stickers
- English and Brazilian Portuguese

## Install

Requires Android 8.0 or newer.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/butialabs/no-bull-sticker"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" height="60" alt="Get it on Obtainium"></a>

You can also download the APK from [Releases](../../releases).

## Building

You need JDK 17 or newer and the Android SDK (API 36).

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug   # run before opening a pull request
./gradlew connectedDebugAndroidTest     # needs a phone or emulator
```

## The `.nbs` format

A ZIP file with the `.wastickers` layout, plus sounds and a cover:

| Entry | Content |
|---|---|
| `title.txt`, `author.txt` | pack name and creator |
| `tray.png` | keyboard icon |
| `01.webp`, `02.webp`… | stickers, in order |
| `01.opus` or `01.m4a`… | sound of the sticker with that number (optional) |
| `cover.txt` | number of the cover sticker |

## Security

Report vulnerabilities [privately](../../security/advisories/new), not in a public issue.

## License

[GPL-3.0-or-later](LICENSE).

Copyright © Butiá Labs and contributors. Bundled fonts, emoji and the cut-out model have
[their own licenses](app/src/main/assets/credits.md). See also the [privacy policy](PRIVACY.md).

WhatsApp is a trademark of its owner, who has no part in this project.
