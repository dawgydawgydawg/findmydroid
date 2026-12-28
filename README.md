# Find My Droid

<img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="Find My Droid" width="512">

Find a lost Android phone from **your own Nextcloud**: live location on a map, a full-volume siren
that ignores silent mode, lost mode with a message on the lock screen, and other Nextcloud users you
trust can help look. No Google services and no third-party push. Everything goes through Nextcloud.

It has two parts, and you need both:

| Part | What it is | Get it |
|---|---|---|
| **Nextcloud app** `findmydroid` | the web page you use to find the phone (Nextcloud 33–35) | [Nextcloud app store](https://apps.nextcloud.com/apps/findmydroid), or the `.tar.gz` from [releases](https://github.com/dawgydawgydawg/findmydroid/releases/latest) |
| **Android app** `io.github.dawgydawgydawg.findmydroid` | runs on the phone (Android 12+, no Google services needed, works on GrapheneOS) | F-Droid (pending), or `findmydroid.apk` from [releases](https://github.com/dawgydawgydawg/findmydroid/releases/latest) |

The Android app does nothing on its own: it needs a Nextcloud server with the Nextcloud app.

![The Find My Droid page in Nextcloud](screenshots/nextcloud-map.png)

| Before pairing | Pairing | Paired | Ringing (lock screen) |
|---|---|---|---|
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_setup.png" width="200" alt="The app before pairing"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_pair.png" width="200" alt="Pairing with a Nextcloud server"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_paired.png" width="200" alt="Paired: connection status and history"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_ringing.png" width="200" alt="Full-screen alert while ringing"> |

<img src="screenshots/nextcloud-add-phone.png" width="49%" alt="Adding a phone in Nextcloud"> <img src="screenshots/nextcloud-dashboard.png" width="49%" alt="The Nextcloud dashboard widget">

*Screenshots use made-up people, a demo server (cloud.example.com) and a public place.*

```
nextcloud-app/findmydroid/   Nextcloud app (PHP, plain JS, Leaflet)
android/                     Android app (Kotlin, no Play services)
fastlane/                    F-Droid store texts and images
tools/                       packaging (package-nextcloud.sh) and store image rendering
deploy.sh                    build the APK, bundle it into the Nextcloud app, install it in a Nextcloud on Kubernetes
```

## Install

**Nextcloud:** install *Find My Droid* from the [app store](https://apps.nextcloud.com/apps/findmydroid) (Apps → search “Find My Droid”), or extract `findmydroid-<version>.tar.gz`
into `custom_apps/` (owned by the web server user) and run `occ app:enable findmydroid`. A memory
cache (Redis/Valkey) is recommended so a ring reaches the phone in about a second.

**Phone:** in Nextcloud open *Find My Droid → Add phone*. QR code 1 downloads the APK (from
`apk/findmydroid.apk` inside the Nextcloud app if you bundled one, otherwise from the latest GitHub
release; set `apk_url` to change that). QR code 2 pairs the phone.

Release APKs are signed with one key, certificate SHA-256
`1a332f2d2b489f7708d089f94ef0c670338557633ca1828199c111736d93e662`
(check with `apksigner verify --print-certs`). The build is reproducible: F-Droid builds the app
from source, checks that it matches the APK on the GitHub release byte for byte, and then ships
that same signed APK. The GitHub and F-Droid builds are interchangeable and update each other.

## How it works

* **Pairing.** *Add phone* in Nextcloud makes a device with a random 40-character token (only its
  SHA-256 is stored). The token goes to the phone once, in a `findmydroid://pair?api=…&token=…` link
  (QR code). The phone has no Nextcloud login. The token can only report location and fetch commands.
* **Reaching the phone.** The phone keeps a long-poll open (`GET /device/poll?wait=…`). A click on
  *Ring* sets a key in the shared cache (Redis/Valkey). The waiting request sees it within about 0.3 s and
  answers with the command (measured: 0.8 s from click to phone). Without a shared cache it falls
  back to checking the database every 2 s.
* **Sleeping in between** (since 1.7.0). The phone sleeps while a call waits, and the answer wakes
  it. A call is held as long as the network in between allows: the phone starts at 25 s and works up
  to 280 s, and goes back a step when a held connection is cut (a reverse proxy that gives up after
  60 s keeps phones at 50 s; raise its read time-out to 300 s for `…/device/poll` to get the most out
  of it). An alarm wakes the phone if an answer is 30 s overdue (to the second when the app's battery use
  is set to *Unrestricted*, roughly otherwise). A command the phone has not answered
  is handed over again after 30 s, and the phone runs each command once.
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
  can rename, re-pair, delete or manage helpers. Finding and adding helpers uses Nextcloud's own
  people search, so all of the server's sharing rules apply (group-only sharing, user enumeration
  limits).
* **On the phone.** The app shows its connection status, and a *Connection history* of the last
  150 events (connects and drop-outs, rings, live location, lost mode, locations sent), colour-coded
  and newest first. The history stays on the phone: no coordinates, not in backups, *Clear history*
  wipes it. The standby notification reads *Connected to your-server*.
* **Battery log** (switch in the phone app, off by default). For finding out what costs power: in
  records of about an hour the app notes what it did (calls to Nextcloud, bytes, location fixes,
  processor time, wake lock) and what the phone's battery did meanwhile (charge used, deep sleep,
  screen on). *Show the battery log* has the last 24 hours; *Share the log* hands all of it to
  another app as text. It stays on the phone unless you share it: no locations, no server name, not
  in backups, about two weeks at most.
* **Retention.** Hourly job: location history kept `history_days` (default 7, `0` = keep only
  the last known position), commands not picked up within 1 h expire, command log kept 30 days.
  Location history is part of your database backups: choose `history_days` with that in mind.

## Security

The threat model and every defense are written up in [docs/security.md](docs/security.md). To
report a vulnerability privately, see [SECURITY.md](SECURITY.md). In short:
* **Pairing:**
  * Pairing codes expire after 1 hour.
  * The phone swaps its code for a fresh token as soon as it connects, and again every time its
    connection opens.
  * The owner is notified of every pairing.
* **Phone tokens:**
  * The server stores only hashes.
  * Guesses are throttled.
  * A token can only report for its own phone: no login, no files.
* **Password check:** Nextcloud asks for the password again before adding a phone, making a new
  pairing code, adding a helper or removing a phone. SSO accounts are exempt; their identity
  provider's policy applies.
* **Audit log:** pairing, helpers, ringing, tracking and lost mode go to Nextcloud's audit log.
  The `admin_audit` app records them only when Nextcloud's `loglevel` is `1` (info) or lower.
* **Server limits:**
  * map tiles: only from the admin's `tile_url`, local addresses refused unless allowed, images
    only, size-capped cache;
  * capped location reports per phone;
  * one open connection per phone.
* **The phone app:**
  * HTTPS with system certificate authorities only;
  * it checks every limit itself and refuses oversized answers;
  * no backups;
  * no device admin, SMS, microphone, camera, contacts or file access.

## Settings (occ)

```
occ config:app:set findmydroid history_days --value=14 --type=integer                     # 0 = no history, only the last position
occ config:app:set findmydroid tile_url --value='https://tiles.example/{z}/{x}/{y}.png'   # default: OpenStreetMap
occ config:app:set findmydroid tile_attribution --value='© OpenStreetMap contributors'
occ config:app:set findmydroid tile_proxy --value=false --type=boolean                    # default: true
occ config:app:set findmydroid tile_allow_local --value=true --type=boolean               # default: false (tile_url on your own network)
occ config:app:set findmydroid apk_url --value='https://…/findmydroid.apk'                 # default: latest GitHub release
```

Map tiles go through Nextcloud: the server fetches them from `tile_url` (OpenStreetMap by default)
and caches them in app data for 7 days (unused tiles are deleted after 60 days, and the cache is
kept under 20,000 tiles). A `tile_url` on a local or private address is refused unless
`tile_allow_local` is on. Only PNG, JPEG and WebP images up to 512 KB are accepted. The tile server
only sees your Nextcloud server, not the viewer's IP or which map area each user looks at.
`occ config:app:set findmydroid tile_proxy --value=false --type=boolean` makes browsers fetch
tiles from `tile_url` directly instead.

## Build and release

```
cd android && ./gradlew assembleRelease     # Android app; needs JDK 21 and the Android SDK (platform 36)
./tools/package-nextcloud.sh                # Nextcloud app archive → dist/findmydroid-<version>.tar.gz
./deploy.sh [--no-apk]                      # build, bundle the APK and install into Nextcloud on Kubernetes (NS=nextcloud)
```

Release signing reads `~/.config/findmydroid/signing.properties` (`storeFile`, `storePassword`,
`keyAlias`, `keyPassword`, PKCS12); without it the release APK is built unsigned.
`package-nextcloud.sh` signs the app for the Nextcloud app store when it finds the app key
(`~/.config/findmydroid/nextcloud/findmydroid.key`) and Nextcloud's certificate
(`nextcloud-app/findmydroid.crt`).

**A release:** bump `versionCode`/`versionName` in `android/app/build.gradle.kts` and `<version>`
in `appinfo/info.xml` (same version for both), add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
and a section in `nextcloud-app/findmydroid/CHANGELOG.md`, then push a tag `vX.Y.Z`. The *Release*
workflow builds the signed APK and the archive and publishes the GitHub release (needs the
`FMD_KEYSTORE_BASE64` and `FMD_KEYSTORE_PASSWORD` secrets, plus `NC_APP_KEY` for app store
signing). With an `NC_APPSTORE_TOKEN` secret (apps.nextcloud.com → Account → API token) it also
uploads the release to the Nextcloud app store; without it, upload by hand at
https://apps.nextcloud.com/developer/apps/releases/new with the `.tar.gz` URL and the contents of
its `.sig` file. F-Droid picks up new tags by itself and only publishes once the release APK is up,
so never edit a release APK by hand: F-Droid would no longer match it. Keep the build reproducible
(no timestamps, no machine-specific paths). To check before tagging, follow *F-Droid resubmission*
in BACKLOG.md.

## Phone setup

1. Scan QR 1 → install (allow the browser to install apps).
2. Scan QR 2 or tap the link on the phone → *Pair*. If the camera only copies the link: open the
   app → *Paste a pairing link*.
3. Allow what the app lists under "things to set up": notifications, precise location, **Allow all the
   time**, battery **Unrestricted**, full-screen alerts, optionally DND access.
4. If your Nextcloud is only reachable at home, set your VPN (e.g. WireGuard) to **Always-on** so
   the phone can be found away from home.
5. *Test ring*.

## License

AGPL-3.0-or-later (see `LICENSE`). Bundled: [Leaflet](https://leafletjs.com) 1.9.4 (BSD-2-Clause,
`nextcloud-app/findmydroid/licenses/leaflet-LICENSE`) and
[qrcode-generator](https://github.com/kazuhikoarase/qrcode-generator) 1.4.4 (MIT, header in
`js/qrcode.js`).

Fonts, in both apps, cut down to Latin characters: [Archivo](https://github.com/Omnibus-Type/Archivo) and a
subset of [IBM Plex Mono](https://github.com/IBM/plex) renamed "FMD Mono" ("Plex" is a reserved font name),
both under the SIL Open Font License 1.1 (see `LICENSES/`).
