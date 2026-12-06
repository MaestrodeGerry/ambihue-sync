# AmbiHue Sync

**Works with Philips Ambilight TVs and Philips Hue – runs directly on the TV.**
An Android TV app for Philips Ambilight TVs that mirrors the Ambilight colours to Philips Hue lights
via the Hue Entertainment API – for TVs where the built-in "Ambilight + Hue" feature is missing.

> **Unofficial project.** Not affiliated with, endorsed by or connected to Philips, TP Vision or Signify.
> "Philips", "Ambilight" and "Hue" are trademarks of their respective owners.

🇩🇪 [Deutsch weiter unten](#deutsch)

## How it works
- Lights are set up only in the **normal Hue app**: create an *Entertainment area* (Settings → Entertainment areas) with your lights and place them around the TV.
- The app runs in the background on the TV. **When you switch Ambilight on** (remote or Ambilight menu), the Hue lights follow the Ambilight. **Switch Ambilight off or turn off the TV** and Hue takes over again – the previous scene / light states are restored.
- Colours are read from the TV's local JointSPACE API (~25×/s) and streamed to the Hue bridge (DTLS, ~25 updates/s), with smoothing and scene-cut detection.
- Light strips wider than the TV: the picture is mapped onto the TV-wide part, the overhang carries the edge colour and fades out.
  **Strip calibration:** the TV shows coloured bands, you drag the strip's left and right end on your phone (also asymmetric)
  and the strip shows live which band lies above each of its sections.
- **Setup and settings happen on your phone:** the TV only shows a QR code. Scan it and a step-by-step assistant
  (served by the TV itself, no cloud) guides you through pairing the Hue Bridge, choosing the entertainment area,
  pairing the TV and fine-tuning light strips. Scan the same QR code later to change settings.

## Requirements
- Philips Android / Google TV with Ambilight (JointSPACE API v6, models ~2016+)
- Philips Hue Bridge (square, v2) and colour lights / gradient strips
- TV and bridge on the same network

## Install (sideload via ADB)
1. On the TV: Settings → System → About → click **Build** 7× to enable developer options.
   Then Settings → System → Developer options → enable **USB debugging** / **Network debugging**.
2. On your computer install ADB (`brew install --cask android-platform-tools` on macOS).
3. Download `AmbiHueSync.apk` from the [latest release](../../releases/latest).
4. Connect and install (accept the prompt on the TV):
   ```bash
   adb connect <TV-IP>:5555
   adb install -r AmbiHueSync.apk
   ```
5. Open **AmbiHue Sync** from the TV's app list and scan the QR code with your phone (same network).
   The assistant walks you through: Hue Bridge (press its button) → entertainment area → TV pairing (PIN shown on the TV)
   → light strips → test.

## Settings
| Setting | Meaning |
|---|---|
| Sync | *while Ambilight is on* (default), *always* (while the TV is on), *off* |
| Smoothing | fade time; higher = calmer |
| Brightness / Saturation | colour tuning |
| TV size | detected from the Philips model number (e.g. 55OLED810 → 55″ → 122 cm); change only if detection fails |
| Light strips | length detected from the Hue product (e.g. Hue gradient lightstrip = 2 m); fine-tune with **Align** |

## Security
The phone page is only reachable in your local network and every request needs the secret token contained in the QR code.

## Limitations
- Gradient light strips: the entertainment stream only offers 3 fixed sections, so AmbiHue Sync drives them through the
  normal Hue API with **5 colour points** instead (~5 updates/s, the bridge blends smoothly). Per-point brightness is not
  possible there, so strip ends beyond the TV carry the edge colour without fading.
- The TV's JointSPACE API is only *read*; writing Ambilight colours through it is slow (~4/s) and can crash the API service.
- TVs without bottom Ambilight LEDs: by default the part of a strip under the picture copies the top Ambilight colours column by column and the overhanging ends take the lowest side LEDs (selectable in *Align*: top + sides / whole picture / sides only).
- Strip mounted the other way round (cable on the right)? Use *Reverse direction* in *Align*.

## Build
GitHub Actions builds the APK on every push and attaches it to releases for `v*` tags.
Locally: open `android/` in Android Studio, or `gradle assembleRelease` with JDK 17 + Android SDK.

`prototype/` contains the original Python prototype (runs on a Mac/PC instead of the TV).

## Credits
TV pairing scheme based on the public [Pylips](https://github.com/eslavnov/pylips) project.

---

## Deutsch

**Philips Ambilight → Philips Hue, direkt auf dem Fernseher.**
Eine Android-TV-App für Philips-Ambilight-Fernseher, die die Ambilight-Farben über die Hue-Entertainment-Schnittstelle an Philips-Hue-Lampen überträgt – für Fernseher, bei denen „Ambilight + Hue“ fehlt.

> **Inoffizielles Projekt.** Nicht mit Philips, TP Vision oder Signify verbunden.

### So funktioniert's
- Die Lampen richtest du nur in der **normalen Hue-App** ein: Einstellungen → Entertainment-Bereiche → Bereich anlegen und Lampen um den TV platzieren.
- Die App läuft im Hintergrund auf dem TV. **Schaltest du das Ambilight ein**, folgen die Hue-Lampen dem Ambilight. **Ambilight aus oder TV aus** → Hue übernimmt wieder, die vorherige Szene wird wiederhergestellt.
- Weiche Übergänge, Szenenwechsel-Erkennung, Lightstrips breiter als der TV (Bild auf TV-Breite, Enden tragen die Randfarbe und blenden aus).
- **Strip-Kalibrierung:** Der TV zeigt Farbbänder, am Handy ziehst du linkes und rechtes Strip-Ende (auch versetzt), der Strip zeigt live, welches Band über welchem Abschnitt liegt.
- **Einrichtung und Einstellungen am Handy:** Der Fernseher zeigt nur einen QR-Code. Scannen, und ein Schritt-für-Schritt-Assistent
  (läuft direkt auf dem TV, keine Cloud) führt durch Hue Bridge, Entertainment-Bereich, TV-Kopplung und Lightstrip-Feinheiten.
  Später denselben QR-Code scannen, um Einstellungen zu ändern.

### Installation (per ADB)
1. Am TV: Einstellungen → System → Info → 7× auf **Build** klicken (Entwickleroptionen).
   Dann Einstellungen → System → Entwickleroptionen → **USB-Debugging** / **Netzwerk-Debugging** einschalten.
2. Am Computer ADB installieren (macOS: `brew install --cask android-platform-tools`).
3. `AmbiHueSync.apk` aus dem [neuesten Release](../../releases/latest) laden.
4. Verbinden und installieren (Abfrage am TV bestätigen):
   ```bash
   adb connect <TV-IP>:5555
   adb install -r AmbiHueSync.apk
   ```
5. **AmbiHue Sync** in der App-Liste des TVs öffnen und den QR-Code mit dem Handy scannen (gleiches WLAN).
   Der Assistent führt durch: Hue Bridge (Knopf drücken) → Entertainment-Bereich → TV koppeln (PIN vom Bildschirm) → Lightstrips → Test.

## License
MIT – see [LICENSE](LICENSE).
