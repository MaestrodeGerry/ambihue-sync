# ambihue – Philips Ambilight → Philips Hue

Mirror the Ambilight colours of a Philips Android/Google TV onto Philips Hue lights,
using the Hue **Entertainment** streaming API (smooth, ~25 updates/s).
Works on recent Philips TVs where the built-in "Ambilight + Hue" menu is missing.

> Status: Mac prototype. A TV-side app (no Mac needed) is planned.

## Requirements
- Philips Android / Google TV with JointSPACE API v6 (most models 2016+), on the same network
- Philips Hue Bridge (v2, square) with at least one colour light
- macOS (or Linux) with Python 3.9+ and OpenSSL 3
  - macOS: `brew install python openssl@3`

## Install
```bash
git clone https://github.com/<you>/ambihue.git
cd ambihue
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
```

## Set up the Hue app first
Hue app → Settings → **Entertainment areas** → New area → type "TV" →
choose your lights → drag them to where they stand relative to the TV → save.

## Pair (once)
```bash
.venv/bin/python ambihue.py setup
```
1. The TV is found automatically (or pass its IP: `ambihue.py setup 192.168.1.50`).
   A 4-digit PIN appears on the TV – type it in (you have 60 s).
2. Press the round link button on the Hue bridge when asked.
3. Pick your entertainment area.

Credentials are stored locally in `tv_credentials.json` / `hue_credentials.json` (git-ignored, chmod 600).

## Run
```bash
.venv/bin/python ambihue.py run
```
Ctrl+C stops streaming and hands the lights back to the Hue app.

## Configuration (`config.json`, changes apply live while running)
| key | default | meaning |
|---|---|---|
| `fps` | 25 | update rate to Hue |
| `smoothing_ms` | 300 | fade time constant; higher = calmer |
| `scene_cut` | 0.35 | colour jump that counts as a scene change (fades 4x faster) |
| `spread` | 0.3 | spatial blur between Ambilight zones |
| `brightness` / `saturation` / `gamma` | 1.0 | colour tuning |
| `source` | auto | `processed` (Ambilight output) or `measured` (raw picture edges, works with Ambilight off) |
| `bottom_fill` | top | TVs without bottom LEDs: take bottom colours from the top columns (`top`) or blend the corners (`sides`) |
| `right_zero_at_bottom`, `top_zero_at_left` | true | flip zone order if colours appear mirrored |
| `lights` | {} | per-light geometry by Hue light name, see below |

Light strip wider than the TV, e.g. a 2 m gradient strip under a 1.2 m wide TV:
```json
"lights": { "Sideboard": { "strip_length_m": 2.0, "image_span_m": 1.2, "edge_fade": true, "v": -1.15 } }
```
The picture is mapped onto the middle 1.2 m; the overhang carries the edge colour and fades out.
Note: the Hue bridge streams gradient strips in a fixed number of channels (often 3), which limits resolution.

## How it works
- TV: `GET https://TV:1926/6/ambilight/processed` (digest auth after PIN pairing) → 3 left / 7 top / 3 right zones.
- Each Hue channel position (x = left/right, z = down/up) is mapped to the nearest Ambilight zones.
- Colours are streamed via DTLS 1.2 PSK (UDP 2100, HueStream v2) to the bridge.

## Known TV quirks (55OLED810)
- Writing Ambilight colours via JointSPACE is limited to ~4 updates/s – this project only *reads*.
- Hammering the TV API with writes can crash its API service until the TV is restarted.
