# Changelog

## 1.7.0 – 2026-12-27

The phone app uses far less battery in instant mode. Five days of the battery log from a Pixel 8 Pro
showed where it went: the app never let the phone sleep (0 % of the time in deep sleep), and it asked
Nextcloud again every 25 seconds, which keeps the mobile modem busy. With the screen off the whole
phone drew about 70 mA on Wi-Fi and about 160 mA on mobile data.

### Changed
- Android: **the phone sleeps while it waits for Nextcloud.** The app no longer keeps the processor
  awake all the time. A call to Nextcloud waits, the phone sleeps, and the answer wakes it, so a ring
  still arrives within a second or two. The processor is kept awake only while there is work: sending
  a call, a location fix, ringing, live sharing, lost mode.
- Android and Nextcloud: **a waiting call is held much longer**, up to 280 seconds instead of 25
  (the server's limit went from 30 to 300). The phone finds the longest wait that works by trying:
  25, 50, 100, 170, 280 seconds, one step up after three good calls. If a reverse proxy or a mobile
  network cuts a held connection, the phone goes back one step and stays under that wait for half a
  day. With an older server the phone stays at 30 seconds.
- Android: an alarm stands behind every waiting call. If no answer has come 30 seconds after it was
  due, the phone is woken, cuts the call off and starts a new one. If answers come late even with the
  shortest wait, sleeping does not work on that phone or network: the app then keeps the phone awake
  for a while (2 hours, longer each time it happens again), as every earlier version always did, and
  says so in the connection history.
- Android: when the network changes (Wi-Fi to mobile data or back) the connection is rebuilt at once
  instead of after a time-out.
- Android: with no connection, tries are spaced out up to 5 minutes (was 1 minute), since each one
  now wakes the phone; a network coming back still reconnects at once. A report that could not be
  sent is tried again after 5 seconds, then less and less often (up to 2 minutes), not every 5 seconds.
- Android: switching *Instant response* off or on takes effect at once, not when the current call ends.
- Nextcloud: a phone stays shown as *Online* all through a long wait.

### Fixed
- **A command no longer gets lost when its answer does not reach the phone.** The server used to
  count a command as delivered the moment it sent it, also into a connection that had died unnoticed.
  It now hands a command over again after 30 seconds until the phone has answered it; the phone runs
  each command once, however often it receives it. *Stop ringing* also cancels a ring the phone was
  given but has not answered.
- Nextcloud: a waiting call that the same phone replaced with a newer one no longer takes waiting
  commands with it.
- Android: a call that was still waiting when the service stopped could take a command with it.
- Android, battery log: a charger that cuts in and out every few seconds (a wireless pad, a loose
  cable) made a record every two seconds and pushed the real ones out of the log. A record that has
  only just begun is now relabelled instead.

### Added
- Android, battery log: a *Waiting* line (how long a call is held on average, how many answers came
  late, how many calls broke off) and the columns `poll_wait_s`, `poll_late`, `poll_cut`.

### For admins
- To let phones use the longest wait, the reverse proxy in front of Nextcloud must not cut a request
  to `…/apps/findmydroid/device/poll` before about 300 seconds (nginx: `proxy_read_timeout`,
  `fastcgi_read_timeout`; Apache: `ProxyTimeout`). Nothing breaks with a shorter limit: phones settle
  on the wait below it (50 seconds under the common 60-second default).
- A waiting phone holds one PHP worker, as before: phones used to ask again at once every 25 seconds.

## 1.6.0 – 2026-12-19

A battery log in the Android app, to find out what costs power. The Nextcloud app itself is unchanged.

### Added
- Android: **Battery log** (Settings, off by default). While it is on, the app notes in records of
  about an hour:
  - what it did: calls to Nextcloud and their bytes, on Wi-Fi or mobile data, location fixes and the
    time spent waiting for them, processor time, time holding a wake lock;
  - what the phone did meanwhile: battery used, time in deep sleep, screen on.

  *Show the battery log* gives the figures of the last 24 hours, and *Share the log* hands the whole
  log to another app as text. The log stays on the phone unless you share it, holds no locations and
  no server name, is not in backups and keeps about two weeks. While it is off nothing is counted
  or written. It adds no wake-ups of its own.

## 1.5.1 – 2026-12-14

### Changed
- Nextcloud page: map tiles are cached in the browser for 7 days instead of 1, and the map loads
  tiles only once it stops moving. Fewer requests to the server.

## 1.5.0 – 2026-12-11

A sharper look for both parts, picked over several rounds of previews. Nothing changes in how phones
pair or talk to the server.

### Changed
- Type: titles and figures in wide Archivo capitals, small labels in a typewriter face, hard edges.
  Both fonts are bundled (SIL Open Font License, see LICENSES/), so nothing is fetched from outside.
- Status has its own picture: the device, the link and the cloud in an outlined box. Green while the
  link works, red with a broken line and a cross when it does not, grey while connecting. Green and
  red are used for status only; blue is for actions.
- Nextcloud page: that box sits on each phone's panel; figures in a grid; Ring is one blue bar with
  the duration beside it; square markers and map pin with a label; "Stop ringing" is clearly
  different from "Ring".
- Android app:
  - the ringing screen is drawn like an incoming call: the owner's initials with rings going out,
    their name, the time it has been ringing and a round stop button;
  - Pair, Unpair and "Paste a pairing link" are sheets in the app's own style instead of stock
    system pop-ups;
  - the screens a finder sees say "device", not "phone" ("This device is lost").

### Fixed
- Android: unpairing no longer leaves a false "Can't reach Nextcloud" entry in the activity list.

## 1.4.0 – 2026-12-10

A new look for both parts. Nothing changes in how phones pair or talk to the server.

### Changed
- Nextcloud page:
  - the phone's panel leads with its status, battery and last location, then two large actions:
    Ring (with the duration next to it) and Locate live;
  - lost mode, the trail range and "People who can help" are plain rows, with no fold-out triangles;
  - Rename, Pair again and Remove phone moved to a "More actions" menu;
  - one set of line icons replaces the emoji; map pins show a phone and pulse while it rings or is
    followed live; the map keeps the phone clear of the panel;
  - the panel no longer redraws every few seconds, so open sections and menus stay open;
  - a welcome card when there are no phones yet; the links at the bottom of the sidebar are now a
    quiet list.
- Android app:
  - one status mark at the top says how things are: connected, connecting, battery saver or not
    connected;
  - "Activity" (the connection history) is a timeline in its own scrolling frame;
  - permissions that are still missing come first, each with an Allow button; once all are set
    they fold into one line;
  - grouped rows with icons replace the stacked buttons, tick marks and underlined links;
  - the full-screen ringing and lost-mode screens are redrawn, with one large "Stop ringing" button.

## 1.3.0 – 2026-12-10

Security hardening. The design is written up in docs/security.md. Every server works with older phone
apps, and the reverse.

### Added
- Pairing codes expire after 1 hour if no phone uses them.
- The phone swaps its pairing code for a fresh token as soon as it pairs, and again every time its
  connection opens. A copy of an old pairing code is worthless.
- The owner gets a Nextcloud notification whenever a phone pairs, with its model.
- Nextcloud asks for the password again before adding a phone, making a new pairing code, adding a
  helper or removing a phone. SSO accounts are exempt.
- Audit log entries (`admin_audit` app) for pairing, re-pairing, removing phones, helpers, ringing,
  tracking and lost mode.
- `history_days` can be `0`: only the last known position is kept, no history.
- `tile_allow_local` setting: needed for a `tile_url` on a local or private address.
- SECURITY.md (private vulnerability reports) and docs/security.md (threat model).

### Changed
- Helper search and adding helpers use Nextcloud's own people search, so all sharing and user
  enumeration rules apply. Adding someone you can't find gives the same answer as adding someone
  who doesn't exist.
- Map tiles:
  - local and private addresses are refused unless `tile_allow_local` is on;
  - only PNG, JPEG and WebP images up to 512 KB are accepted;
  - the cache is capped at 20,000 tiles;
  - a lower per-user rate limit.
- Location reports are capped at 3,600 stored fixes per phone per hour, and fixes older than the
  history window are dropped.
- One open connection per phone: a new one ends the previous one.
- Android:
  - HTTPS with system certificate authorities only, enforced by Android's network security config;
  - server answers over 1 MB are refused;
  - ring and tracking times and lost-mode messages are capped on the phone too;
  - the Pair button ignores taps that come through another app's overlay.

### Fixed
- Requests over 1 MB to the phone API are ignored instead of read into memory.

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
