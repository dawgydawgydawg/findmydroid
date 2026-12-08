# Find My Phone (Nextcloud app + Android companion)

Find a lost phone from your own Nextcloud: live location on a map, a full-volume siren that
ignores silent mode, lost mode with a message on the lock screen, and other Nextcloud users you
trust can help look. No Google services and no third-party push. Everything goes through Nextcloud.

```
nextcloud-app/findmyphone/   Nextcloud app (PHP, plain JS, Leaflet). Nextcloud 33–35.
android/                     Companion app for GrapheneOS / any Android 12+ (Kotlin, no Play services)
deploy.sh                    build the APK, bundle it into the Nextcloud app, install it in a Nextcloud on Kubernetes
```

## Get the APK

* **From GitHub:** download `findmyphone-<version>.apk` from the
  [latest release](https://github.com/dawgydawgydawg/findmyphone/releases/latest).
* **From your Nextcloud:** if the APK is bundled into the Nextcloud app (`deploy.sh` does this),
  *Add phone* shows a QR code that downloads it from `https://<your-nextcloud>/apps/findmyphone/apk`.

Release APKs are signed with one key, SHA-256 certificate digest
`1a332f2d2b489f7708d089f94ef0c670338557633ca1828199c111736d93e662` (check with `apksigner verify --print-certs`). An APK you build yourself
with a different key can't update one installed from a release: uninstall and pair again.

## Install the Nextcloud app

Copy `nextcloud-app/findmyphone` into your Nextcloud's `custom_apps/` (owned by the web server
user), then `occ app:enable findmyphone`. To offer the APK from Nextcloud, put it at
`custom_apps/findmyphone/apk/findmyphone.apk`. A shared cache (Redis/Valkey) is recommended
so a ring reaches the phone in about a second.

## How it works

* **Pairing.** *Add phone* in Nextcloud makes a device with a random 40-character token (only its
  SHA-256 is stored). The token goes to the phone once, in a `findmyphone://pair?api=…&token=…` link
  (QR code). The phone has no Nextcloud login. The token can only report location and fetch commands.
* **Reaching the phone.** The phone keeps a long-poll open (`GET /device/poll?wait=25`). A click on
  *Ring* sets a key in the shared cache (Redis/Valkey). The waiting request sees it within about 0.3 s and
  answers with the command (measured: 0.8 s from click to phone). Without a shared cache it falls
  back to checking the database every 2 s.
* **Battery saver** (switch in the phone app): no open connection, a check-in every 15 min
  (WorkManager). A ring can then take up to 15 min.
* **Heartbeat.** The phone sends a location every 15 min. *Locate live* makes it send every ~5 s
  for 10 min. *Lost mode* sends every 20 s until you turn it off.
* **Ringing.** A generated siren on the ALARM stream at max volume (works on silent/vibrate). It
  gets through Do Not Disturb if the app has DND access. It flashes the torch and vibrates, and shows
  a full-screen STOP over the lock screen (volume keys stop it too). It stops by itself after the
  chosen time, and puts volume, DND and torch back afterwards.
* **Helpers.** The owner adds Nextcloud users per phone. Helpers see the location and can ring,
  locate and use lost mode. The owner gets a Nextcloud notification when they do. Only the owner
  can rename, re-pair, delete or manage helpers. The user search follows the "share only with
  group members" setting.
* **Retention.** Hourly job: location history kept `history_days` (default 7), commands not
  picked up within 1 h expire, command log kept 30 days.

## Settings (occ)

```
occ config:app:set findmyphone history_days --value=14 --type=integer
occ config:app:set findmyphone tile_url --value='https://tiles.example/{z}/{x}/{y}.png'   # default: OpenStreetMap
occ config:app:set findmyphone tile_attribution --value='© OpenStreetMap contributors'
occ config:app:set findmyphone tile_proxy --value=false --type=boolean                    # default: true
```

Map tiles go through Nextcloud: the server fetches them from `tile_url` (OpenStreetMap by default)
and caches them in app data for 7 days (unused tiles are deleted after 60 days). The tile server
only sees your Nextcloud server, not the viewer's IP or which map area each user looks at.
`occ config:app:set findmyphone tile_proxy --value=false --type=boolean` makes browsers fetch
tiles from `tile_url` directly instead.

## Build and deploy

```
./deploy.sh            # build APK, bundle it, install into Nextcloud on Kubernetes (NS=nextcloud)
./deploy.sh --no-apk   # Nextcloud app only
```

Building the phone app needs JDK 21 and the Android SDK (platform 36):
`cd android && ./gradlew assembleRelease`. Release signing reads
`~/.config/findmyphone/signing.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`, PKCS12). Without it the release APK is built unsigned.

The APK is served by the app itself at `/apps/findmyphone/apk` (no login needed, so a fresh
phone can download it); the *Add phone* dialog shows it as QR code 1. Keep the signing key: a
phone app signed with a different key can't update in place (uninstall + pair again).
Bump `versionCode`/`versionName` in `android/app/build.gradle.kts` and `BuildConfigLite.VERSION`
for each phone release; bump `<version>` in `appinfo/info.xml` for each Nextcloud release
(then `occ upgrade` if Nextcloud asks for it).

## Phone setup (GrapheneOS)

1. Scan QR 1 → install (allow Vanadium to install apps).
2. Scan QR 2 or tap the link on the phone → *Pair*. If the camera only copies the link: open the
   app → *Paste pairing link*.
3. Work through the checklist in the app: notifications, precise location, **Allow all the
   time**, battery **Unrestricted**, full-screen alerts, optionally DND access.
4. If your Nextcloud is only reachable at home, set your VPN (e.g. WireGuard) to **Always-on** so
   the phone can be found away from home.
5. *Test ring*.

## License

AGPL-3.0-or-later (see `LICENSE`). Bundled: [Leaflet](https://leafletjs.com) 1.9.4 (BSD-2-Clause,
`nextcloud-app/findmyphone/licenses/leaflet-LICENSE`) and
[qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) 1.4.4 (MIT, header in
`js/qrcode.js`).
