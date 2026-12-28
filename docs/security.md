# Find My Droid: security design

This is the threat model and the security decisions behind Find My Droid. To report a
vulnerability, see [SECURITY.md](../SECURITY.md).

## What we protect

| Asset | Where it lives | Why it matters |
|---|---|---|
| Phone locations (last position + history) | Nextcloud database | Shows where a person is and has been |
| The power to ring, track or put a phone in lost mode | Nextcloud web UI and API | Harassment, stalking |
| The phone's token (its only credential) | Phone app storage; only a hash on the server | Whoever holds it can report as that phone and read its commands |
| The Nextcloud server itself | | The app runs inside Nextcloud with its full rights |

## Who we defend against

1. **Someone who sees or intercepts a pairing code** (a photo of the QR code, a shared screen).
2. **Someone who steals a phone token** (a forensic copy of an unlocked phone, a leaked log).
3. **A logged-in Nextcloud user who isn't the owner**, trying to see or control someone else's phone,
   find out which accounts exist, or abuse the server (filling the disk, scanning the local network).
4. **A stolen browser session** (an unlocked computer, a stolen cookie), trying to quietly add a helper
   or pair another phone.
5. **A malicious or compromised server**, trying to use the phone beyond what the app offers.
6. **A malicious link or app on the phone**, trying to pair the phone with someone else's Nextcloud.

Out of scope: an attacker with root on the Nextcloud server or the phone. They already have everything.

## Defenses, layer by layer

### Pairing and phone tokens
- **Strong tokens.** Tokens have 40 random characters (about 238 bits) from Nextcloud's secure random
  source. The server keeps only the SHA-256 hash and compares it in constant time.
- **Guessing is throttled.** Every phone endpoint has Nextcloud's brute-force protection and
  per-IP rate limits.
- **Pairing codes expire.** A pairing code that no phone uses within 1 hour stops working
  (since 1.3.0).
- **Pairing codes are single-use.** From app 1.3.0 on, the phone swaps the pairing code for a fresh
  token as soon as it connects, and on every start after that. The server keeps the old token valid
  only until the phone first uses the new one, so a lost reply never locks the phone out. A copy of
  the QR code taken after pairing is worthless. Phones on older app versions keep working with their
  pairing token.
- **Owners are told.** The owner gets a Nextcloud notification whenever a phone pairs, with its model.
  If someone else pairs first, the real phone's pairing fails and the owner sees a pairing they didn't
  expect.
- **Narrow scope.** A token can report locations for its own phone and read that phone's commands,
  nothing else. It can't log in, see files or see other phones. That is far narrower than a Nextcloud
  app password, which opens the whole account.

### Why the phone API doesn't use 2FA
Nextcloud's 2FA protects interactive logins. Every non-browser client (the desktop sync client, the
Files app, CalDAV/CardDAV) uses a long-lived token instead. Find My Droid follows the same model, with
a narrower token:
- the token is issued only to a user who has already logged in, so 2FA applies at that moment;
- it can be revoked at any time by making a new pairing code or removing the phone;
- it is limited to one phone.

### The web UI
- **Strict access checks.** Every request checks that the user owns the phone or helps find it. If not,
  it answers "not found", so device IDs can't be probed.
- **Owner-only actions:** rename, remove, re-pair, add helpers. Helpers can ring, locate and use lost
  mode; the owner is notified each time.
- **Password check before sensitive actions** (since 1.3.0). Nextcloud asks for the password again
  before:
  - adding a phone or making a new pairing code (both create a credential);
  - adding a helper (gives another person access);
  - removing a phone.

  Ring, locate and lost mode stay one click away, because they are used in an emergency and the owner
  is always notified. Accounts that sign in through SSO are not asked: Nextcloud has no password to
  check, so the identity provider's own session policy applies.
- **Helpers follow the server's sharing rules** (since 1.3.0). Searching for and adding helpers uses
  Nextcloud's own people search, which respects:
  - "restrict to group members";
  - user enumeration limits;
  - disabled accounts.

  Adding someone you can't find in that search fails with the same message as adding someone who
  doesn't exist, so it can't be used to check which accounts exist.
- **Audit log** (since 1.3.0). Pairing, re-pairing, removing phones, adding or removing helpers,
  ringing, tracking and lost mode are written to Nextcloud's audit log (the `admin_audit` app), with
  who did it.
- **No HTML injection.** The page builds everything with DOM text nodes and never inserts server data
  as HTML. Nextcloud's Content Security Policy blocks inline scripts.
- **CSRF protection.** Every state-changing request needs Nextcloud's CSRF token.

### Server resources and the local network
- **Map tiles:**
  - Tiles are fetched only from the URL the admin set in `occ`. Users choose only the tile numbers,
    and those are range-checked.
  - Since 1.3.0, a tile URL on the local network is refused unless the admin opts in with
    `tile_allow_local`.
  - A response must be a PNG, JPEG or WebP image of at most 512 KB.
  - The tile cache has a hard size cap.
