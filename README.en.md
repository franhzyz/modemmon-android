# ModemMon — modem and router monitor for OpenWrt

[Русский](README.md) | **English**

Android app for aiming the antenna, monitoring the modem and managing an
OpenWrt router (tested with Foxconn T99W175, Snapdragon X55, QMI, OrangePi Zero3).

## Screenshots

| Signal monitor | RSRP (antenna aiming) |
|---|---|
| ![Monitor](docs/screenshots/monitor.png) | ![RSRP](docs/screenshots/rsrp.png) |

## Features

- Signal monitor: SINR/RSRP/RSRQ/RSSI, graphs, peak signal
- **Parking-sensor sound** (sound setting): while aiming the antenna, the beep
  gets faster the closer you get to the peak + vibration (enable in app options)
- Channels: carry the traffic through the chosen modem in one tap (the higher-priority
  modems are turned off and stay off), or turn a single modem on or off — through the
  engine, with no metric changes and no network restart
- Speed test (Yandex.Internetometer) from the router over the selected channel
- Forkop: status, dashboard, section test, diagnostics, section/link editor
- SMS · USSD · AT commands, cells/bands
- Network: interfaces, Wi-Fi, routes, DHCP, DNS, firewall
- VPN (WireGuard/AmneziaWG), services, UCI config, terminal, files, Wake-on-LAN

## Requirements

The app uses two independent parts:

- **Modem engine** — `medvemodem`, `luci-app-medvemodem` and related packages
  from [Medvedolog/medvemodem](https://github.com/Medvedolog/medvemodem).
  They provide the `medvemodem` ubus object and channel control. This is all the
  app needs: modem data is read through the engine (engine r58 or newer, with the
  `medvemodem-app` login).
- **Our package `modem-telemetry`** — optional. Needed only for the administrator
  mode (rpcd group `modemmon-admin` and `mmterm` for the terminal) and for the
  fallback source `/cgi-bin/modem-telemetry` (schema v2, token-protected).
  It is attached to [this repository's releases](https://github.com/franhzyz/modemmon-android/releases);
  it is not included in the Medvedolog archives.

## Connection and access

The app **installs nothing on the router** — no ACLs, no scripts, no CGI.

- **Main login — `medvemodem-app`.** In LuCI: MedveModem → Settings → Notifications →
  "Phone app" → "Enable access". The router creates a separate rpcd login with a
  random password and shows the code
  `{"medvemodem":1,"url":"http://192.168.1.1","user":"medvemodem-app","password":"…"}`.
  In the app: Options → "Router login" → "Scan the QR code from LuCI" (camera; the camera
  permission is requested on the first tap) — the code is filled in and the login starts;
  or paste/type the code. If the code carries a non-app login (e.g. root), the app does not
  sign in silently: it opens administrator mode with a separate confirmation. This login
  gives the modem only: signal, cells, antennas, SMS, USSD, bands, turning modems on
  and off and the speed test; AT commands if the checkbox is ticked in LuCI. No shell, no
  files, no network restarts.
- **Administrator mode (root)** is off by default and is enabled manually in the
  same place, with a warning. It is needed only for the administrator sections:
  Terminal, Files, Network, Wi-Fi, Services. **It is full administrator access, the
  equivalent of root**: the rpcd group `modemmon-admin` from the `modem-telemetry`
  package allows `file exec` on `/bin/sh`, `mmterm`, `/etc/init.d/*`, `sysupgrade` and
  writes to `/etc/config/*` — it restricts nothing, it is what the administrator mode
  runs on. Without the package these sections show a hint instead of data. Isolation
  comes from the `medvemodem-app` login alone: signed in with it, the app gets neither a
  shell nor files. The root password is not stored until you
  tick "Remember root password"; stored passwords and tokens are encrypted with an
  Android Keystore key and are excluded from backups.
- Over `http://` the password travels in plain text — the app warns about it and
  uses `http://` with local network addresses only. For `https://` the router
  certificate is pinned on first login (reset with the button in the login card).
- `/cgi-bin/modem-telemetry` is closed: it answers only with the token
  `modem-telemetry.main.token`. The app does not need it — it is a fallback
  source; the token is copied into the profile with a button in administrator mode.

## Installing packages on the router

The script [`openwrt/install-modemmon.sh`](openwrt/install-modemmon.sh) installs
Medvedolog's packages and detects the architecture and OpenWrt version itself:

```sh
sh install-modemmon.sh
```

Our `modem-telemetry` package (signed — the release also carries the public key):

```sh
curl -o /etc/apk/keys/modemmon-apk-pub.pem <release-url>/modemmon-apk-pub.pem   # once per router
apk add ./modem-telemetry-2.8.0-r2.apk
```

A build without a key (until the `APK_SIGN_KEY` secret is set in the repository) is
installed as before: `apk add --allow-untrusted ./modem-telemetry-<version>.apk`.

When upgrading from previous versions, the package removes the files that older
app versions (before 2.8) copied to the router themselves:
`/usr/share/rpcd/acl.d/modemmon.json` and `/usr/bin/mmterm`.

`modem-telemetry` is built as `arch=noarch`: the same APK works on
aarch64_cortex-a53, aarch64_generic and x86_64, on OpenWrt 24.10 and 25.12.
Architecture-named archives are only aliases containing the same APK.

## Installing the app

Download the APK from [releases](https://github.com/franhzyz/modemmon-android/releases)
and install it on your phone. Alpha/test build.

## Languages

The app is bilingual: Russian and English. Switch in Options → "Language".

## Feedback

The app is under development — **send feedback and feature requests**:
what you would like to see, what is inconvenient, what to add.
Use [Issues](https://github.com/franhzyz/modemmon-android/issues) —
frequently requested items go into upcoming versions.

## Building from source

```sh
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`
