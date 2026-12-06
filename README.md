# AmbiHue Sync

**Philips Ambilight → Philips Hue, running directly on the TV.**
An Android TV app for Philips Ambilight TVs that mirrors the Ambilight colours to Philips Hue lights
via the Hue Entertainment API – for TVs where the built-in "Ambilight + Hue" feature is missing.

> **Unofficial project.** Not affiliated with, endorsed by or connected to Philips, TP Vision or Signify.
> "Philips", "Ambilight" and "Hue" are trademarks of their respective owners.

🇩🇪 [Deutsch weiter unten](#deutsch)

## How it works
- Lights are set up only in the **normal Hue app**: create an *Entertainment area* (Settings → Entertainment areas) with your lights and place them around the TV.
- The app runs in the background on the TV. **When you switch Ambilight on** (remote or Ambilight menu), the Hue lights follow the Ambilight. **Switch Ambilight off or turn off the TV** and Hue takes over again – the previous scene / light states are restored.
- Colours are read from the TV's local JointSPACE API (~25×/s) and streamed to the Hue bridge (DTLS, ~25 updates/s), with smoothing and scene-cut detection.
- Light strips wider than the TV: the picture is mapped onto the TV-wide middle, the overhang carries the edge colour and fades out.
- Settings on the TV or from your phone's browser (address shown in the app).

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
5. Open **Ambilight + Hue** from the TV's app list and follow steps 1–3:
   pair the Hue Bridge (press its button), pick the entertainment area, pair the TV (enter the PIN shown on screen).

## Settings
| Setting | Meaning |
|---|---|
| Sync | *while Ambilight is on* (default), *always* (while the TV is on), *off* |
| Smoothing | fade time; higher = calmer |
| Brightness / Saturation | colour tuning |
| TV width | width of the TV picture in cm |
| Length per light | for strips wider than the TV (e.g. 200 cm under a 122 cm TV) |

## Limitations
- Hue streams gradient strips in a fixed number of channels set by the bridge (often 3).
- The TV's JointSPACE API is only *read*; writing Ambilight colours through it is slow (~4/s) and can crash the API service.
- TVs without bottom Ambilight LEDs: the bottom row is estimated from the picture columns at the top edge.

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
- Einstellungen am TV oder im Handy-Browser (Adresse steht in der App).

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
5. **Ambilight + Hue** in der App-Liste des TVs öffnen und die Schritte 1–3 ausführen:
   Hue Bridge koppeln (Knopf drücken), Entertainment-Bereich wählen, Fernseher koppeln (PIN vom Bildschirm eingeben).

## License
MIT – see [LICENSE](LICENSE).
