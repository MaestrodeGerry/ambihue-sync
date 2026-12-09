# AmbiHue Sync

**Your Philips Ambilight, extended to your Philips Hue lights – running right on the TV.**

AmbiHue Sync is a small Android TV app for Philips Ambilight TVs. It reads the Ambilight colours on the TV
and streams them to the Hue lights around it. No PC, no hub, no cloud.

<p align="center"><img src="docs/screenshots/tv-ready.jpg" width="720" alt="TV screen: All set"></p>

## Features
- **Follows Ambilight.** Switch Ambilight on and your Hue lights join in. Switch it off (or the TV) and Hue
  takes over again, restoring the scene you had before.
- **Set up on your phone.** The TV only shows a QR code. Scan it and a step-by-step assistant, served by the TV
  itself, walks you through everything.
- **Uses your Hue setup.** Which lights take part and where they stand comes from an *Entertainment area* in the
  Hue app. The only thing the app asks is your TV size, prefilled from the model number.
- **Gradient light strips** get several colours along their length and are centred under the TV automatically.
  Choose *Fast* (quick response, 3 segments via the entertainment stream) or *Precise* (5 colour points, slower).
- Smooth fades, fast reaction to scene cuts, ~25 updates per second.

## Requirements
- Philips Android TV / Google TV with Ambilight
- Philips Hue Bridge (square model) with colour lights or gradient light strips
- An Entertainment area in the Hue app (the assistant shows you how)
- TV, bridge and phone on the same network

## Install
1. On the TV, enable developer options: *Settings → System → About →* click **Build** 7 times.
   Then turn on **USB debugging** / **Network debugging** under *Settings → System → Developer options*.
2. Install ADB on your computer (macOS: `brew install --cask android-platform-tools`).
3. Download `AmbiHueSync.apk` from the [latest release](../../releases/latest) and install it:
   ```bash
   adb connect 192.168.1.50:5555
   adb install -r AmbiHueSync.apk
   ```
   Use your TV's IP address and accept the prompt on the TV.
4. Open **AmbiHue Sync** from the TV's app list.

## Setup
The TV shows a QR code. Scan it with your phone and follow the steps.

<p align="center"><img src="docs/screenshots/tv-welcome.jpg" width="720" alt="TV screen: Welcome, scan the QR code"></p>

| Welcome | 1 · Hue Bridge | 2 · Entertainment area |
|:-:|:-:|:-:|
| <img src="docs/screenshots/phone-1-welcome.png" width="240"> | <img src="docs/screenshots/phone-2-bridge.png" width="240"> | <img src="docs/screenshots/phone-3-area.png" width="240"> |
| What you need | Press the button on the bridge | Pick the area – with a guide for the Hue app |

| 3 · Pair the TV | 4 · TV size | 5 · Try it out |
|:-:|:-:|:-:|
| <img src="docs/screenshots/phone-4-tv-pairing.png" width="240"> | <img src="docs/screenshots/phone-5-tv-size.png" width="240"> | <img src="docs/screenshots/phone-6-test.png" width="240"> |
| Enter the code shown on the TV | Prefilled from the model number | Switch Ambilight on |

## Usage
Just use Ambilight as usual – the Hue lights follow it while it is on.
To change settings later, open the app on the TV and scan the same QR code.

<p align="center"><img src="docs/screenshots/phone-7-settings.png" width="240" alt="Settings"></p>

Settings: sync *with Ambilight* (default), *always* or *off*, light strip *Fast* / *Precise*, brightness,
entertainment area, TV size and re-pairing.
The phone page is only reachable in your home network and needs the secret token from the QR code.

## Build from source
GitHub Actions builds the APK on every push and attaches it to releases for `v*` tags.
Locally: open `android/` in Android Studio, or run `gradle assembleRelease` with JDK 17 and the Android SDK.

## Credits
TV pairing scheme based on the public [Pylips](https://github.com/eslavnov/pylips) project.

## License
MIT – see [LICENSE](LICENSE).

---
<sub>Unofficial project, not affiliated with or endorsed by Philips, TP Vision or Signify.
Philips, Ambilight and Hue are trademarks of their respective owners.</sub>
