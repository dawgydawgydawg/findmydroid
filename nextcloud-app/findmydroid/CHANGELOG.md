# Changelog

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