- **Location reports** are capped per phone per hour, and fixes older than the history window are
  dropped. A stolen token can't fill the database.
- **One long-poll per phone.** A new one ends the previous one, so a stolen token can't tie up all of
  the server's PHP workers. Since 1.7.0 a long-poll may wait up to 300 seconds (was 30); a phone held
  one worker before as well, because it asked again at once.
- **Commands are handed over until answered, and run once** (since 1.7.0). A command the phone has
  not answered is sent again after 30 seconds, for up to an hour. The phone keeps the answers to its
  last 30 commands and answers a repeat without running it again, so a repeat can't make it ring twice.

### Location data
- **History is pruned hourly.** It is kept for `history_days` (default 7). Since 1.3.0, `history_days`
  can be `0`: then only the last known position is stored, and no history at all.
- **Location history ends up in database backups.** Choose `history_days` with your backup retention
  in mind.
- **Removing a phone or a user** deletes all of its locations, commands and helper links.

### The phone app
- **HTTPS only:**
  - checked in code, and since 1.3.0 also in Android's network security config;
  - only the system's trusted certificate authorities are accepted;
  - redirects are not followed.
- **The phone doesn't trust the server blindly** (since 1.3.0):
  - ring and tracking durations are capped on the phone too;
  - lost-mode messages are length-limited;
  - responses over 1 MB are refused;
  - unknown commands are refused and reported back.
- **Pairing needs the owner's confirmation:**
  - a pairing link only opens a dialog that names the server and warns before an existing pairing is
    replaced;
  - since 1.3.0 that dialog ignores taps that come through an overlay (tapjacking).
- **Stays off backups.** The app's data is excluded from cloud backups and device transfer
  (`allowBackup=false` plus data extraction rules).
- **The battery log is opt-in and stays on the phone** (since 1.6.0). It is off by default. While on,
  it counts what the app did (requests, bytes, location fixes asked for, processor time) and reads the
  phone's battery level; it stores no locations, no server name and no token. It sits in the app's
  private storage, is excluded from backups, keeps about two weeks, and leaves the phone only when
  the user shares it through Android's share sheet.
- **No dangerous permissions:** no device admin, accessibility service, SMS, microphone, camera,
  contacts or file access. Every permission it asks for is listed with its reason in the README.
- **Always visible.** A permanent notification shows while the app is connected, so it can't track
  a phone without the person holding it seeing that.

### Supply chain and process
- **Signed releases:**
  - the Nextcloud app is signed with a certificate issued by Nextcloud, and the app store checks the
    signature;
  - the Android APK is signed with one key, so an update can't come from anyone else.
- **Minimal dependencies:**
  - server: none beyond Nextcloud;
  - phone: two AndroidX libraries;
  - browser: Leaflet and a QR code library, vendored with their checksums checked in CI.
- **Hardened CI:**
  - GitHub Actions are pinned to commit hashes;
  - workflows get only the permissions they need;
  - Dependabot proposes updates.
- **Static analysis on every push:**
  - Psalm with taint analysis for the PHP code;
  - CodeQL for Kotlin and JavaScript;
  - Android lint.

## Language choices
- **Server: PHP.** Nextcloud only runs PHP apps in-process. The alternative, an "ExApp" in another
  language, needs Docker and the AppAPI and adds more attack surface than it removes. We use strict
  types everywhere, only parameterised queries through Nextcloud's query builder, and Psalm's taint
  analysis.
- **Phone: Kotlin.** It is memory-safe and null-safe. It uses no native code and no WebView.
- **Browser: JavaScript.** It is the only option. Plain JS with no build step and no npm dependency
  tree to trust.

## Decided against, for now
- **Encrypting locations in the database.** The key would have to live on the same server and in the
  same backups, so it adds complexity without real protection. Short `history_days` (or `0`) is the
  honest control.
- **Certificate pinning on the phone.** It breaks on every certificate renewal and with self-hosted
  setups. Trusting only system CAs gives most of the benefit.
- **Logging phones' IP addresses.** That is more personal data to protect. Pairing notifications and
  the audit log detect misuse without it.
- **Wrapping the token with the Android Keystore.** It only helps against forensic copies of an
  unlocked phone, and Keystore failures on some phones would silently unpair an anti-theft app. We'll
  revisit this with hardware-backed device keys (see below).

## Toward device management (MDM)
A management product flips the risk: a compromised server could then wipe or lock every phone.
Before adding any destructive command we plan:
- **Commands signed off the server.** Commands are signed with a key held by the admin (for example a
  WebAuthn or hardware key), not stored on the server. Phones verify the signature, so a server
  breach alone can't wipe phones.
- **Device keys in secure hardware.** Each phone gets a key in its Android Keystore, with key
  attestation at enrolment, replacing bearer tokens.
- **Re-authentication for every destructive command,** plus a delay and a cancel window.
- **Written consent and policy** before any employee or client device is enrolled.
