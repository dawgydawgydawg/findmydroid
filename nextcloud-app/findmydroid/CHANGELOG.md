# Changelog

## 1.2.2 – 2026-12-10

### Added
- Links to the Find My Droid page in the Nextcloud app store, in the Android app (About) and in the
  Nextcloud sidebar.

## 1.2.1 – 2026-12-10

### Changed
- The Nextcloud app is code-signed with its Nextcloud app store certificate (first release for the
  app store). No changes to the Android app.

## 1.2.0 – 2026-12-08

### Added
- Android: a status card in Nextcloud colours (green connected, amber connecting, red not
  connected, blue battery saver), and a connection history box: connects and drop-outs, rings,
  live location, lost mode and locations sent, colour-coded, newest first, with *Clear history*.
  It stays on the phone (no coordinates, excluded from backups).
- Android: Nextcloud-blue header and buttons.

### Changed
- Android: the standby notification says *Connected to cloud.example.com* (your server) instead of
  *Ready*, and *Can't reach … Retrying…* while the server is out of reach.
- Android: the app shows *Connected* within seconds of starting instead of after the first 25 s
  wait; server errors show Nextcloud's message instead of raw JSON.

### Fixed
- Android 12: the phone now vibrates while ringing, and the notification checklist item no longer
  stays at ✗ (that permission only exists from Android 13).

## 1.1.1 – 2026-12-08

### Added
- Links to the project page, the APK and "Report a problem" at the bottom of the Nextcloud
  sidebar, and to the project page plus "Open this phone in Nextcloud" in the Android app. Store
  pages (F-Droid, Nextcloud app store) are added once the listings are live.
- Screenshots of the Android app (F-Droid listing and README).

### Fixed
- Android: dark status bar icons in light mode (they were white on white); the title is no
  longer shown twice; "Last contact: just now" in place of "0 minutes ago".

## 1.1.0 – 2026-12-08

### Changed
- Renamed to **Find My Droid** (app id `findmydroid`, Android package
  `io.github.dawgydawgydawg.findmydroid`). Phones paired with 1.0.0 need the new app and
  *Pair again*; location history is kept.

### Added
- Map tiles are fetched and cached by the Nextcloud server (`tile_proxy`, on by default), so the
  tile server never sees the viewer's IP or which area they look at, and browsers that send no
  Referer are no longer blocked by OpenStreetMap.
- When no APK is bundled, `/apps/findmydroid/apk` redirects to the latest GitHub release
  (`apk_url` setting).
- App store metadata, screenshots and a packaging script.

## 1.0.0 – 2026-12-08

- First release (as "Find My Phone"): live location, loud ring, lost mode with a message, helpers with notifications,
  dashboard widget, pairing by QR code, long-poll wake-up through Nextcloud only.
