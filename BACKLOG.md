# Backlog

Planned work, newest first. Move an item into CHANGELOG.md when it ships.

## F-Droid resubmission (on or after 2027-03-08)

The first request was closed on 2026-12-08 by licaon-kter: https://gitlab.com/fdroid/fdroiddata/-/merge_requests/61260
The reason was F-Droid's quality rule 6: the repo needs about 3 months of public history. It went public on 2026-12-08.

Their review notes:

- [x] **Phone screenshots** (2026-12-08): 5 in `fastlane/metadata/android/en-US/images/phoneScreenshots/`. They come from an emulator paired to a throwaway Nextcloud with fake people and a fake location.
- [x] **No sudo steps** (2026-12-08): the F-Droid build server already has Java 21, so the `sudo:` block is gone.
- [x] **Ship our own signed APK** (2026-12-08): the recipe now has `Binaries:` (the GitHub release APK) and `AllowedAPKSigningKeys: 1a332f2d…3e662`. Two checks passed on v1.1.0:
  - our signed Temurin build and an unsigned build in a Debian 13 container (openjdk-21, different path) matched (`apksigcopier compare`);
  - a local `fdroid build` reported "compared built binary to supplied reference binary successfully".
- [x] **The real release APK matches** (2026-12-08): the GitHub release v1.1.0 `findmydroid-1.1.0.apk` (built on GitHub Actions) checked against the local `fdroid build` of the tag passes `apksigcopier compare`. Run the same check for every new release before F-Droid picks it up.
- Recipe draft (branch on the fork): https://gitlab.com/dawgydawgydawg/fdroiddata/-/tree/io.github.dawgydawgydawg.findmydroid

## Store links, once the listings are live

Both apps already link to GitHub. Add each store page as soon as its listing is live:

- Nextcloud app store: DONE 2026-12-10 (https://apps.nextcloud.com/apps/findmydroid; in the apps from the release after 1.2.1).
- F-Droid: in `android/app/src/main/java/io/github/dawgydawgydawg/findmydroid/Links.kt` set `FDROID`, in
  `nextcloud-app/findmydroid/lib/Controller/PageController.php` set `LINK_FDROID`, and replace "F-Droid (pending)" in the README table.

## Android: scan the pairing QR code inside the app

*Asked for by the owner on 2026-12-08.*

Today the unpaired screen offers only **Paste pairing link**. The phone should be able to scan the QR code from Nextcloud's *Add phone* dialog itself.

**Workaround until then:** scan the QR code with the phone's camera app (GrapheneOS Camera has a QR mode). It opens the `findmydroid://pair?...` link, and that link goes straight into the app's pairing prompt.

**Plan**

- Add a **Scan pairing QR code** button above *Paste pairing link* in `MainActivity`.
- Use an embedded scanner that needs no Google Play services and that F-Droid accepts, for example zxing-android-embedded (Apache-2.0) or CameraX with zxing-cpp.
- Ask for the `CAMERA` permission only when the user taps Scan, never at startup. If permission is refused, fall back to paste.
- Accept only `findmydroid://pair` links. Anything else shows "That is not a Find My Droid pairing code".
- Use the same `confirmPair()` dialog as a tapped or pasted link, so the user still confirms the server host.
- Update the "To pair:" help text, the README phone-setup section and the fastlane description.

**Check before merging**

- Check that `fdroid scanner` reports no non-free dependencies.
- Check that the APK grows only by a reasonable amount.
- Bump versionCode and add a fastlane changelog.

## Security: next steps

*From the 1.3.0 security review (2026-12-10). The design and the reasons are in docs/security.md.*

- **Hardware-backed device keys.** Replace bearer tokens with a key pair generated in the phone's
  Android Keystore, attested at pairing and used to sign each request. Do this before any device
  management (MDM) feature, and plan a fallback for phones whose Keystore misbehaves.
- **Commands signed off the server.** Do this before adding any destructive command (lock, wipe):
  - the admin signs each command with a key the server doesn't hold, for example WebAuthn or a
    hardware key;
  - the phone verifies the signature;
  - destructive commands get a re-authentication, a delay and a cancel window.
- **Show pairing details in the web UI.** Show paired-at, the model and the time of the last token
  swap per phone, so an owner can spot a pairing they didn't make.
- **CI: run the throwaway-Nextcloud security tests.** The checks for token rotation, pairing expiry,
  access control, helper rules, fix budget, tile guard, long-poll takeover and audit entries were run
  by hand for 1.3.0. Turn them into a PHPUnit or integration job.

## Long term: full MDM and RMM, with Nextcloud as the back end

The owner wants to grow this into a full device management (MDM) and remote monitoring and
management (RMM) suite at some point, built on Nextcloud. No date and no design yet. Before any
of it is built:
- Read "Toward device management (MDM)" in docs/security.md first. Once the server can wipe or
  reconfigure devices, a compromised server is far more dangerous, so commands must be signed
  off the server and device keys must live in hardware.
- Decide whether it extends Find My Droid or becomes a separate app that reuses its pairing and
  transport.
- Consent and written policy come first for employee and client devices.
