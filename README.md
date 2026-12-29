# Dawarich

An unofficial [Dawarich](https://dawarich.app/) client for the Light Phone. It is not affiliated with Dawarich or The Light Phone.

The tool id is `com.jhellerstedt.dawarich`. The current version is in [`tool/lighttool.toml`](tool/lighttool.toml).

## What it does

You point the tool at your self-hosted Dawarich base URL (HTTP or HTTPS) and sign in by scanning a QR code, or by pasting the server URL and API key in **Settings** (gear, upper right). From the home screen you can:

- See the current GPS fix as a nearby street address when Dawarich reverse-geocoding works (coordinates as fallback); each home open shows `<updating …>` first (never the previous point or a stale cached LightOS fix), then a fresh Current GPS fix when ready, then ✅ after a successful continuous-tracking open-upload
- Home shows nearest places in **two preferred-tag sections** (2 places each) when Settings nearby tags are set; upward-arrow opens manual upload
- Places: filter with live tag suggestions above the keyboard; **+** stars/saves a place here; sync on the bottom bar
- Manually upload the current fix as a timeline point, with an optional note and comma-separated tags (live suggestions)
- Continuous tracking (on by default; Settings toggle): upload one point each time Home is shown after a fresh GPS fix is ready (≤50m, ≤15s old, wait up to 20s; no background lease yet). Stale cached fixes and the LightOS default location are never uploaded. Home location line gets ✅ only after that open-upload succeeds; tapping Home's Refresh button forces a fresh GPS fix and uploads a new point when signed in (even when continuous tracking is off)

Places are cached on the phone so the nearest list still opens offline. On the home screen the location fix and nearest preview refresh every **30 seconds** (`LocationHelper.HOME_POLL_INTERVAL`) to save battery and reverse-geocode traffic; Places and Upload still poll about every 2 seconds. There is no deep link into Light Directions; the tool shows address/coordinates and distance so you can open Directions yourself. The unofficial-client notice lives under **Settings → About**.

## What leaves the phone

The tool talks only to the Dawarich URL you enter. Requests send your API key as the `api_key` query parameter. Places you create and timeline points you upload go to that server.

The API key is stored on the phone, encrypted with the Android keystore. There is no analytics.

## Sign in with a QR code

Manual entry still works: Settings → Server URL, then Settings → API key.

To avoid typing the key on the phone, make a setup QR on your Mac and scan it:

1. In Dawarich, open **Account → API access** and copy the API key. You can also scan that page's QR on the phone instead of making a new one.
2. On the Mac, install `qrencode` if needed (`brew install qrencode`), then from this repo:

   ```bash
   scripts/make-setup-qr.sh --terminal https://dawarich.example.com
   ```

   The script prompts for the API key without echoing it (or reads `DAWARICH_API_KEY`). It writes `dawarich-setup-qr.png` and, with `--terminal`, draws the code in the terminal. For a LAN `http://` server, pass `--allow-http`. The key is never a command-line argument.

3. On the phone, tap **Scan QR** on the home screen when the tool is not configured, or **Settings → Scan QR**. Allow camera access and point the camera at the code.
4. The tool reads the server URL and API key, checks the connection, and saves them the same way manual entry does (API key encrypted on the phone). A bad QR or a failed connection shows a message and does not save.

The QR holds the API key. Delete the PNG after you scan it.

The setup code is JSON:

```json
{"type":"light-dawarich-setup","version":1,"url":"https://dawarich.example.com","apiKey":"..."}
```

Dawarich's own Account QR (`{"server_url":"...","api_key":"..."}`) is accepted too.

## HTTP vs HTTPS

Both schemes are allowed. The tool declares the `cleartext-http` capability so a LAN Dawarich on plain HTTP works. Prefer HTTPS when you have a certificate.

## Building

This checkout vendors [lightphone/light-sdk](https://github.com/lightphone/light-sdk) the same way [`light-zulip-tool`](https://github.com/jhellerstedt/light-zulip-tool) does. `sdkVersion` in [`gradle.properties`](gradle.properties) is the SDK a portal build will use.

```bash
scripts/sideload.sh              # debug APK, shared SDK dev key
scripts/sideload.sh release      # release APK
scripts/store-build-check.sh     # portal-shaped build, before you submit
```

`scripts/sideload.sh` builds, installs on a connected phone, and opens Dawarich. A release install uses `keystore.properties` when that file names a keystore, and the shared dev key otherwise:

```bash
keytool -genkeypair -v \
  -keystore "$HOME/keys/dawarich-release.jks" \
  -alias dawarich -keyalg RSA -keysize 2048 -validity 10000
cp keystore.properties.example keystore.properties
```

## Releases

A `v*` tag builds the release APK and attaches it to a GitHub Release. Bump `versionCode` and `versionName` in [`tool/lighttool.toml`](tool/lighttool.toml) first. The tag is `v` plus `versionName` (`versionName = "0.1.0"` becomes tag `v0.1.0`).

## Scaffold status

Still open:

- Confirm real GPS on a retail Light Phone (likely LightOS v592+)
- Dedicated Dawarich tags list API (today tags are collected from places)
- Background tracking / continuous lease (today: upload-once-on-open when tracking is on)
- Richer timeline batching while walking
- Portal submission polish

## Light SDK

SDK notes live under [docs/](docs/). Upstream merges land on `main` when this tool needs a newer SDK.
