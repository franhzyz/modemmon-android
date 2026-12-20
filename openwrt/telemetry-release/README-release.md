# ModemMon telemetry — release assets

`modem-telemetry-<version>.apk` is **our** OpenWrt package. Since 2.8.0 it ships:

- `/usr/bin/modem-telemetry.sh` — the collector (schema v2), run by the CGI;
- `/www/cgi-bin/modem-telemetry` — the fallback data source, **closed by default**:
  it answers only with the token from `modem-telemetry.main.token` sent in the
  header `Authorization: Bearer <token>`. The token is never accepted in the URL
  (`?token=`): query strings end up in access logs and debug dumps. The app stores
  the token in its profile after you press the button in the administrator card, or
  create it yourself:
  `uci set modem-telemetry.main.token="$(tr -dc a-f0-9 </dev/urandom | head -c 32)"; uci commit modem-telemetry`;
- `/usr/share/rpcd/acl.d/modemmon-admin.json` — rpcd group for the app's opt-in
  administrator mode (root login only). It is **full administrator access, the
  equivalent of root**: `file exec` on `/bin/sh`, `mmterm`, `/etc/init.d/*`,
  `sysupgrade` and writes to `/etc/config/*`. It restricts nothing — isolation comes
  from the engine's own `medvemodem-app` login, which never gets this group;
- `/usr/libexec/modemmon/mmterm` — the terminal backend.

The app itself (Android 2.8 / iOS 2.x) reads the modem through the MedveModem
engine under the `medvemodem-app` login and installs nothing on the router.

The APK metadata is `arch=noarch`: the same package works on  
`aarch64_cortexa53`, `aarch64_generic` and `x86_64`, on OpenWrt 24.10 and 25.12.  
The archives named for a specific architecture are compatibility aliases: each  
contains the same `noarch` APK, so users can pick the archive that matches their  
router without guessing.

These files are **not** `medvemodem`. The `medvemodem-*.tar.gz` archives in the  
existing GitHub releases contain Medvedolog's engine packages  
(`medvemodem`, `luci-app-medvemodem`, `medvemodem-bot`, lpac/uqmi) and must keep  
that name.

Install (signed package — the release also carries the public key `modemmon-apk-pub.pem`):

```sh
curl -o /etc/apk/keys/modemmon-apk-pub.pem <release-url>/modemmon-apk-pub.pem   # once per router
apk add ./modem-telemetry-2.8.0-r1.apk
```

A release built without the `APK_SIGN_KEY` secret has no public key and needs
`apk add --allow-untrusted ./modem-telemetry-<version>.apk` (2.6.1 and older assets).

Verify:

```sh
sha256sum -c SHA256SUMS.txt
```

