# Buds Air7 — an unofficial control app for realme Buds Air7

> **Unofficial.** This is an independent, community project. It is not made, endorsed, sponsored or supported by realme or any of its affiliates. "realme" and "Buds Air7" are trademarks of their respective owner and are used here only to say which earbuds this app works with.

A sideloadable Android app that replaces **Realme Link** for everyday use with the realme Buds Air7.
No account, no ads, no tracking, and **no internet permission**: it only talks to your buds over Bluetooth.

<p align="center">
  <img src="art/store/01-home.png" width="19%" alt="Battery at a glance">
  <img src="art/store/02-noise.png" width="19%" alt="Noise control">
  <img src="art/store/03-eq.png" width="19%" alt="Equaliser">
  <img src="art/store/04-ctrl.png" width="19%" alt="Touch controls">
  <img src="art/store/05-setup.png" width="19%" alt="First-run setup">
</p>

## Install
Download `buds-air7-<version>.apk` from [Releases](../../releases/latest) and open it on your phone (allow "Install unknown apps" for your browser or file manager). Android 12 or newer.

## Features
- Battery for the left bud, right bud and case. When you use one bud, the other shows "Not in use".
- Noise control: Noise cancellation, Transparency and Off. Noise cancellation has four strengths: Smart (shows the level it picked), Max, Moderate and Mild.
- Enhance voices and wind noise reduction.
- Equaliser:
  - The four presets: Original sound, Serenade, Clear Bass and Deep Bass.
  - Custom profiles stored on the buds, with a six-band editor.
  - Bass, mid and treble fine-tuning.
- Spatial audio, Game mode, HD sound (LHDC), Volume boost, Dynamic audio.
- Touch controls for each bud and gesture, plus which modes the hold gesture cycles through.
- Dual-device connection, auto play/pause, auto-answer and Find my phone.
- **Home-screen widget**: battery plus one-tap Noise cancel, Transparency and Off.
- **Quick Settings tile**: tap to cycle the noise mode.
- Refreshes battery and mode on its own when the buds connect.
- **First-run setup**: Bluetooth permission, turning Bluetooth on, and pairing from inside the app (Android's companion-device pop-up, no location permission), or picking between several pairs.
- **Material You**: the app and widget take their colours from your wallpaper and follow light/dark mode.

## Battery use
- No background service, no polling, no wake locks. The widget has `updatePeriodMillis=0`.
- The Bluetooth control channel opens only while the app is on screen or for a moment when you tap the tile or widget. It closes after 20 s idle.
- The release APK is about 400 KB (R8-shrunk, framework views only, no AndroidX).

## Build
JDK 17 and an Android SDK (compileSdk 35):

```sh
./gradlew assembleRelease   # app/build/outputs/apk/release/app-release.apk
```

The release build is signed with the debug key so you can sideload it. Close (force-stop) Realme Link while using this app, because only one app can hold the buds' control channel.

## How it works
The buds speak a small binary protocol over classic Bluetooth RFCOMM (SPP).
[PROTOCOL-NOTES.md](PROTOCOL-NOTES.md) documents every command. They were worked out from Bluetooth HCI captures of Realme Link, using `tools/decode_btsnoop.py`.

Not affiliated with realme. "realme" and "Buds Air7" are trademarks of their owner. Icons and renders were generated for this project.

## Disclaimer
- **Not affiliated with realme.** realme, Buds Air7, Realme Link and related names and logos are trademarks of their respective owner. They are used only to describe compatibility. The earbud artwork and icons in this app are original illustrations, not realme's product photos.
- **How the protocol was learned.** The control protocol was worked out for interoperability by observing Bluetooth traffic between a phone and earbuds the author owns. No realme app code was decompiled, copied or redistributed. [Gadgetbridge](https://gadgetbridge.org/) was used only as a cross-reference, and none of its code is included.
- **Use at your own risk.** The app sends only the same settings commands the official app sends and cannot update firmware. It is still provided "as is", without warranty of any kind (see the licence). The author is not responsible for any damage to devices, data loss or voided warranties.
- **Privacy.** The app has no internet permission, no analytics and no accounts. Nothing leaves your phone.

If you represent realme and have a concern about this project, please open an issue and it will be addressed promptly.

## Licence
[MIT](LICENSE) © 2026 Dhaval Soni
